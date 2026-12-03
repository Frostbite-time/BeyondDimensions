package com.wintercogs.beyonddimensions.common.item;

import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.machine.MachineType;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.common.init.BDDataComponents;
import com.wintercogs.beyonddimensions.common.init.BDMachineSettings;
import com.wintercogs.beyonddimensions.common.init.BDMachineTypes;
import com.wintercogs.beyonddimensions.common.machine.setting.FeederMode;
import com.wintercogs.beyonddimensions.common.machine.setting.FilterMode;
import com.wintercogs.beyonddimensions.common.menu.NetFeederMenu;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodConstants;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.EventHooks;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

public class NetFeederItem extends BaseMachineItem
{
    public static final int capacity = 36;

    public NetFeederItem(Properties properties)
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
            player.openMenu(new SimpleMenuProvider((containerId, inv, ServerPlayer) ->
                            new NetFeederMenu(containerId, inv, itemstack),
                            Component.translatable("menu.title.beyonddimensions.feeder_menu")),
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
        return BDMachineTypes.NET_FEEDER.get();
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

        if (holder instanceof Player player) // 只喂食玩家（实际上是其他实体没有FoodData 2333）
        {
            FeederMode feederMode = settings(stack).get(BDMachineSettings.FEEDING.get());
            List<KeyAmount> filterSlots = stack.getOrDefault(BDDataComponents.ISTACK_SLOTS, new ArrayList<>());

            FoodData playerFoodState = player.getFoodData();

            // feederModeMatch会进行一次饥饿值判定，决定要不要实际执行
            if (feederModeMatch(playerFoodState, feederMode))
            {
                UnifiedStorage storage = NetedItem.getNet(stack).getUnifiedStorage();

                // 按过滤槽的顺序找第一种合适的食物
                ItemStackKey foodKey = null;
                search:
                for (KeyAmount filter : filterSlots)
                {
                    // 只查与过滤项同种的变体，由存储的模糊匹配索引给出
                    for (KeyAmount storedStack : storage.getFuzzyMatches(filter.key()))
                    {
                        if (storedStack.key() instanceof ItemStackKey itemStackKey
                                && suits(itemStackKey, player, playerFoodState, feederMode))
                        {
                            foodKey = itemStackKey;
                            break search;
                        }
                    }
                }

                if (foodKey != null)
                {
                    ItemStack foodStack = foodKey.copyStackWithCount(1);
                    Item foodItem = foodStack.getItem();
                    ItemStackKey targetFood = foodKey;
                    // 从网络取到了才吃
                    if (!Tx.commit(tx -> storage.extract(targetFood, 1, false, tx)).isEmpty())
                    {
                        ItemStack remaining = EventHooks.onItemUseFinish(player, foodStack.copy(), 0, foodItem.finishUsingItem(foodStack, level, player));
                        if (!remaining.isEmpty())
                        {
                            // 剩余堆叠插送回去
                            int count = remaining.getCount();
                            long inserted = Tx.runLong(false, tx -> storage.insert(new ItemStackKey(remaining), count, tx));
                            long leftover = count - inserted;
                            if (leftover > 0L) //防止某些带NBT物品改变NBT导致存储的种类不够用
                            {
                                player.drop(remaining.copyWithCount((int) leftover), false);
                            }
                        }
                    }
                }

            }
        }

    }

    private boolean feederModeMatch(FoodData playerFoodState, FeederMode feederMode)
    {
        return switch (feederMode)
        {
            case HUNGER_TO_EAT -> playerFoodState.getFoodLevel() <= 2;
            case NORMAL -> playerFoodState.getFoodLevel() <= 10;
            case SATURATION_KEEP -> playerFoodState.getSaturationLevel() <= 0;
            case CRAZY, NO_WASTE -> playerFoodState.getFoodLevel() < FoodConstants.MAX_FOOD;
        };
    }

    // 保持饱和要有饱和度，其他模式要能恢复饱食度；不浪费时恢复的量还要能全部吃下
    private static boolean suits(ItemStackKey key, Player player, FoodData playerFoodState, FeederMode feederMode)
    {
        FoodProperties food = key.getReadOnlyStack().getFoodProperties(player);
        if (food == null)
            return false;
        return switch (feederMode)
        {
            case SATURATION_KEEP -> food.saturation() > 0;
            case NO_WASTE ->
                    food.nutrition() > 0 && playerFoodState.getFoodLevel() + food.nutrition() <= FoodConstants.MAX_FOOD;
            default -> food.nutrition() > 0;
        };
    }

    private boolean matchesFilter(List<KeyAmount> filterSlots, IStackKey<?> otherStack)
    {
        switch (FilterMode.WHITE) //喂食器始终白名单
        {

            case BLACK ->
            {
                for (KeyAmount stack : filterSlots)
                {
                    if (stack.key().isSame(otherStack))
                        return false;
                }
                return true;
            }
            case WHITE ->
            {
                for (KeyAmount stack : filterSlots)
                {
                    if (stack.key().isSame(otherStack))
                        return true;
                }
                return false;
            }
            case IGNORE ->
            {
                return true;
            }

        }
        return false;
    }

    @Override
    public int getTicksPerWork()
    {
        return 10;
    }
}
