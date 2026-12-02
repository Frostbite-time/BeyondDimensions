package com.wintercogs.beyonddimensions.util;

import com.wintercogs.beyonddimensions.api.storage.handler.IStackHandler;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.api.storage.tx.TxContext;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.function.ToLongFunction;

/**
 * 跨容器资源转移工具。
 * <p>
 * 两端均为 {@link IStackHandler} 时在同一 {@link TxContext} 内通过嵌套子事务原子转移；
 * 对接外部非事务容器时先试算可转移量再执行提交。
 */
public final class ResourceTransfer
{
    @FunctionalInterface
    public interface TxOperation
    {
        KeyAmount apply(IStackKey<?> key, long amount, TxContext tx);
    }

    @FunctionalInterface
    public interface ExternalOperation
    {
        KeyAmount apply(IStackKey<?> key, long amount, boolean simulate);
    }

    private ResourceTransfer()
    {
    }

    /**
     * 在事务中将资源从 {@code source} 转移到 {@code target} 的指定槽位，返回实际转移的堆叠。
     */
    public static @NotNull KeyAmount moveToSlot(@NotNull IStackHandler source,
                                                @NotNull IStackHandler target,
                                                int targetSlot,
                                                IStackKey<?> key,
                                                long amount,
                                                boolean fuzzy,
                                                @NotNull TxContext tx)
    {
        Objects.requireNonNull(source);
        Objects.requireNonNull(target);
        Objects.requireNonNull(tx);
        if (key == null || amount <= 0L)
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);

        KeyAmount probeTaken;
        long accepted;
        try (Tx attempt = tx.openNested())
        {
            probeTaken = source.extract(key, amount, fuzzy, attempt);
            if (probeTaken.isEmpty())
                return probeTaken;

            long left = target.insert(targetSlot, probeTaken.key(), probeTaken.amount(), attempt).amount();
            accepted = probeTaken.amount() - left;
            if (accepted == probeTaken.amount())
            {
                attempt.commit();
                return probeTaken;
            }
        }

        if (accepted <= 0L)
            return new KeyAmount(probeTaken.key(), 0L);

        try (Tx exact = tx.openNested())
        {
            KeyAmount taken = source.extract(probeTaken.key(), accepted, false, exact);
            if (taken.isEmpty())
                return taken;
            long left = target.insert(targetSlot, taken.key(), taken.amount(), exact).amount();
            if (left > 0L)
                source.insert(taken.key(), left, exact);
            exact.commit();
            return new KeyAmount(taken.key(), taken.amount() - left);
        }
    }

    /**
     * 从外部非事务容器转移资源到 {@link IStackHandler}。
     */
    public static @NotNull KeyAmount moveToHandler(@NotNull IStackHandler target,
                                                   IStackKey<?> key,
                                                   long amount,
                                                   @NotNull ExternalOperation extract,
                                                   @NotNull ExternalOperation restore)
    {
        Objects.requireNonNull(target);
        if (key == null || amount <= 0L)
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);

        KeyAmount offer = extract.apply(key, amount, true);
        if (offer.isEmpty())
            return offer;

        long fits = Tx.runLong(true, tx -> offer.amount() - target.insert(offer.key(), offer.amount(), tx).amount());
        if (fits <= 0L)
            return new KeyAmount(offer.key(), 0L);

        KeyAmount taken = extract.apply(offer.key(), fits, false);
        if (taken.isEmpty())
            return taken;

        long left = Tx.commit(tx -> target.insert(taken.key(), taken.amount(), tx).amount());
        if (left > 0L)
            restore.apply(taken.key(), left, false);
        return new KeyAmount(taken.key(), taken.amount() - left);
    }

    /**
     * 在事务中将资源从 {@code source} 转移到 {@code target}，返回实际转移的堆叠。
     * 若目标仅能接收一部分，先回滚再按可接收量精确提取，避免向源端放回。
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandler source,
                                          @NotNull IStackHandler target,
                                          IStackKey<?> key,
                                          long amount,
                                          boolean fuzzy,
                                          @NotNull TxContext tx)
    {
        Objects.requireNonNull(source);
        Objects.requireNonNull(target);
        Objects.requireNonNull(tx);
        if (key == null || amount <= 0L)
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);

        KeyAmount probeTaken;
        long accepted;
        try (Tx attempt = tx.openNested())
        {
            probeTaken = source.extract(key, amount, fuzzy, attempt);
            if (probeTaken.isEmpty())
                return probeTaken;

            long left = target.insert(probeTaken.key(), probeTaken.amount(), attempt).amount();
            accepted = probeTaken.amount() - left;
            if (accepted == probeTaken.amount())
            {
                attempt.commit();
                return probeTaken;
            }
            // 目标放不下全部时回滚，后续按可接收量精确提取
        }

        if (accepted <= 0L)
            return new KeyAmount(probeTaken.key(), 0L);

        // 只精确提取目标能收下的数量
        try (Tx exact = tx.openNested())
        {
            KeyAmount taken = source.extract(probeTaken.key(), accepted, false, exact);
            if (taken.isEmpty())
                return taken;
            long left = target.insert(taken.key(), taken.amount(), exact).amount();
            if (left == 0L)
            {
                exact.commit();
                return taken;
            }
            // 目标实际接收量少于试算量时回滚，按更小值再试一次
            long finalAccepted = taken.amount() - left;
            if (finalAccepted <= 0L)
                return new KeyAmount(taken.key(), 0L);
        }

        // 保底精确执行
        try (Tx fallback = tx.openNested())
        {
            KeyAmount taken = source.extract(probeTaken.key(), accepted, false, fallback);
            if (taken.isEmpty())
                return taken;
            long left = target.insert(taken.key(), taken.amount(), fallback).amount();
            if (left > 0L)
                source.insert(taken.key(), left, fallback);
            fallback.commit();
            return new KeyAmount(taken.key(), taken.amount() - left);
        }
    }

    /**
     * 从 {@link IStackHandler} 取出资源放进外部非事务容器。
     */
    public static @NotNull KeyAmount moveFromHandler(@NotNull IStackHandler source,
                                                     IStackKey<?> key,
                                                     long amount,
                                                     boolean fuzzy,
                                                     @NotNull ToLongFunction<KeyAmount> accepts,
                                                     @NotNull ToLongFunction<KeyAmount> place)
    {
        return move(
                key,
                amount,
                (k, n, tx) -> source.extract(k, n, fuzzy, tx),
                (k, n, tx) -> source.extract(k, n, false, tx),
                source::insert,
                accepts,
                place
        );
    }

    /**
     * 通用事务桥接转移（适用于来源按自定义逻辑提取、目标为外部非事务容器的场景）。
     */
    public static @NotNull KeyAmount move(IStackKey<?> key,
                                          long amount,
                                          @NotNull TxOperation probeExtract,
                                          @NotNull TxOperation exactExtract,
                                          @NotNull TxOperation restore,
                                          @NotNull ToLongFunction<KeyAmount> accepts,
                                          @NotNull ToLongFunction<KeyAmount> place)
    {
        if (key == null || amount <= 0L)
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);

        KeyAmount offer = Tx.simulate(tx -> probeExtract.apply(key, amount, tx));
        if (offer.isEmpty())
            return offer;

        long fits = Math.min(offer.amount(), accepts.applyAsLong(offer));
        if (fits <= 0L)
            return new KeyAmount(offer.key(), 0L);

        try (Tx tx = Tx.openOrNested())
        {
            KeyAmount taken = exactExtract.apply(offer.key(), fits, tx);
            if (taken.isEmpty())
                return taken;

            long left = place.applyAsLong(taken);
            if (left == taken.amount())
            {
                // 对方未接收任何数量，直接回滚本次提取
                return new KeyAmount(taken.key(), 0L);
            }
            if (left > 0L)
            {
                // 对方只收下一部分：把多出来的放回，若放回失败则记录实际转移量
                restore.apply(taken.key(), left, tx);
            }
            tx.commit();
            return new KeyAmount(taken.key(), taken.amount() - left);
        }
    }
}
