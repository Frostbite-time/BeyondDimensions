package com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered;

/**
 * 无序存储实现（到 0 即删除策略）：
 * - 当数量降至 0 时，从二级索引移除该键并释放槽位，事务根提交后同步清理主表条目。
 * - 序列化不写出数量 <= 0 的条目（依赖基类 {@code serializeNBT} 策略）。
 * <p>
 * 绝大多数逻辑由抽象基类按 {@link ZeroPolicy} 执行，无需覆写。
 */
public class UnorderedStackHandlerRemoveZero extends AbstractUnorderedStackHandler
{

    public UnorderedStackHandlerRemoveZero(UiTimestampPolicy uiTimestampPolicy)
    {
        super(ZeroPolicy.REMOVE_ON_ZERO, uiTimestampPolicy);
    }

    public UnorderedStackHandlerRemoveZero(UiTimestampPolicy uiTimestampPolicy, long slotCapacity, int slotMaxSize)
    {
        super(ZeroPolicy.REMOVE_ON_ZERO, uiTimestampPolicy);
        this.slotCapacity = slotCapacity;
        this.slotMaxSize = slotMaxSize;
    }
}