package com.wintercogs.beyonddimensions.api.capability.helper.ordered;

import com.wintercogs.beyonddimensions.api.storage.handler.impl.ordered.StackHandler;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.ordered.StackHandler.SlotBucket;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.util.BDMath;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import org.jetbrains.annotations.NotNull;

/**
 * 仅基于桶（Item 桶 + Empty 桶）进行索引映射的 IItemHandler 视图。
 * - 可视槽位 = ItemStackKey 桶槽位 + EmptyStackKey 桶槽位（顺序：先 Item，后 Empty）。
 * - getStackInSlot 直接使用缓存对象并设数量（高频无拷贝）；若缓存为空/为空栈则返回 EMPTY。
 */
public class ItemStackTypedHandler implements IItemHandler, IItemHandlerModifiable
{
    private static final ResourceLocation ITEM_TYPE = ItemStackKey.ID;

    private final StackHandler handlerStorage;

    public ItemStackTypedHandler(StackHandler handlerStorage)
    {
        this.handlerStorage = handlerStorage;
    }

    private int resolveItemSlot(int visibleSlot)
    {
        if (visibleSlot < 0) return -1;
        SlotBucket itemBucket = handlerStorage.getBucket(ITEM_TYPE).orElse(null);
        return (itemBucket != null && visibleSlot < itemBucket.size()) ? itemBucket.get(visibleSlot) : -1;
    }

    private int resolveActualIndex(int visibleSlot)
    {
        if (visibleSlot < 0) return -1;
        SlotBucket itemBucket = handlerStorage.getBucket(ITEM_TYPE).orElse(null);
        int items = itemBucket == null ? 0 : itemBucket.size();
        if (visibleSlot < items)
        {
            return itemBucket.get(visibleSlot);
        }
        int rest = visibleSlot - items;
        SlotBucket emptyBucket = handlerStorage.getBucket(EmptyStackKey.INSTANCE).orElse(null);
        return (emptyBucket != null && rest < emptyBucket.size()) ? emptyBucket.get(rest) : -1;
    }

    @Override
    public int getSlots()
    {
        SlotBucket itemBucket = handlerStorage.getBucket(ITEM_TYPE).orElse(null);
        SlotBucket emptyBucket = handlerStorage.getBucket(EmptyStackKey.INSTANCE).orElse(null);
        return (itemBucket == null ? 0 : itemBucket.size()) + (emptyBucket == null ? 0 : emptyBucket.size());
    }

    @Override
    public @NotNull ItemStack getStackInSlot(int slot)
    {
        int actualIndex = resolveItemSlot(slot);
        if (actualIndex < 0) return ItemStack.EMPTY;

        IStackKey<?> key = handlerStorage.getKeyBySlot(actualIndex);
        if (key == EmptyStackKey.INSTANCE) return ItemStack.EMPTY;

        long amount = handlerStorage.getAmountBySlot(actualIndex);
        int shown = BDMath.clampLongToInt(amount);
        if (shown <= 0) return ItemStack.EMPTY;

        Object cached = handlerStorage.getOutStackByKey(key);
        if (!(cached instanceof ItemStack item) || item.isEmpty()) return ItemStack.EMPTY;

        item.setCount(shown);
        return item;
    }

    @Override
    public void setStackInSlot(int slot, @NotNull ItemStack stack)
    {
        int actualIndex = resolveActualIndex(slot);
        if (actualIndex < 0) return;

        if (stack.isEmpty())
        {
            Tx.commitVoid(tx -> handlerStorage.setStackDirectly(actualIndex, EmptyStackKey.INSTANCE, 0, tx));
            return;
        }

        Tx.commitVoid(tx -> handlerStorage.setStackDirectly(actualIndex, new ItemStackKey(stack), stack.getCount(), tx));
    }

    @Override
    public @NotNull ItemStack insertItem(int slot, ItemStack stack, boolean simulate)
    {
        if (stack.isEmpty()) return ItemStack.EMPTY;

        int actualIndex = resolveActualIndex(slot);
        if (actualIndex < 0) return stack.copy();

        KeyAmount rem;
        try (Tx tx = Tx.openOrNested())
        {
            rem = handlerStorage.insert(actualIndex, new ItemStackKey(stack), stack.getCount(), tx);
            if (!simulate) tx.commit();
        }
        if (rem.isEmpty()) return ItemStack.EMPTY;
        Object leftover = rem.toStack();
        return (leftover instanceof ItemStack is) ? is : stack.copy();
    }

    @Override
    public @NotNull ItemStack extractItem(int slot, int amount, boolean simulate)
    {
        if (amount <= 0) return ItemStack.EMPTY;

        int actualIndex = resolveItemSlot(slot);
        if (actualIndex < 0) return ItemStack.EMPTY;

        KeyAmount taken;
        try (Tx tx = Tx.openOrNested())
        {
            taken = handlerStorage.extract(actualIndex, amount, tx);
            if (!simulate) tx.commit();
        }
        if (taken.isEmpty()) return ItemStack.EMPTY;
        Object out = taken.toStack();
        return (out instanceof ItemStack is) ? is : ItemStack.EMPTY;
    }

    @Override
    public int getSlotLimit(int slot)
    {
        int actualIndex = resolveItemSlot(slot);
        if (actualIndex < 0) return 99;

        IStackKey<?> key = handlerStorage.getKeyBySlot(actualIndex);
        long byType = (key == EmptyStackKey.INSTANCE) ? 99 : key.getVanillaMaxStackSize();
        long byCap = handlerStorage.getSlotCapacity(actualIndex);
        return BDMath.clampLongToInt(Math.min(byType, byCap));
    }

    @Override
    public boolean isItemValid(int slot, @NotNull ItemStack stack)
    {
        return true;
    }
}
