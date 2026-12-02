package com.wintercogs.beyonddimensions.api.dimensionnet.rule;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;

/**
 * 交给规则的一步规划上下文。
 * <p>
 * 规划阶段按每 1 个请求资源决策，不暴露本次请求数量；{@link #stored} 与 {@link #net} 读取到的都是本次操作开始前的初始状态。
 */
public interface StorageRequest
{
    /**
     * 这一步处理的资源
     */
    IStackKey<?> key();

    /**
     * 所在的维度网络
     */
    DimensionsNet net();

    /**
     * 网络里现有的数量（本次规则操作开始前的存量，不包含本次操作自身的待提交变化）
     */
    long stored(IStackKey<?> key);
}
