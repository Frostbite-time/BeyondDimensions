package com.wintercogs.beyonddimensions.util;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * 打开菜单并附带发给客户端的数据。打开数据由 {@link MenuProvider} 自己写入，这里在原来的提供者外包一层
 */
public final class MenuOpener
{
    private MenuOpener()
    {
    }

    /**
     * 打开方块的菜单，附带方块位置
     */
    public static void open(Player player, @Nullable MenuProvider provider, BlockPos pos)
    {
        open(player, provider, buf -> buf.writeBlockPos(pos));
    }

    public static void open(Player player, @Nullable MenuProvider provider, Consumer<RegistryFriendlyByteBuf> data)
    {
        open(player, provider, (menu, buf) -> data.accept(buf));
    }

    /**
     * 打开数据取决于服务端刚构造出来的菜单时使用
     */
    public static void open(Player player, @Nullable MenuProvider provider, BiConsumer<AbstractContainerMenu, RegistryFriendlyByteBuf> data)
    {
        if (provider != null)
            player.openMenu(new WithData(provider, data));
    }

    private record WithData(MenuProvider provider, BiConsumer<AbstractContainerMenu, RegistryFriendlyByteBuf> data) implements MenuProvider
    {
        @Override
        public @Nullable AbstractContainerMenu createMenu(int containerId, @NotNull Inventory inventory, @NotNull Player player)
        {
            return provider.createMenu(containerId, inventory, player);
        }

        @Override
        public @NotNull Component getDisplayName()
        {
            return provider.getDisplayName();
        }

        @Override
        public boolean shouldTriggerClientSideContainerClosingOnOpen()
        {
            return provider.shouldTriggerClientSideContainerClosingOnOpen();
        }

        @Override
        public void writeClientSideData(@NotNull ServerPlayer player, @NotNull AbstractContainerMenu menu, @NotNull RegistryFriendlyByteBuf buffer)
        {
            data.accept(menu, buffer);
        }
    }
}
