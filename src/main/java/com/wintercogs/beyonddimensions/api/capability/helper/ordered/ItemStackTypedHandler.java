package com.wintercogs.beyonddimensions.api.capability.helper.ordered;

import com.wintercogs.beyonddimensions.api.storage.handler.impl.StackHandler;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.transfer.item.ItemResource;

/**
 * {@link StackHandler} 的物品视图，规则见 {@link ResourceStackTypedHandler}
 */
public class ItemStackTypedHandler extends ResourceStackTypedHandler<ItemResource>
{
    public ItemStackTypedHandler(StackHandler handlerStorage)
    {
        super(handlerStorage, ItemStackKey.ID, ItemResource.EMPTY, 99L);
    }

    @Override
    protected ItemStackKey toKey(ItemResource resource)
    {
        return new ItemStackKey(resource.toStack(1));
    }

    @Override
    protected ItemResource toResource(Object stack)
    {
        return stack instanceof ItemStack item && !item.isEmpty() ? ItemResource.of(item) : ItemResource.EMPTY;
    }

    @Override
    protected boolean matches(Object stack, ItemResource resource)
    {
        return stack instanceof ItemStack item && !item.isEmpty() && resource.matches(item);
    }

    @Override
    protected long maxStackSize(ItemResource resource)
    {
        return resource.getMaxStackSize();
    }
}
