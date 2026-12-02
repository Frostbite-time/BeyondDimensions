package com.wintercogs.beyonddimensions.api.dimensionnet.rule;

import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;

/**
 * 提取规则的计划。交出的永远是网络里现成的请求资源，规则只决定给不给、最多给多少、每个额外扣什么；
 * 额外扣除的资源会再经过提取规则。
 * <p>
 * 提取不分份：模拟给出 n 个时，同样状态下不超过 n 个的实际提取总能足量交出
 * <pre>{@code
 * ExtractPlan.reject()                 // 不给
 * ExtractPlan.allow().keepAtLeast(1000) // 网络中至少保留 1000 个
 * ExtractPlan.allow().take(energy, 10) // 每取出一个扣 10 能量，不够就不给
 * }</pre>
 */
public final class ExtractPlan extends StoragePlan
{
    private long minRemaining = 0L;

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
     * 声明本次操作结束后，网络中该资源至少保留 min 个（负数按 0 处理）；多次调用取更大者。
     * 约束作用于整次操作对该资源的全部扣除，而非仅流经本条规则的部分。
     */
    public ExtractPlan keepAtLeast(long min)
    {
        this.minRemaining = Math.max(this.minRemaining, Math.max(0L, min));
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
     * 该资源声明的最低保留数量
     */
    public long minRemaining()
    {
        return minRemaining;
    }
}
