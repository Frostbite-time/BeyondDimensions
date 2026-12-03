package com.wintercogs.beyonddimensions.api.capability.helper.wrapper;

import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

public class ItemHandlerWrapper implements IStackHandlerWrapper<ItemStack>
{
    private final IItemHandler itemHandler;

    public ItemHandlerWrapper(Object itemHandler)
    {
        this.itemHandler = (IItemHandler) itemHandler;
    }

    @Override
    public ResourceLocation getTypeId()
    {
        return ItemStackKey.ID;
    }

    @Override
    public int getSlots()
    {
        return itemHandler.getSlots();
    }

    @Override
    public ItemStack getStackInSlot(int slot)
    {
        return itemHandler.getStackInSlot(slot);
    }

    @Override
    public long getCapacity(int slot)
    {
        return itemHandler.getSlotLimit(slot);
    }

    @Override
    public boolean isStackValid(int slot, ItemStack stack)
    {
        return itemHandler.isItemValid(slot, stack);
    }

    @Override
    public long insert(int slot, ItemStack stack, boolean sim)
    {
        if (stack.isEmpty()) return 0L;
        return stack.getCount() - itemHandler.insertItem(slot, stack, sim).getCount();
    }

    @Override
    public long insert(ItemStack stack, boolean sim)
    {
        if (stack.isEmpty()) return 0L;
        int original = stack.getCount();
        ItemStack remaining = stack;
        // 遍历每个槽位进行插入
        for (int i = 0; i < getSlots(); i++)
        {
            remaining = itemHandler.insertItem(i, remaining, sim);
            if (remaining.isEmpty())
                return original;
        }
        return original - remaining.getCount();
    }

    @Override
    public long extract(int slot, long amount, boolean sim)
    {
        return itemHandler.extractItem(slot, (int) Math.min(amount, Integer.MAX_VALUE), sim).getCount();
    }

    @Override
    public long extract(ItemStack stack, boolean sim)
    {
        if (stack.isEmpty()) return 0;
        int remaining = stack.getCount();
        int currentNum = 0;
        // 遍历每个对应槽位进行提取，不修改入参 stack
        for (int i = 0; i < getSlots(); i++)
        {
            if (ItemStack.isSameItemSameComponents(itemHandler.getStackInSlot(i), stack))
            {
                int extracting = itemHandler.extractItem(i, remaining, sim).getCount();
                remaining -= extracting;
                currentNum += extracting;
                if (remaining <= 0)
                    break;
            }
        }
        return currentNum;
    }
}
