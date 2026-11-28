package com.wintercogs.beyonddimensions.api.storage.tx;

/**
 * 事务参与者，由支持事务的存储容器持有，通过整数保存点配合增量回滚日志实现撤销与根提交。
 */
public interface TxParticipant
{
    /**
     * 在当前事务层首次登记本参与者时调用，返回当前回滚日志的保存点位置。
     */
    int savepoint();

    /**
     * 将内部状态回滚至 {@code mark}；回滚期间不得触发外部通知或副作用。
     */
    void rollback(int mark);

    /**
     * 最外层根事务提交且出栈后调用：清理回滚日志并派发本次事务的最终变更通知。
     */
    void commitRoot();
}
