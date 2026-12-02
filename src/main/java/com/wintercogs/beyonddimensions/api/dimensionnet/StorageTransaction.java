package com.wintercogs.beyonddimensions.api.dimensionnet;

import com.wintercogs.beyonddimensions.api.dimensionnet.rule.*;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.api.storage.tx.TxContext;
import it.unimi.dsi.fastutil.objects.Object2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * 统一存储的规则执行器：采用“先规划、后执行”两阶段模型。
 * <ol>
 *     <li>规划期：在存储零修改的初始快照上递归展开整条转换链，汇总每 1 单位顶层输入对应的落盘写入、扣除、
 *     规则流量上限、库存红线与延迟效果；</li>
 *     <li>执行期：基于初始存量、容量、种类上限与全部约束闭式求解最大可行单位数 {@code k}，一次性落盘并登记延迟效果。</li>
 * </ol>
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
     * 一条转换链上已经生效的规则（防循环）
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

    private record RuleKey(UnifiedStorageRules.Entry<?> entry, IStackKey<?> key)
    {
    }

    private static final class FlowLimit
    {
        long mult;
        long limit;

        FlowLimit(long mult, long limit)
        {
            this.mult = mult;
            this.limit = limit;
        }
    }

    private record PlannedEffect(UnifiedStorageRules.Entry<?> entry, StorageRequest request, StorageEffect effect, long multiplier)
    {
    }

    private final class Request implements StorageRequest
    {
        private final IStackKey<?> key;

        Request(IStackKey<?> key)
        {
            this.key = key;
        }

        @Override
        public IStackKey<?> key()
        {
            return key;
        }

        @Override
        public DimensionsNet net()
        {
            return storage.getNet();
        }

        @Override
        public long stored(IStackKey<?> key)
        {
            return storage.getAmountByKey(key);
        }
    }

    /**
     * 规划期展开得到的每 1 单位顶层输入对应的线性计划。
     */
    private static final class CompiledPlan
    {
        boolean impossible;
        long maxMultiplier = 1L;
        @Nullable Object2LongLinkedOpenHashMap<IStackKey<?>> adds;
        @Nullable Object2LongLinkedOpenHashMap<IStackKey<?>> takes;
        @Nullable Object2ObjectOpenHashMap<RuleKey, FlowLimit> ruleLimits;
        @Nullable Object2LongOpenHashMap<IStackKey<?>> maxStoredCaps;
        @Nullable Object2LongOpenHashMap<IStackKey<?>> minRemainingFloors;
        @Nullable List<PlannedEffect> effects;

        void recordMultiplier(long mult)
        {
            if (mult > maxMultiplier)
            {
                maxMultiplier = mult;
            }
        }

        void addDirect(IStackKey<?> key, long mult)
        {
            if (adds == null)
            {
                adds = new Object2LongLinkedOpenHashMap<>(4);
            }
            long prev = adds.getLong(key);
            try
            {
                adds.put(key, Math.addExact(prev, mult));
            }
            catch (ArithmeticException overflow)
            {
                impossible = true;
            }
        }

        void takeDirect(IStackKey<?> key, long mult)
        {
            if (takes == null)
            {
                takes = new Object2LongLinkedOpenHashMap<>(4);
            }
            long prev = takes.getLong(key);
            try
            {
                takes.put(key, Math.addExact(prev, mult));
            }
            catch (ArithmeticException overflow)
            {
                impossible = true;
            }
        }

        void addRuleLimit(UnifiedStorageRules.Entry<?> entry, IStackKey<?> key, long mult, long limit)
        {
            if (limit == 0L)
            {
                impossible = true;
                return;
            }
            if (ruleLimits == null)
            {
                ruleLimits = new Object2ObjectOpenHashMap<>(4);
            }
            RuleKey rk = new RuleKey(entry, key);
            FlowLimit existing = ruleLimits.get(rk);
            if (existing == null)
            {
                ruleLimits.put(rk, new FlowLimit(mult, limit));
            }
            else
            {
                try
                {
                    existing.mult = Math.addExact(existing.mult, mult);
                }
                catch (ArithmeticException overflow)
                {
                    impossible = true;
                    return;
                }
                existing.limit = Math.min(existing.limit, limit);
            }
        }

        void addMaxStoredCap(IStackKey<?> key, long maxStored)
        {
            if (maxStoredCaps == null)
            {
                maxStoredCaps = new Object2LongOpenHashMap<>(4);
                maxStoredCaps.defaultReturnValue(-1L);
            }
            long prev = maxStoredCaps.getLong(key);
            maxStoredCaps.put(key, prev < 0L ? maxStored : Math.min(prev, maxStored));
        }

        void addMinRemainingFloor(IStackKey<?> key, long minRemaining)
        {
            if (minRemaining <= 0L) return;
            if (minRemainingFloors == null)
            {
                minRemainingFloors = new Object2LongOpenHashMap<>(4);
                minRemainingFloors.defaultReturnValue(0L);
            }
            long prev = minRemainingFloors.getLong(key);
            if (minRemaining > prev)
            {
                minRemainingFloors.put(key, minRemaining);
            }
        }

        void addEffects(UnifiedStorageRules.Entry<?> entry, StorageRequest request, List<StorageEffect> planEffects, long mult)
        {
            if (planEffects.isEmpty()) return;
            if (effects == null)
            {
                effects = new ArrayList<>(planEffects.size());
            }
            for (int i = 0; i < planEffects.size(); i++)
            {
                effects.add(new PlannedEffect(entry, request, planEffects.get(i), mult));
            }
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
     * 若某条规则异常，不改动存储并返回 0。
     */
    long insert(IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        if (amount <= 0L) return 0L;
        CompiledPlan compiled = new CompiledPlan();
        UnifiedStorage.beginPlanning();
        try
        {
            planInsert(key, 1L, null, compiled);
        }
        catch (RuleFailed failed)
        {
            return 0L;
        }
        finally
        {
            UnifiedStorage.endPlanning();
        }
        return execute(compiled, amount, tx);
    }

    /**
     * 在给定事务中按规则交出 amount 个 key，返回交出的数量。
     * 若某条规则异常，不改动存储并返回 0。
     */
    long extract(IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        if (amount <= 0L) return 0L;
        CompiledPlan compiled = new CompiledPlan();
        UnifiedStorage.beginPlanning();
        try
        {
            planExtract(key, 1L, null, compiled);
        }
        catch (RuleFailed failed)
        {
            return 0L;
        }
        finally
        {
            UnifiedStorage.endPlanning();
        }
        return execute(compiled, amount, tx);
    }

    /* =================== 阶段 1：纯规划展开 =================== */

    private void planInsert(IStackKey<?> key, long mult, @Nullable Path path, CompiledPlan compiled)
    {
        if (compiled.impossible) return;
        compiled.recordMultiplier(mult);

        for (var entry = insertRules.next(key, null); entry != null; entry = insertRules.next(key, entry))
        {
            if (Path.contains(path, entry))
                continue;
            Request request = new Request(key);
            InsertPlan plan;
            try
            {
                plan = entry.rule().plan(request);
            }
            catch (RuntimeException failure)
            {
                entry.report("planning an insert of " + key, failure);
                throw RULE_FAILED;
            }
            if (plan != null)
            {
                expandPlan(entry, plan, request, mult, new Path(entry, path), compiled);
                return;
            }
        }
        compiled.addDirect(key, mult);
    }

    private void planExtract(IStackKey<?> key, long mult, @Nullable Path path, CompiledPlan compiled)
    {
        if (compiled.impossible) return;
        compiled.recordMultiplier(mult);

        for (var entry = extractRules.next(key, null); entry != null; entry = extractRules.next(key, entry))
        {
            if (Path.contains(path, entry))
                continue;
            Request request = new Request(key);
            ExtractPlan plan;
            try
            {
                plan = entry.rule().plan(request);
            }
            catch (RuntimeException failure)
            {
                entry.report("planning an extraction of " + key, failure);
                throw RULE_FAILED;
            }
            if (plan != null)
            {
                expandPlan(entry, plan, request, mult, new Path(entry, path), compiled);
                return;
            }
        }
        compiled.takeDirect(key, mult);
    }

    private void expandPlan(UnifiedStorageRules.Entry<?> entry, StoragePlan plan, Request request, long mult, Path path, CompiledPlan compiled)
    {
        if (plan.rejected())
        {
            compiled.impossible = true;
            return;
        }
        if (plan.limit() >= 0L)
        {
            compiled.addRuleLimit(entry, request.key(), mult, plan.limit());
            if (compiled.impossible) return;
        }

        if (plan instanceof InsertPlan insertPlan)
        {
            if (!insertPlan.maxStoredCaps().isEmpty())
            {
                for (var capEntry : insertPlan.maxStoredCaps().entrySet())
                {
                    compiled.addMaxStoredCap(capEntry.getKey(), capEntry.getValue());
                }
            }
            if (insertPlan.keepsInput())
            {
                compiled.addDirect(request.key(), mult);
                if (compiled.impossible) return;
            }
        }
        else if (plan instanceof ExtractPlan extractPlan)
        {
            if (!extractPlan.minRemainingFloors().isEmpty())
            {
                for (var floorEntry : extractPlan.minRemainingFloors().entrySet())
                {
                    compiled.addMinRemainingFloor(floorEntry.getKey(), floorEntry.getValue());
                }
            }
            compiled.takeDirect(request.key(), mult);
            if (compiled.impossible) return;
        }

        for (StoragePlan.Change change : plan.changes())
        {
            long nextMult;
            try
            {
                nextMult = Math.multiplyExact(mult, change.amount());
            }
            catch (ArithmeticException overflow)
            {
                compiled.impossible = true;
                return;
            }
            if (change.add())
            {
                planInsert(change.key(), nextMult, path, compiled);
            }
            else
            {
                planExtract(change.key(), nextMult, path, compiled);
            }
            if (compiled.impossible) return;
        }

        compiled.addEffects(entry, request, plan.effects(), mult);
    }

    /* =================== 阶段 2：闭式求解与一次性执行 =================== */

    private long execute(CompiledPlan compiled, long requested, @NotNull TxContext tx)
    {
        if (compiled.impossible || requested <= 0L)
        {
            return 0L;
        }

        long k = requested;
        if (compiled.maxMultiplier > 1L)
        {
            k = Math.min(k, Long.MAX_VALUE / compiled.maxMultiplier);
        }

        if (compiled.ruleLimits != null)
        {
            for (FlowLimit flow : compiled.ruleLimits.values())
            {
                k = Math.min(k, flow.limit / flow.mult);
                if (k <= 0L) return 0L;
            }
        }

        if (compiled.adds != null)
        {
            int newKeyCount = 0;
            int maxSlots = storage.getSlotMaxSize();
            long baseCap = storage.getSlotCapacity();
            boolean checkSlots = maxSlots < Integer.MAX_VALUE;
            for (var e : compiled.adds.object2LongEntrySet())
            {
                IStackKey<?> key = e.getKey();
                long perUnit = e.getLongValue();
                if (admits != null && !admits.test(key))
                {
                    return 0L;
                }
                long current = storage.getAmountByKey(key);
                if (checkSlots && current == 0L && !storage.hasStack(key))
                {
                    newKeyCount++;
                }
                long effectiveCap = baseCap;
                if (compiled.maxStoredCaps != null)
                {
                    long cap = compiled.maxStoredCaps.getLong(key);
                    if (cap >= 0L)
                    {
                        effectiveCap = Math.min(effectiveCap, cap);
                    }
                }
                long room = effectiveCap <= current ? 0L : (effectiveCap - current);
                k = Math.min(k, room / perUnit);
                if (k <= 0L) return 0L;
            }
            if (checkSlots && newKeyCount > 0 && (long) storage.getSlots() + newKeyCount > maxSlots)
            {
                return 0L;
            }
        }

        if (compiled.takes != null)
        {
            for (var e : compiled.takes.object2LongEntrySet())
            {
                IStackKey<?> key = e.getKey();
                long perUnit = e.getLongValue();
                long current = storage.getAmountByKey(key);
                long floor = compiled.minRemainingFloors == null ? 0L : compiled.minRemainingFloors.getLong(key);
                long available = current <= floor ? 0L : (current - floor);
                k = Math.min(k, available / perUnit);
                if (k <= 0L) return 0L;
            }
        }

        if (k <= 0L) return 0L;

        final long done = k;
        try (Tx scope = tx.openNested())
        {
            if (compiled.takes != null)
            {
                for (var e : compiled.takes.object2LongEntrySet())
                {
                    IStackKey<?> key = e.getKey();
                    long takePerUnit = e.getLongValue();
                    long addPerUnit = compiled.adds == null ? 0L : compiled.adds.getLong(key);
                    if (takePerUnit > addPerUnit)
                    {
                        long netTake = (takePerUnit - addPerUnit) * done;
                        if (storage.removeWithoutRules(key, netTake, scope) < netTake)
                        {
                            return 0L;
                        }
                    }
                }
            }
            if (compiled.adds != null)
            {
                for (var e : compiled.adds.object2LongEntrySet())
                {
                    IStackKey<?> key = e.getKey();
                    long addPerUnit = e.getLongValue();
                    long takePerUnit = compiled.takes == null ? 0L : compiled.takes.getLong(key);
                    if (addPerUnit > takePerUnit)
                    {
                        long netAdd = (addPerUnit - takePerUnit) * done;
                        if (storage.addWithoutRules(key, netAdd, scope) > 0L)
                        {
                            return 0L;
                        }
                    }
                }
            }
            if (compiled.effects != null)
            {
                for (int i = 0; i < compiled.effects.size(); i++)
                {
                    PlannedEffect pe = compiled.effects.get(i);
                    long effectAmount = pe.multiplier * done;
                    scope.deferEffect(() -> {
                        try
                        {
                            pe.effect.run(pe.request, effectAmount);
                        }
                        catch (RuntimeException failure)
                        {
                            pe.entry.report("running an effect", failure);
                        }
                    });
                }
            }
            scope.commit();
            return done;
        }
    }
}
