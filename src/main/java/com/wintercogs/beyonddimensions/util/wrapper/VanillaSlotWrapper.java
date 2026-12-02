package com.wintercogs.beyonddimensions.util.wrapper;

import com.wintercogs.beyonddimensions.api.capability.helper.wrapper.IStackHandlerWrapper;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.wrapper.InvWrapper;

import java.util.Objects;

/**
 * 将单个原版菜单 {@link Slot} 包装为 1 槽 {@link IStackHandlerWrapper}，以便接入 {@link com.wintercogs.beyonddimensions.util.ResourceTransfer}。
 * <p>
 * 相比直接对 {@code slot.container} 使用 {@link InvWrapper}，本包装额外尊重菜单槽位自身的
 * {@link Slot#mayPlace(ItemStack)}、{@link Slot#getMaxStackSize(ItemStack)} 与 {@link Slot#safeInsert(ItemStack)} 规则。
 */
public record VanillaSlotWrapper(Slot slot) implements IStackHandlerWrapper<ItemStack>
{
    public VanillaSlotWrapper
    {
        Objects.requireNonNull(slot);
    }

    @Override
    public ResourceLocation getTypeId()
    {
        return ItemStackKey.ID;
    }

    @Override
    public int getSlots()
    {
        return 1;
    }

    @Override
    public ItemStack getStackInSlot(int index)
    {
        return index == 0 ? slot.getItem() : ItemStack.EMPTY;
    }

    @Override
    public long getCapacity(int index)
    {
        return index == 0 ? slot.getMaxStackSize() : 0L;
    }

    @Override
    public boolean isStackValid(int index, ItemStack stack)
    {
        return index == 0 && slot.mayPlace(stack);
    }

    @Override
    public long insert(int index, ItemStack stack, boolean sim)
    {
        if (index != 0 || stack.isEmpty())
            return stack.getCount();
        if (!slot.mayPlace(stack))
            return stack.getCount();
        if (sim)
        {
            ItemStack existing = slot.getItem();
            int slotCap = slot.getMaxStackSize(stack);
            int slotRoom = existing.isEmpty() ? slotCap : Math.max(0, slotCap - existing.getCount());
            if (slotRoom <= 0)
                return stack.getCount();
            int containerAccepted = stack.getCount() - new InvWrapper(slot.container)
                    .insertItem(slot.getContainerSlot(), stack, true).getCount();
            int accepted = Math.min(containerAccepted, slotRoom);
            return stack.getCount() - accepted;
        }
        return slot.safeInsert(stack.copy()).getCount();
    }

    @Override
    public long insert(ItemStack stack, boolean sim)
    {
        return insert(0, stack, sim);
    }

    @Override
    public long extract(int index, long amount, boolean sim)
    {
        if (index != 0 || amount <= 0L)
            return 0L;
        ItemStack existing = slot.getItem();
        if (existing.isEmpty())
            return 0L;
        int requested = (int) Math.min(amount, existing.getCount());
        if (sim)
        {
            return new InvWrapper(slot.container).extractItem(slot.getContainerSlot(), requested, true).getCount();
        }
        ItemStack removed = slot.remove(requested);
        if (!removed.isEmpty())
        {
            slot.setChanged();
        }
        return removed.getCount();
    }

    @Override
    public long extract(ItemStack stack, boolean sim)
    {
        if (stack.isEmpty() || !ItemStack.isSameItemSameComponents(slot.getItem(), stack))
            return 0L;
        return extract(0, stack.getCount(), sim);
    }
}
