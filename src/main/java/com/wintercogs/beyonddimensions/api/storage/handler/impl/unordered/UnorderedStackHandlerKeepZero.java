package com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered;

/**
 * 无序存储实现（保留 0 策略）：
 * - 当数量变为 0 时，不移除该键；条目仍留在槽位索引中，数量保持为 0。
 * - 序列化会写出数量为 0 的条目（依赖基类 {@code serializeNBT} 策略）。
 * <p>
 * 其余行为（插入、提取、事件广播、类型桶等）沿用抽象基类。
 */
public class UnorderedStackHandlerKeepZero extends AbstractUnorderedStackHandler
{

    public UnorderedStackHandlerKeepZero(UiTimestampPolicy uiTimestampPolicy)
    {
        super(ZeroPolicy.KEEP_ZERO, uiTimestampPolicy);
    }

    public UnorderedStackHandlerKeepZero(UiTimestampPolicy uiTimestampPolicy, long slotCapacity, int slotMaxSize)
    {
        super(ZeroPolicy.KEEP_ZERO, uiTimestampPolicy);
        this.slotCapacity = slotCapacity;
        this.slotMaxSize = slotMaxSize;
    }
}