package com.wintercogs.beyonddimensions.api.storage.tx;

import org.jetbrains.annotations.NotNull;

/**
 * 事务上下文视图，传递给存储层的写操作。
 * <p>
 * 持有者可以登记参与者、开启嵌套子事务或注册延迟效果，但不能直接提交或关闭外层事务。
 */
public interface TxContext
{
    /**
     * 当前嵌套深度：根事务为 {@code 0}，每嵌套一层加 {@code 1}。
     */
    int depth();

    /**
     * 在当前事务下开启一个嵌套子事务。
     */
    @NotNull Tx openNested();

    /**
     * 将参与者登记到当前事务层；同层重复登记幂等，只保留首次保存点。
     */
    void enlist(@NotNull TxParticipant participant);

    /**
     * 注册一条仅在最外层根事务提交、且所有参与者完成 {@link TxParticipant#commitRoot()} 后执行的效果。
     * <p>
     * 子事务回滚时丢弃，子事务提交时上浮至父事务；执行时根事务已关闭，效果内部可安全开启新事务。
     */
    void deferEffect(@NotNull Runnable effect);

    /**
     * 当前事务层是否仍处于开启状态。
     */
    boolean isOpen();
}
