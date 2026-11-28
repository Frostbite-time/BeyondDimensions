package com.wintercogs.beyonddimensions.api.storage.tx;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import java.util.function.ToLongFunction;

/**
 * 单线程内存事务句柄，支持嵌套保存点与根提交后的延迟效果。
 * <pre>{@code
 * try (Tx tx = Tx.openRoot()) {
 *     storage.insert(key, amount, tx);
 *     tx.commit();
 * }
 * }</pre>
 * 未调用 {@link #commit()} 即离开 {@code try} 块时，{@link #close()} 会自动回滚本层改动。
 */
public interface Tx extends TxContext, AutoCloseable
{
    /**
     * 提交当前事务层。子事务提交将改动与延迟效果并入父层；根事务提交依次触发各参与者回调并运行延迟效果。
     */
    void commit();

    /**
     * 中止并回滚当前事务层。
     */
    void abort();

    /**
     * 离开作用域时若仍未提交，则中止并回滚本层改动。
     */
    @Override
    void close();

    /* ================= 事务开启 ================= */

    /**
     * 开启一个新的根事务；若当前线程已有活跃事务则抛出 {@link IllegalStateException}。
     */
    static @NotNull Tx openRoot()
    {
        return LocalTx.openRoot();
    }

    /**
     * {@code outer == null} 时开启根事务，否则开启其嵌套子事务。
     */
    static @NotNull Tx open(@Nullable TxContext outer)
    {
        return outer == null ? openRoot() : outer.openNested();
    }

    /**
     * 若当前线程已有活跃事务则开启嵌套子事务，否则开启新的根事务。
     */
    static @NotNull Tx openOrNested()
    {
        return LocalTx.openOrNested();
    }

    /**
     * 返回当前线程最内层的活跃事务上下文；不在事务中时返回 {@code null}。
     */
    static @Nullable TxContext current()
    {
        return LocalTx.current();
    }

    /**
     * 当前线程是否处于活跃事务中。
     */
    static boolean isActive()
    {
        return current() != null;
    }

    /* ================= 便捷执行 ================= */

    /**
     * 在事务中执行操作：{@code simulate} 为 {@code false} 时提交，否则回滚。
     */
    static <R> R run(boolean simulate, @NotNull Function<TxContext, R> action)
    {
        Objects.requireNonNull(action);
        try (Tx tx = openOrNested())
        {
            R result = action.apply(tx);
            if (!simulate) tx.commit();
            return result;
        }
    }

    /**
     * {@link #run} 的 {@code long} 版本。
     */
    static long runLong(boolean simulate, @NotNull ToLongFunction<TxContext> action)
    {
        Objects.requireNonNull(action);
        try (Tx tx = openOrNested())
        {
            long result = action.applyAsLong(tx);
            if (!simulate) tx.commit();
            return result;
        }
    }

    /**
     * {@link #run} 的 {@code int} 版本。
     */
    static int runInt(boolean simulate, @NotNull ToIntFunction<TxContext> action)
    {
        Objects.requireNonNull(action);
        try (Tx tx = openOrNested())
        {
            int result = action.applyAsInt(tx);
            if (!simulate) tx.commit();
            return result;
        }
    }

    /**
     * 在事务中执行并提交，返回结果。
     */
    static <R> R commit(@NotNull Function<TxContext, R> action)
    {
        return run(false, action);
    }

    /**
     * 在事务中执行无返回值操作并提交。
     */
    static void commitVoid(@NotNull Consumer<TxContext> action)
    {
        Objects.requireNonNull(action);
        try (Tx tx = openOrNested())
        {
            action.accept(tx);
            tx.commit();
        }
    }

    /**
     * 在事务中试算并回滚，返回试算结果。
     */
    static <R> R simulate(@NotNull Function<TxContext, R> action)
    {
        return run(true, action);
    }

    /**
     * 在给定事务下开启嵌套子事务试算并回滚。
     */
    static <R> R simulate(@NotNull TxContext outer, @NotNull Function<TxContext, R> action)
    {
        Objects.requireNonNull(outer);
        Objects.requireNonNull(action);
        try (Tx nested = outer.openNested())
        {
            return action.apply(nested);
        }
    }
}
