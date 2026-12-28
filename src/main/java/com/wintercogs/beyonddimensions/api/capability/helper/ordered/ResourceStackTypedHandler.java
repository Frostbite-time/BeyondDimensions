package com.wintercogs.beyonddimensions.api.capability.helper.ordered;

import com.wintercogs.beyonddimensions.api.storage.handler.impl.StackHandler;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.util.BDMath;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.TransferPreconditions;
import net.neoforged.neoforge.transfer.resource.Resource;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import org.jetbrains.annotations.NotNull;

/**
 * 将 {@link StackHandler} 中的一类资源暴露为 {@link ResourceHandler}，支持事务回滚。
 * 下标就是存储的槽位号，数量与顺序不随内容变化，调用方可以在一次遍历中边取边走，也可以缓存 {@link #size()}；
 * 存着其他类型资源的槽位读作空，放不进去；容量与 {@link #isValid} 只看槽位的固定限制，不看当前内容。
 * 越界的下标不抛错：读取返回空，插入与提取返回 0
 */
public abstract class ResourceStackTypedHandler<R extends Resource> implements ResourceHandler<@NotNull R>
{
    private final StackHandler handlerStorage;
    private final Identifier typeId;
    private final R emptyResource;
    private final long emptySlotCapacity;

    protected ResourceStackTypedHandler(StackHandler handlerStorage, Identifier typeId, R emptyResource, long emptySlotCapacity)
    {
        this.handlerStorage = handlerStorage;
        this.typeId = typeId;
        this.emptyResource = emptyResource;
        this.emptySlotCapacity = emptySlotCapacity;
    }

    protected abstract IStackKey<?> toKey(R resource);

    /**
     * stack 对应的资源；不是这一类的堆叠时返回空资源
     */
    protected abstract R toResource(Object stack);

    protected abstract boolean matches(Object stack, R resource);

    protected abstract long maxStackSize(R resource);

    private boolean inRange(int index)
    {
        return index >= 0 && index < handlerStorage.getSlots();
    }

    /**
     * 槽位里这一类资源的内容；越界、为空或是其他类型时返回 null
     */
    private KeyAmount contentAt(int index)
    {
        if (!inRange(index)) return null;
        KeyAmount content = handlerStorage.getStackBySlot(index);
        return content.isEmpty() || !content.key().getTypeId().equals(typeId) ? null : content;
    }

    /**
     * 优先使用缓存的堆叠，避免每次读取都复制
     */
    private Object stackOf(KeyAmount content)
    {
        Object cached = handlerStorage.getOutStackByKey(content.key());
        return cached != null ? cached : content.key().copyStack();
    }

    @Override
    public int size()
    {
        return handlerStorage.getSlots();
    }

    @Override
    public R getResource(int index)
    {
        KeyAmount content = contentAt(index);
        return content == null ? emptyResource : toResource(stackOf(content));
    }

    @Override
    public long getAmountAsLong(int index)
    {
        KeyAmount content = contentAt(index);
        return content == null ? 0L : Math.max(0L, content.amount());
    }

    @Override
    public long getCapacityAsLong(int index, R resource)
    {
        if (!inRange(index)) return 0L;
        if (!resource.isEmpty() && !isValid(index, resource)) return 0L;

        long byType = resource.isEmpty() ? emptySlotCapacity : maxStackSize(resource);
        return Math.max(0L, Math.min(byType, handlerStorage.getSlotCapacity(index)));
    }

    @Override
    public boolean isValid(int index, R resource)
    {
        TransferPreconditions.checkNonEmpty(resource);
        return inRange(index) && handlerStorage.isStackValid(index, toKey(resource));
    }

    @Override
    public int insert(int index, R resource, int amount, @NotNull TransactionContext transaction)
    {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        if (amount == 0 || !inRange(index)) return 0;

        IStackKey<?> key = toKey(resource);
        if (handlerStorage.insert(index, key, amount, true).amount() >= amount) return 0;

        handlerStorage.recordSlot(index, transaction);
        KeyAmount left = handlerStorage.insert(index, key, amount, false);
        return BDMath.clampLongToInt(Math.max(0L, amount - left.amount()));
    }

    /**
     * 先并入已有的同种资源，再使用空槽位
     */
    @Override
    public int insert(R resource, int amount, @NotNull TransactionContext transaction)
    {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);

        int inserted = 0;
        int firstEmpty = size();
        for (int index = 0; index < size() && inserted < amount; index++)
        {
            if (!handlerStorage.getStackBySlot(index).isEmpty())
                inserted += insert(index, resource, amount - inserted, transaction);
            else if (firstEmpty == size())
                firstEmpty = index;
        }
        for (int index = firstEmpty; index < size() && inserted < amount; index++)
        {
            if (handlerStorage.getStackBySlot(index).isEmpty())
                inserted += insert(index, resource, amount - inserted, transaction);
        }
        return inserted;
    }

    @Override
    public int extract(int index, R resource, int amount, @NotNull TransactionContext transaction)
    {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        if (amount == 0) return 0;

        KeyAmount content = contentAt(index);
        if (content == null || !matches(stackOf(content), resource)) return 0;
        if (handlerStorage.extract(index, amount, true).amount() <= 0L) return 0;

        handlerStorage.recordSlot(index, transaction);
        KeyAmount taken = handlerStorage.extract(index, amount, false);
        return BDMath.clampLongToInt(Math.max(0L, taken.amount()));
    }
}
