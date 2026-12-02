package com.wintercogs.beyonddimensions.api.dimensionnet.rule;

import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 插入规则的计划。请求的资源只由给出计划的这条规则决定；{@link #add}、{@link #take} 列出的资源会再经过规则，
 * 但同一条转换链上每条规则最多生效一次。
 * <p>
 * 转换单位固定为 1，避免缩小请求数量后因凑不满一份而被拒收。
 * <pre>{@code
 * InsertPlan.convert().add(emptyBucket, 1).add(water, 1000)                  // 每个水桶拆成空桶和一桶水
 * InsertPlan.store().take(energy, 10)                                        // 照常存入，每个扣 10 能量，不够就不收
 * InsertPlan.store().capStored(request.key(), 10000)                         // 该资源在网络中最多存到 10000 个
 * InsertPlan.convert().add(water, 1000).capStored(water, 100_000)            // 仅限制拆包产物水的最终存量上限
 * }</pre>
 */
public final class InsertPlan extends StoragePlan
{
    private final boolean keepsInput;
    private Map<IStackKey<?>, Long> maxStoredCaps;

    private InsertPlan(boolean rejected, boolean keepsInput)
    {
        super(rejected);
        this.keepsInput = keepsInput;
    }

    /**
     * 不接收
     */
    public static InsertPlan reject()
    {
        return new InsertPlan(true, false);
    }

    /**
     * 原样存入，不再经过后面的规则；可以再附加变化、限量或效果
     */
    public static InsertPlan store()
    {
        return new InsertPlan(false, true);
    }

    /**
     * 接收但不存入任何东西
     */
    public static InsertPlan discard()
    {
        return new InsertPlan(false, false);
    }

    /**
     * 每 1 个请求资源换成之后 {@link #add}、{@link #take} 列出的变化，自身不存入
     */
    public static InsertPlan convert()
    {
        return new InsertPlan(false, false);
    }

    /**
     * 每接收 1 个请求资源，加入 amount 个 key
     */
    public InsertPlan add(IStackKey<?> key, long amount)
    {
        addChange(key, amount, true);
        return this;
    }

    /**
     * 每接收 1 个请求资源，扣除 amount 个 key
     */
    public InsertPlan take(IStackKey<?> key, long amount)
    {
        addChange(key, amount, false);
        return this;
    }

    /**
     * 单次操作流经本条规则最多接收 max 个请求的资源，负数按 0 处理；多次调用取更小者
     */
    public InsertPlan limit(long max)
    {
        setLimit(max);
        return this;
    }

    /**
     * 声明 {@code key} 在网络中的最终存量上限（负数按 0 处理）；同一键多次调用取更小者。
     * 约束等价于将本次操作对该资源的有效容量收紧为 {@code min(slotCapacity, max)}，作用于整次操作对该资源的全部写入。
     */
    public InsertPlan capStored(IStackKey<?> key, long max)
    {
        Objects.requireNonNull(key);
        if (key.isEmpty())
            throw new IllegalArgumentException("capStored requires a non-empty resource key");
        long clamped = Math.max(0L, max);
        if (maxStoredCaps == null)
        {
            maxStoredCaps = new LinkedHashMap<>(2);
        }
        maxStoredCaps.merge(key, clamped, Math::min);
        return this;
    }

    /**
     * 声明本次操作结束后，网络中 {@code key} 至少保留 {@code min} 个（负数按 0 处理）；同一键多次调用取更大者。
     * 约束作用于整次操作对该资源的全部扣除，适合限制 {@link #take} 扣料的最低留存。
     */
    public InsertPlan keepAtLeast(IStackKey<?> key, long min)
    {
        addMinRemainingFloor(key, min);
        return this;
    }

    /**
     * 提交后执行，参数为实际接收的数量
     */
    public InsertPlan onCommit(StorageEffect effect)
    {
        addEffect(effect);
        return this;
    }

    /**
     * 请求的资源本身是否存入
     */
    public boolean keepsInput()
    {
        return keepsInput;
    }

    /**
     * 本计划声明的各资源最终存量上限
     */
    public Map<IStackKey<?>, Long> maxStoredCaps()
    {
        return maxStoredCaps == null ? Collections.emptyMap() : Collections.unmodifiableMap(maxStoredCaps);
    }
}
