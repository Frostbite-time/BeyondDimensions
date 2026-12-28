package com.wintercogs.beyonddimensions.integration.module.curios;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.SlotResult;

import java.util.List;
import java.util.function.Predicate;

/**
 * 读取玩家佩戴的饰品。调用前先用 ModPresence 确认 Curios 已安装，没有安装时不能加载这个类
 */
public final class CuriosAccess
{
    private CuriosAccess()
    {
    }

    public static @Nullable ItemStack findFirst(Player player, Predicate<ItemStack> filter)
    {
        return CuriosApi.getCuriosInventory(player)
                .flatMap(handler -> handler.findFirstCurio(filter))
                .map(SlotResult::stack)
                .orElse(null);
    }

    public static List<ItemStack> findAll(Player player, Predicate<ItemStack> filter)
    {
        return CuriosApi.getCuriosInventory(player)
                .map(handler -> handler.findCurios(filter).stream().map(SlotResult::stack).toList())
                .orElse(List.of());
    }
}
