package com.wintercogs.beyonddimensions.api.dimensionnet;

import com.wintercogs.beyonddimensions.api.dimensionnet.rule.UnifiedStorageRules;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered.UnorderedStackHandlerRemoveZero;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.TxContext;
import net.minecraft.tags.TagKey;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Predicate;

/**
 * 维度网络的统一存储：
 * - 策略采用“到0即删除”（继承 {@link UnorderedStackHandlerRemoveZero}）
 * - 在 {@link #onChange()} 时对接 {@link DimensionsNet#setDirty()} 并广播变更
 * - 资源进出经过 {@link UnifiedStorageRules}，计划试算与效果延迟复用当前事务
 */
public class UnifiedStorage extends UnorderedStackHandlerRemoveZero
{
    // 规则计算计划期间，同一线程不允许直接改动任何统一存储
    private static final ThreadLocal<int[]> PLANNING = ThreadLocal.withInitial(() -> new int[1]);

    private final DimensionsNet net;

    public UnifiedStorage(DimensionsNet net, UiTimestampPolicy uiTimestampPolicy)
    {
        super(uiTimestampPolicy);
        this.net = net;
    }

    public UnifiedStorage(DimensionsNet net, UiTimestampPolicy uiTimestampPolicy, long slotCapacity, int slotMaxSize)
    {
        super(uiTimestampPolicy, slotCapacity, slotMaxSize);
        this.net = net;
    }

    /**
     * 返回一个“完全不可用”的空实现（0容量、0槽位），对外表现为全空容器且不会做脏标记
     */
    public static UnifiedStorage getEmpty()
    {
        return new UnifiedStorage(null, UiTimestampPolicy.NONE, 0, 0)
        {
            @Override
            public void onChange()
            {
            }

            @Override
            public long getSlotCapacity()
            {
                return 0L;
            }

            @Override
            public int getSlotMaxSize()
            {
                return 0;
            }

            @Override
            public long getSlotCapacity(int slot)
            {
                return 0L;
            }

            @Override
            public boolean isEmpty()
            {
                return true;
            }

            @Override
            public void setSlotCapacity(long capacity)
            {
            }

            @Override
            public void setSlotMaxSize(int maxSize)
            {
            }

            @Override
            public void setZeroPolicy(@NotNull ZeroPolicy policy)
            {
            }

            @Override
            public void deserializeNBT(net.minecraft.core.HolderLookup.Provider provider, net.minecraft.nbt.CompoundTag tag)
            {
            }

            @Override
            public @NotNull KeyAmount insert(IStackKey<?> key, long amount, @Nullable Predicate<IStackKey<?>> admits, @NotNull TxContext tx)
            {
                Objects.requireNonNull(tx);
                return new KeyAmount(Objects.requireNonNullElse(key, EmptyStackKey.INSTANCE), Math.max(0L, amount));
            }

            @Override
            public long setAmountByKey(IStackKey<?> key, long amount, @NotNull TxContext tx)
            {
                return 0L;
            }

            @Override
            public long setAmountByKey(IStackKey<?> key, long amount, boolean notify)
            {
                return 0L;
            }

            @Override
            public void setStackDirectly(int slot, IStackKey<?> newKey, long amount, @NotNull TxContext tx)
            {
            }

            @Override
            public void setStackDirectly(int slot, IStackKey<?> newKey, long amount, boolean notify)
            {
            }
        };
    }

    @Nullable
    public DimensionsNet getNet()
    {
        return net;
    }

    @Override
    public void onChange()
    {
        if (net != null)
        {
            net.setDirty();
        }
        super.onChange();
    }

    @Override
    public void clearStorage(@NotNull TxContext tx)
    {
        checkNotPlanning();
        super.clearStorage(tx);
    }

    @Override
    public long setAmountByKey(IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        checkNotPlanning();
        return super.setAmountByKey(key, amount, tx);
    }

    @Override
    public long setAmountByKey(IStackKey<?> key, long amount, boolean notify)
    {
        checkNotPlanning();
        return super.setAmountByKey(key, amount, notify);
    }

    @Override
    public void setStackDirectly(int slot, IStackKey<?> newKey, long amount, @NotNull TxContext tx)
    {
        checkNotPlanning();
        super.setStackDirectly(slot, newKey, amount, tx);
    }

    @Override
    public void setStackDirectly(int slot, IStackKey<?> newKey, long amount, boolean notify)
    {
        checkNotPlanning();
        super.setStackDirectly(slot, newKey, amount, notify);
    }

    @Override
    public void setZeroPolicy(@NotNull ZeroPolicy policy)
    {
        checkNotPlanning();
        super.setZeroPolicy(policy);
    }

    @Override
    public void setSlotCapacity(long capacity)
    {
        checkNotPlanning();
        super.setSlotCapacity(capacity);
    }

    @Override
    public void setSlotMaxSize(int maxSize)
    {
        checkNotPlanning();
        super.setSlotMaxSize(maxSize);
    }

    @Override
    public void deserializeNBT(net.minecraft.core.HolderLookup.Provider provider, net.minecraft.nbt.CompoundTag tag)
    {
        checkNotPlanning();
        super.deserializeNBT(provider, tag);
    }

    @Override
    public @NotNull KeyAmount insert(IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        return insert(key, amount, (Predicate<IStackKey<?>>) null, tx);
    }

    /**
     * 在事务中插入，并且只接收最终加入网络的每种资源都满足 admits 的部分，规则转换出的资源同样要满足。
     *
     * @param admits null 表示不限
     * @return 余量，总是传入的那种资源
     */
    public @NotNull KeyAmount insert(IStackKey<?> key, long amount, @Nullable Predicate<IStackKey<?>> admits, @NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        checkNotPlanning();
        if (key == null || key.isEmpty() || amount <= 0L)
            return new KeyAmount(Objects.requireNonNullElse(key, EmptyStackKey.INSTANCE), Math.max(0L, amount));
        // 没有网络的空存储不走规则，免得销毁类规则在没有网络时吞掉东西
        if (net == null || !StorageTransaction.hasInsertRule(key))
        {
            if (admits != null && !admits.test(key))
                return new KeyAmount(key, amount);
            return super.insert(key, amount, tx);
        }
        StorageTransaction ruleExec = new StorageTransaction(this, admits);
        long accepted = ruleExec.insert(key, amount, tx);
        return new KeyAmount(key, amount - accepted);
    }

    @Override
    public @NotNull KeyAmount extract(int slot, long amount, @NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        checkNotPlanning();
        if (amount <= 0L)
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);

        KeyAmount stack = getStackBySlot(slot);
        if (stack.isEmpty())
            return stack;

        return extract(stack.key(), amount, false, tx);
    }

    /**
     * 在事务中交出网络里现成的资源；模糊匹配时先定下数量最多的变体，规则看到的就是它。
     */
    @Override
    public @NotNull KeyAmount extract(IStackKey<?> key, long amount, boolean fuzzy, @NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        checkNotPlanning();
        if (key == null || key.isEmpty() || amount <= 0L)
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        IStackKey<?> target = fuzzy ? mostAbundantVariant(key) : key;
        if (target == null || target.isEmpty())
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        if (net == null || !StorageTransaction.hasExtractRule(target))
            return super.extract(target, amount, false, tx);
        StorageTransaction ruleExec = new StorageTransaction(this, null);
        long delivered = ruleExec.extract(target, amount, tx);
        return new KeyAmount(target, delivered);
    }

    @Override
    public @NotNull KeyAmount extract(TagKey<?> tagKey, long amount, @NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        checkNotPlanning();
        var key = tagIndex().get(tagKey).stream().findFirst();
        if (key.isEmpty() || amount <= 0L)
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);

        return extract(key.get(), amount, false, tx);
    }

    /* ---------- 供规则执行器使用 ---------- */

    static void beginPlanning()
    {
        PLANNING.get()[0]++;
    }

    static void endPlanning()
    {
        PLANNING.get()[0]--;
    }

    private static void checkNotPlanning()
    {
        if (PLANNING.get()[0] > 0)
            throw new IllegalStateException("A storage rule tried to modify a network storage while planning; put the change in its plan instead");
    }

    /**
     * 不经过规则加入，返回没放下的数量，仅供规则执行器在活跃事务内调用
     */
    long addWithoutRules(IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        return super.insert(key, amount, tx).amount();
    }

    /**
     * 不经过规则扣除，返回扣除的数量，仅供规则执行器在活跃事务内调用
     */
    long removeWithoutRules(IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        return super.extract(key, amount, false, tx).amount();
    }
}
