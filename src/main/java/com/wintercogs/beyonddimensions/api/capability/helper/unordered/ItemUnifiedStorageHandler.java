package com.wintercogs.beyonddimensions.api.capability.helper.unordered;

import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered.AbstractUnorderedStackHandler.TypeBucket;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.util.BDMath;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import org.jetbrains.annotations.NotNull;

// 以IStackType为基础实现IItemHandler的类
public class ItemUnifiedStorageHandler implements IItemHandler, IItemHandlerModifiable
{
    private final UnifiedStorage storage;

    public ItemUnifiedStorageHandler(UnifiedStorage storage)
    {
        this.storage = storage;
    }

    @Override
    public int getSlots()
    {
        // 默认返回长度比实际大1，可以让其他模组不因为存储长度而无法插入物品
        int size = storage.getBucket(ItemStackKey.ID).map(TypeBucket::size).orElse(0);
        return storage.isFullSlotsSize() ? size : size + 1;
    }

    @Override
    public @NotNull ItemStack getStackInSlot(int slot)
    {
        if (slot < 0) return ItemStack.EMPTY;
        return storage.getBucket(ItemStackKey.ID)
                .filter(bucket -> slot < bucket.size())
                .map(bucket -> {
                    if (bucket.getOutStack(slot) instanceof ItemStack itemStack)
                    {
                        if (!itemStack.isEmpty())
                        {
                            itemStack.setCount(BDMath.clampLongToInt(bucket.getAmount(slot)));
                        }
                        return itemStack;
                    }
                    return ItemStack.EMPTY;
                })
                .orElse(ItemStack.EMPTY);
    }

    @Override
    public void setStackInSlot(int slot, @NotNull ItemStack itemStack)
    {
        Tx.commitVoid(tx -> {
            var bucketOpt = storage.getBucket(ItemStackKey.ID);
            int bucketSize = bucketOpt.map(TypeBucket::size).orElse(0);
            IStackKey<?> oldKey = slot >= 0
                    ? bucketOpt.filter(bucket -> slot < bucket.size()).map(bucket -> bucket.get(slot)).orElse(null)
                    : null;

            IStackKey<?> newKey = itemStack.isEmpty() ? null : new ItemStackKey(itemStack);
            long newCount = itemStack.getCount();

            if (oldKey != null)
            {
                if (oldKey.equals(newKey))
                {
                    storage.setAmountByKey(oldKey, newCount, tx);
                    return;
                }
                storage.setAmountByKey(oldKey, 0, tx);
            }
            else if (storage.isFullSlotsSize() || slot != bucketSize)
            {
                return;
            }

            if (newKey == null) return;

            storage.setAmountByKey(newKey, newCount, tx);
        });
    }

    @Override
    public @NotNull ItemStack insertItem(int slot, @NotNull ItemStack itemStack, boolean sim)
    {
        if (itemStack.isEmpty()) return ItemStack.EMPTY;
        KeyAmount remaining;
        try (Tx tx = Tx.openOrNested())
        {
            remaining = storage.insert(new ItemStackKey(itemStack), itemStack.getCount(), tx);
            if (!sim) tx.commit();
        }
        if (!remaining.isEmpty() && remaining.toStack() instanceof ItemStack stack)
            return stack;
        return ItemStack.EMPTY;
    }

    @Override
    public @NotNull ItemStack extractItem(int slot, int count, boolean sim)
    {
        if (count <= 0 || slot < 0) return ItemStack.EMPTY;
        return storage.getBucket(ItemStackKey.ID)
                .filter(bucket -> slot < bucket.size())
                .map(bucket -> bucket.get(slot))
                .map(key -> {
                    KeyAmount extracted;
                    try (Tx tx = Tx.openOrNested())
                    {
                        extracted = storage.extract(key, count, false, tx);
                        if (!sim) tx.commit();
                    }
                    if (extracted.isEmpty()) return ItemStack.EMPTY;
                    return extracted.toStack() instanceof ItemStack itemStack ? itemStack : ItemStack.EMPTY;
                })
                .orElse(ItemStack.EMPTY);
    }

    @Override
    public int getSlotLimit(int slot)
    {
        return BDMath.clampLongToInt(storage.getSlotCapacity(0));
    }

    @Override
    public boolean isItemValid(int slot, @NotNull ItemStack itemStack)
    {
        return true;
    }
}
