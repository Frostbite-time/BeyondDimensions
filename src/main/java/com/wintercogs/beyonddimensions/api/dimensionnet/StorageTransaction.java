package com.wintercogs.beyonddimensions.api.dimensionnet;

import com.wintercogs.beyonddimensions.api.dimensionnet.rule.*;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.api.storage.tx.TxContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.function.LongPredicate;
import java.util.function.Predicate;

/**
 * 统一存储的规则执行器：在当前 {@link TxContext} 中按 {@link UnifiedStorageRules} 执行插入/提取计划，
 * 通过嵌套子事务完成单位试算与二分，并将 {@link StorageEffect} 延迟至根事务提交后运行。
 */
final class StorageTransaction
{
    /**
     * 规则出错，整个本次规则操作作废；日志已由规则表记录
     */
    static final class RuleFailed extends RuntimeException
    {
        private RuleFailed()
        {
            super(null, null, false, false);
        }
    }

    private static final RuleFailed RULE_FAILED = new RuleFailed();

    /**
     * 一条转换链上已经生效的规则
     */
    private record Path(UnifiedStorageRules.Entry<?> entry, @Nullable Path parent)
    {
        static boolean contains(@Nullable Path path, UnifiedStorageRules.Entry<?> entry)
        {
            for (Path p = path; p != null; p = p.parent)
                if (p.entry == entry) return true;
            return false;
        }
    }

    private final class Request implements StorageRequest
    {
        private final IStackKey<?> key;
        private final long amount;

        Request(IStackKey<?> key, long amount)
        {
            this.key = key;
            this.amount = amount;
        }

        @Override
        public IStackKey<?> key()
        {
            return key;
        }

        @Override
        public long amount()
        {
            return amount;
        }

        @Override
        public DimensionsNet net()
        {
            return storage.getNet();
        }

        @Override
        public long stored(IStackKey<?> key)
        {
            return storage.storedAmount(key);
        }
    }

    private final UnifiedStorage storage;
    private final @Nullable Predicate<IStackKey<?>> admits;
    private final UnifiedStorageRules.Table<InsertRule> insertRules = UnifiedStorageRules.insertTable();
    private final UnifiedStorageRules.Table<ExtractRule> extractRules = UnifiedStorageRules.extractTable();

    StorageTransaction(UnifiedStorage storage, @Nullable Predicate<IStackKey<?>> admits)
    {
        this.storage = storage;
        this.admits = admits;
    }

    static boolean hasInsertRule(IStackKey<?> key)
    {
        return UnifiedStorageRules.insertTable().next(key, null) != null;
    }

    static boolean hasExtractRule(IStackKey<?> key)
    {
        return UnifiedStorageRules.extractTable().next(key, null) != null;
    }

    /**
     * 在给定事务中按规则加入 amount 个 key，返回接收的数量。
     * 若某条规则异常，自动回滚本操作产生的一切改动并返回 0。
     */
    long insert(IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        try (Tx scope = tx.openNested())
        {
            long accepted = insert(key, amount, null, scope);
            if (accepted > 0L)
            {
                scope.commit();
            }
            return accepted;
        }
        catch (RuleFailed failed)
        {
            return 0L;
        }
    }

    /**
     * 在给定事务中按规则交出 amount 个 key，返回交出的数量。
     * 若某条规则异常，自动回滚本操作产生的一切改动并返回 0。
     */
    long extract(IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        try (Tx scope = tx.openNested())
        {
            long delivered = extract(key, amount, null, scope);
            if (delivered > 0L)
            {
                scope.commit();
            }
            return delivered;
        }
        catch (RuleFailed failed)
        {
            return 0L;
        }
    }

    private long insert(IStackKey<?> key, long amount, @Nullable Path path, @NotNull TxContext tx)
    {
        for (var entry = insertRules.next(key, null); entry != null; entry = insertRules.next(key, entry))
        {
            if (Path.contains(path, entry))
                continue;
            Request request = new Request(key, amount);
            InsertPlan plan;
            UnifiedStorage.beginPlanning();
            try
            {
                plan = entry.rule().plan(request);
            }
            catch (RuntimeException failure)
            {
                entry.report("planning an insert of " + amount + " " + key, failure);
                throw RULE_FAILED;
            }
            finally
            {
                UnifiedStorage.endPlanning();
            }
            if (plan != null)
                return apply(entry, plan, request, new Path(entry, path), tx);
        }
        return addDirect(key, amount, tx);
    }

    private long extract(IStackKey<?> key, long amount, @Nullable Path path, @NotNull TxContext tx)
    {
        for (var entry = extractRules.next(key, null); entry != null; entry = extractRules.next(key, entry))
        {
            if (Path.contains(path, entry))
                continue;
            Request request = new Request(key, amount);
            ExtractPlan plan;
            UnifiedStorage.beginPlanning();
            try
            {
                plan = entry.rule().plan(request);
            }
            catch (RuntimeException failure)
            {
                entry.report("planning an extraction of " + amount + " " + key, failure);
                throw RULE_FAILED;
            }
            finally
            {
                UnifiedStorage.endPlanning();
            }
            if (plan != null)
                return apply(entry, plan, request, new Path(entry, path), tx);
        }
        return removeDirect(key, amount, tx);
    }

    private long apply(UnifiedStorageRules.Entry<?> entry, StoragePlan plan, Request request, Path path, @NotNull TxContext tx)
    {
        if (plan.rejected())
            return 0L;
        long unit = plan.unit();
        long units = request.amount() / unit;
        if (plan.limit() >= 0L)
            units = Math.min(units, plan.limit() / unit);
        long done = fit(units, tx, (k, attemptTx) -> applyUnits(plan, request, k, path, attemptTx)) * unit;
        if (done > 0L)
        {
            for (StorageEffect effect : plan.effects())
            {
                tx.deferEffect(() -> {
                    try
                    {
                        effect.run(request, done);
                    }
                    catch (RuntimeException failure)
                    {
                        entry.report("running an effect", failure);
                    }
                });
            }
        }
        return done;
    }

    private boolean applyUnits(StoragePlan plan, Request request, long k, Path path, @NotNull TxContext tx)
    {
        long amount = k * plan.unit();
        if (plan instanceof InsertPlan insertPlan)
        {
            if (insertPlan.keepsInput() && addDirect(request.key(), amount, tx) < amount)
                return false;
        }
        else if (removeDirect(request.key(), amount, tx) < amount)
        {
            return false;
        }
        for (StoragePlan.Change change : plan.changes())
        {
            long total;
            try
            {
                total = Math.multiplyExact(change.amount(), k);
            }
            catch (ArithmeticException overflow)
            {
                return false;
            }
            long done = change.add()
                    ? insert(change.key(), total, path, tx)
                    : extract(change.key(), total, path, tx);
            if (done < total)
                return false;
        }
        return true;
    }

    @FunctionalInterface
    private interface UnitAttempt
    {
        boolean tryApply(long units, TxContext tx);
    }

    /**
     * 能完整成立的最大单位数：先试全部，不行再二分；成立的那份变更通过嵌套子事务提交合并到 {@code tx}。
     */
    private long fit(long units, @NotNull TxContext tx, UnitAttempt attempt)
    {
        if (units <= 0L)
            return 0L;

        try (Tx full = tx.openNested())
        {
            if (attempt.tryApply(units, full))
            {
                full.commit();
                return units;
            }
        }

        long fits = 0L;
        long fails = units;
        while (fails - fits > 1L)
        {
            long middle = fits + (fails - fits) / 2;
            boolean ok;
            try (Tx probe = tx.openNested())
            {
                ok = attempt.tryApply(middle, probe);
            }
            if (ok)
                fits = middle;
            else
                fails = middle;
        }

        if (fits > 0L)
        {
            try (Tx chosen = tx.openNested())
            {
                if (attempt.tryApply(fits, chosen))
                {
                    chosen.commit();
                    return fits;
                }
            }
            return 0L;
        }
        return 0L;
    }

    private long addDirect(IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        if (amount <= 0L || (admits != null && !admits.test(key)))
            return 0L;
        long left = storage.addWithoutRules(key, amount, tx);
        return Math.max(0L, amount - left);
    }

    private long removeDirect(IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        if (amount <= 0L)
            return 0L;
        return storage.removeWithoutRules(key, amount, tx);
    }
}
