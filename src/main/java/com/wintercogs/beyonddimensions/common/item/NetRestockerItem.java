package com.wintercogs.beyonddimensions.common.item;

import com.wintercogs.beyonddimensions.api.capability.helper.wrapper.ItemHandlerWrapper;
import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.machine.MachineType;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.common.init.BDDataComponents;
import com.wintercogs.beyonddimensions.common.init.BDMachineSettings;
import com.wintercogs.beyonddimensions.common.init.BDMachineTypes;
import com.wintercogs.beyonddimensions.common.machine.setting.FuzzyMode;
import com.wintercogs.beyonddimensions.common.machine.setting.ReceiveMode;
import com.wintercogs.beyonddimensions.common.menu.NetRestockerMenu;
import com.wintercogs.beyonddimensions.util.BDMath;
import com.wintercogs.beyonddimensions.util.ResourceTransfer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.PlayerInvWrapper;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

public class NetRestockerItem extends BaseMachineItem
{
    public static final int capacity = 41;

    public NetRestockerItem(Properties properties)
    {
        super(properties.stacksTo(1));
    }

    @Override
    public @NotNull InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand usedHand)
    {
        super.use(level, player, usedHand);
        ItemStack itemstack = player.getItemInHand(usedHand);
        if (usedHand != InteractionHand.MAIN_HAND || player.isShiftKeyDown())
        {
            return InteractionResultHolder.fail(itemstack);
        }

        if (!level.isClientSide())
        {
            player.openMenu(new SimpleMenuProvider((containerId, inv, serverPlayer) ->
                            new NetRestockerMenu(containerId, inv, itemstack),
                            Component.translatable("menu.title.beyonddimensions.restocker_menu")),
                    buf -> buf.writeEnum(usedHand));
        }
        return InteractionResultHolder.sidedSuccess(itemstack, level.isClientSide());
    }

    @Override
    public void checkComponents(ItemStack stack)
    {
        super.checkComponents(stack);
        ensureSlots(stack, capacity);
    }

    @Override
    public MachineType machineType()
    {
        return BDMachineTypes.NET_RESTOCKER.get();
    }

    @Override
    public boolean shouldWork(ItemStack stack, Level level, Entity holder, int slotId, boolean isSelected)
    {
        return super.shouldWork(stack, level, holder, slotId, isSelected)
                && NetedItem.getNet(stack) != null;
    }

    @Override
    public void workContent(ItemStack stack, Level level, Entity holder, int slotId, boolean isSelected)
    {
        super.workContent(stack, level, holder, slotId, isSelected);

        UnifiedStorage storage = NetedItem.getNet(stack).getUnifiedStorage();
        List<KeyAmount> templates = stack.getOrDefault(BDDataComponents.ISTACK_SLOTS, new ArrayList<>());

        FuzzyMode fuzzyMode = settings(stack).get(BDMachineSettings.FUZZY.get());
        ReceiveMode receiveMode = settings(stack).get(BDMachineSettings.RECEIVE.get());

        IItemHandler handler;
        boolean isPlayer = holder instanceof Player;
        if (holder instanceof Player player)
        {
            handler = new PlayerInvWrapper(player.getInventory());
        }
        else if (holder instanceof LivingEntity living)
        {
            handler = living.getCapability(Capabilities.ItemHandler.ENTITY);
            if (handler == null)
                handler = living.getCapability(Capabilities.ItemHandler.ENTITY_AUTOMATION, null);
            if (handler == null)
                return;
        }
        else
        {
            return;
        }

        ItemHandlerWrapper wrapper = new ItemHandlerWrapper(handler);
        int limit = Math.min(capacity, Math.min(templates.size(), handler.getSlots()));
        for (int templateSlot = 0; templateSlot < limit; templateSlot++)
        {
            int targetSlot = isPlayer ? toPlayerInvSlot(templateSlot) : templateSlot;
            if (targetSlot < 0 || targetSlot >= handler.getSlots())
                continue;

            KeyAmount template = templates.get(templateSlot);
            ItemStack currentStack = handler.getStackInSlot(targetSlot);

            if (receiveMode == ReceiveMode.OPEN
                    && !currentStack.isEmpty()
                    && canRecycle(currentStack)
                    && !slotMatchesTemplate(currentStack, template, fuzzyMode))
            {
                KeyAmount recycled = ResourceTransfer.move(wrapper, targetSlot, storage, new ItemStackKey(currentStack), currentStack.getCount());
                if (!recycled.isEmpty())
                {
                    currentStack = handler.getStackInSlot(targetSlot);
                }
            }

            if (!(template.key() instanceof ItemStackKey targetKey) || template.isEmpty())
                continue;

            int targetCount = BDMath.clampLongToInt(targetKey.getVanillaMaxStackSize());
            if (targetCount <= 0)
                continue;

            int missing;
            if (currentStack.isEmpty())
            {
                missing = targetCount;
            }
            else if (ItemStack.isSameItemSameComponents(currentStack, targetKey.getReadOnlyStack()))
            {
                missing = targetCount - currentStack.getCount();
            }
            else
            {
                continue;
            }

            if (missing <= 0)
                continue;

            // 槽位已有物品时只补同一种，空槽才按模糊匹配挑变体
            ResourceTransfer.move(storage, wrapper, targetSlot, targetKey, missing,
                    currentStack.isEmpty() && fuzzyMode == FuzzyMode.ENABLE);
        }
    }

    /**
     * 将补货器模板槽位索引（0–26 主背包、27–35 快捷栏、36–39 头→脚、40 副手）
     * 映射到 NeoForge {@link PlayerInvWrapper} 的槽位索引（0–8 快捷栏、9–35 主背包、36–39 脚→头、40 副手）。
     */
    private static int toPlayerInvSlot(int templateSlot)
    {
        if (templateSlot < 27)
            return templateSlot + 9;
        if (templateSlot < 36)
            return templateSlot - 27;
        return switch (templateSlot)
        {
            case 36 -> 36 + EquipmentSlot.HEAD.getIndex();
            case 37 -> 36 + EquipmentSlot.CHEST.getIndex();
            case 38 -> 36 + EquipmentSlot.LEGS.getIndex();
            case 39 -> 36 + EquipmentSlot.FEET.getIndex();
            case 40 -> 40;
            default -> -1;
        };
    }

    private boolean slotMatchesTemplate(ItemStack stackInSlot, KeyAmount template, FuzzyMode fuzzyMode)
    {
        if (stackInSlot.isEmpty() || template.isEmpty() || !(template.key() instanceof ItemStackKey templateKey))
            return false;

        if (fuzzyMode == FuzzyMode.ENABLE)
            return templateKey.isSame(new ItemStackKey(stackInSlot));

        return ItemStack.isSameItemSameComponents(stackInSlot, templateKey.getReadOnlyStack());
    }

    private boolean canRecycle(ItemStack stack)
    {
        return !(stack.getItem() instanceof NetRestockerItem);
    }

    @Override
    public int getTicksPerWork(ItemStack stack, Level level, Entity holder, int slotId, boolean isSelected)
    {
        return 10;
    }
}
