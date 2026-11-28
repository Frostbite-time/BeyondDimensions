package com.wintercogs.beyonddimensions.api.storage.handler;

import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.tx.TxContext;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * 通用资源存储接口。
 * <p>
 * 读取方法直接观察当前线程可见的状态（活跃事务中可读取未提交的修改）；
 * 写入方法均在 {@link TxContext} 中执行，变更在最外层根事务提交时统一派发通知，未提交则回滚。
 */
public interface IStackHandler
{
    /**
     * 获取只读存储视图
     */
    List<KeyAmount> getStorage();

    /**
     * 存储内容变更后调用（如持久化脏标记、方块更新、订阅广播）。
     */
    void onChange();

    /**
     * 获取当前容器的槽位数量
     */
    default int getSlots()
    {
        return getStorage().size();
    }

    /**
     * 在事务中清空容器
     */
    void clearStorage(@NotNull TxContext tx);

    /**
     * 获取指定槽位的堆叠，不要直接修改
     *
     * @param slot 槽位索引
     * @return 获取的堆叠，不会返回 null（空槽返回 EmptyStackKey + 0）
     */
    @NotNull KeyAmount getStackBySlot(int slot);

    /**
     * 根据传入的堆叠种类精确匹配（包括类型、内容、组件，但不包括堆叠的当前数量），并返回找到的堆叠。不要直接修改
     *
     * @param key 目标堆叠
     * @return 找到的堆叠，不会返回 null
     */
    @NotNull KeyAmount getStackByKey(IStackKey<?> key);

    /**
     * 当前存储是否存在此堆叠，精确匹配
     */
    boolean hasStack(IStackKey<?> key);

    /**
     * 在事务中直接设置指定槽位的堆叠，仅在明确需要覆写槽位时使用
     */
    void setStackDirectly(int slot, IStackKey<?> key, long amount, @NotNull TxContext tx);

    /**
     * 在事务中直接追加一个堆叠，仅在明确需要直接写入时使用
     */
    void addStackDirectly(IStackKey<?> key, long amount, @NotNull TxContext tx);

    /**
     * 在事务中尝试将指定数量的堆叠插入指定槽位，返回未放入的余量。
     *
     * @param slot   槽位索引
     * @param key    资源键
     * @param amount 插入数量
     * @param tx     当前活跃事务上下文
     * @return 未放入的剩余堆叠
     */
    @NotNull KeyAmount insert(int slot, IStackKey<?> key, long amount, @NotNull TxContext tx);

    /**
     * 在事务中尝试插入指定数量的堆叠，返回未放入的余量。
     *
     * @param key    资源键
     * @param amount 插入数量
     * @param tx     当前活跃事务上下文
     * @return 未放入的剩余堆叠
     */
    @NotNull KeyAmount insert(IStackKey<?> key, long amount, @NotNull TxContext tx);

    /**
     * 便捷方法：在事务中向指定槽位插入并返回实际接收的数量。
     */
    default long insertAmount(int slot, IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        if (key == null || key.isEmpty() || amount <= 0L) return 0L;
        long left = insert(slot, key, amount, tx).amount();
        return Math.max(0L, amount - left);
    }

    /**
     * 便捷方法：在事务中插入并返回实际接收的数量。
     */
    default long insertAmount(IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        if (key == null || key.isEmpty() || amount <= 0L) return 0L;
        long left = insert(key, amount, tx).amount();
        return Math.max(0L, amount - left);
    }

    /**
     * 在事务中尝试从指定槽位提取指定数量的堆叠，返回实际提取到的堆叠。
     *
     * @param slot   槽位索引
     * @param amount 提取数量
     * @param tx     当前活跃事务上下文
     * @return 实际提取到的堆叠（越界或为空时返回空堆叠）
     */
    @NotNull KeyAmount extract(int slot, long amount, @NotNull TxContext tx);

    /**
     * 在事务中按资源键提取堆叠，返回实际提取到的堆叠。
     *
     * @param key    资源键
     * @param amount 提取数量
     * @param fuzzy  是否模糊匹配
     * @param tx     当前活跃事务上下文
     * @return 实际提取到的堆叠
     */
    @NotNull KeyAmount extract(IStackKey<?> key, long amount, boolean fuzzy, @NotNull TxContext tx);

    /**
     * 在事务中按资源键精确提取堆叠，返回实际提取到的堆叠。
     */
    default @NotNull KeyAmount extract(IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        return extract(key, amount, false, tx);
    }

    /**
     * 与 key 模糊匹配（{@link IStackKey#isSame}）的全部资源及数量，不含数量为 0 的
     */
    default List<KeyAmount> getFuzzyMatches(IStackKey<?> key)
    {
        List<KeyAmount> out = new ArrayList<>();
        if (key == null) return out;
        for (KeyAmount stack : getStorage())
        {
            if (!stack.isEmpty() && stack.key().isSame(key)) out.add(stack);
        }
        return out;
    }

    /**
     * 指定的槽位最大容量是多少？
     */
    long getSlotCapacity(int slot);

    /**
     * 指定的堆叠在一般情况下是否能插入指定的槽位？
     */
    boolean isStackValid(int slot, IStackKey<?> key);

    /**
     * 当前容器内是否存有物品
     */
    boolean isEmpty();
}
