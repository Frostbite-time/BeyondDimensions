package com.wintercogs.beyonddimensions.common.menu.interaction;

import com.wintercogs.beyonddimensions.api.capability.helper.CapabilityHelper;
import com.wintercogs.beyonddimensions.api.capability.helper.wrapper.IStackHandlerWrapper;
import com.wintercogs.beyonddimensions.api.capability.helper.wrapper.StackHandlerWrapperHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.ItemCapability;
import net.neoforged.neoforge.transfer.access.ItemAccess;
import net.neoforged.neoforge.transfer.item.VanillaContainerWrapper;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/**
 * 单独放着的一个容器物品（桶、储罐、电池等）。装入与倒出都可能把它换成另一种物品，如空桶变成水桶，
 * 所以把它放在一格临时容器里操作，结束后从 {@link #stack} 取回
 */
final class HeldContainer
{
    private final SimpleContainer slot = new SimpleContainer(1);
    private final ItemAccess access = ItemAccess.forHandlerIndexStrict(VanillaContainerWrapper.of(slot), 0);

    /**
     * 只取其中一个，传入的堆叠不会被修改
     */
    HeldContainer(ItemStack stack)
    {
        slot.setItem(0, stack.copyWithCount(1));
    }

    /**
     * 操作之后的容器
     */
    ItemStack stack()
    {
        return slot.getItem(0);
    }

    /**
     * 容器存放这种资源的能力；没有时为 null
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    @Nullable IStackHandlerWrapper<Object> wrapper(Identifier typeId)
    {
        ItemCapability<?, ItemAccess> capability = CapabilityHelper.ItemCapabilityMap.get(typeId);
        Function getter = StackHandlerWrapperHelper.stackWrappers.get(typeId);
        if (capability == null || getter == null || slot.isEmpty())
            return null;
        Object handler = stack().getCapability(capability, access);
        return handler == null ? null : (IStackHandlerWrapper<Object>) getter.apply(handler);
    }
}
