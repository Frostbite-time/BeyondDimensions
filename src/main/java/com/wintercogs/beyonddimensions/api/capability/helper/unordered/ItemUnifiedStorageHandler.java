package com.wintercogs.beyonddimensions.api.capability.helper.unordered;

import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.transfer.item.ItemResource;

/**
 * {@link UnifiedStorage} 的物品视图，规则见 {@link ResourceUnifiedStorageHandler}
 */
public class ItemUnifiedStorageHandler extends ResourceUnifiedStorageHandler<ItemResource>
{
    public ItemUnifiedStorageHandler(UnifiedStorage storage)
    {
        super(storage, ItemStackKey.ID, ItemResource.EMPTY);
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
}
