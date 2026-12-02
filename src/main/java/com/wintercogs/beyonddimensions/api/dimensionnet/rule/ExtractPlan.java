package com.wintercogs.beyonddimensions.api.dimensionnet.rule;

import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 提取规则的计划。交出的永远是网络里现成的请求资源，规则只决定给不给、最多给多少、每个额外扣什么；
 * 额外扣除的资源会再经过提取规则。
 * <p>
 * 提取不分份：模拟给出 n 个时，同样状态下不超过 n 个的实际提取总能足量交出
 * <pre>{@code
 * ExtractPlan.reject()                                          // 不给
 * ExtractPlan.allow().keepAtLeast(request.key(), 1000)          // 网络中至少保留 1000 个请求资源
 * ExtractPlan.allow().take(energy, 10).keepAtLeast(energy, 500) // 每取出一个扣 10 能量且至少留 500 能量
 * }</pre>
 */
public final class ExtractPlan extends StoragePlan
{
    private Map<IStackKey<?>, Long> minRemainingFloors;

    private ExtractPlan(boolean rejected)
    {
        super(rejected);
    }

    /**
     * 不给
     */
    public static ExtractPlan reject()
    {
        return new ExtractPlan(true);
    }

    /**
     * 照常交出
     */
    public static ExtractPlan allow()
    {
        return new ExtractPlan(false);
    }

    /**
     * 每交出一个额外扣除 amount 个 key
     */
    public ExtractPlan take(IStackKey<?> key, long amount)
    {
        addChange(key, amount, false);
        return this;
    }

    /**
     * 单次操作流经本条规则最多交出 max 个，负数按 0 处理；多次调用取更小者
     */
    public ExtractPlan limit(long max)
    {
        setLimit(max);
        return this;
    }

    /**
     * 声明本次操作结束后，网络中 {@code key} 至少保留 {@code min} 个（负数按 0 处理）；同一键多次调用取更大者。
     * 约束作用于整次操作对该资源的全部扣除，而非仅流经本条规则的部分。
     */
    public ExtractPlan keepAtLeast(IStackKey<?> key, long min)
    {
        Objects.requireNonNull(key);
        if (key.isEmpty())
            throw new IllegalArgumentException("keepAtLeast requires a non-empty resource key");
        long clamped = Math.max(0L, min);
        if (clamped == 0L)
            return this;
        if (minRemainingFloors == null)
        {
            minRemainingFloors = new LinkedHashMap<>(2);
        }
        minRemainingFloors.merge(key, clamped, Math::max);
        return this;
    }

    /**
     * 提交后执行，参数为实际交出的数量
     */
    public ExtractPlan onCommit(StorageEffect effect)
    {
        addEffect(effect);
        return this;
    }

    /**
     * 本计划声明的各资源最低保留数量
     */
    public Map<IStackKey<?>, Long> minRemainingFloors()
    {
        return minRemainingFloors == null ? Collections.emptyMap() : Collections.unmodifiableMap(minRemainingFloors);
    }
}
