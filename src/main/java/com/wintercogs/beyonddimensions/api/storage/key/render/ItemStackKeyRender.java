package com.wintercogs.beyonddimensions.api.storage.key.render;

import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.IStackRender;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.ClientTooltipFlag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class ItemStackKeyRender implements IStackRender
{
    public static final ItemStackKeyRender INSTANCE = new ItemStackKeyRender();

    @Override
    public void render(GuiGraphicsExtractor gui, IStackKey<?> key, int x, int y)
    {
        if (key instanceof ItemStackKey itemKey)
        {
            ItemStack renderStack = itemKey.getRenderStack();
            gui.fakeItem(renderStack, x, y);
            gui.itemDecorations(Minecraft.getInstance().font, renderStack, x, y, "");
        }
    }

    @Override
    public Component getDisplayName(IStackKey<?> key)
    {
        if (key instanceof ItemStackKey itemKey)
        {
            ItemStack renderStack = itemKey.getRenderStack();
            return renderStack.getDisplayName();
        }
        return Component.empty();
    }

    @Override
    public List<Component> getTooltipLines(IStackKey<?> key, long amount, Item.TooltipContext tooltipContext, @Nullable Player player, TooltipFlag tooltipFlag)
    {
        if (key instanceof ItemStackKey itemKey)
        {
            ItemStack renderStack = itemKey.getRenderStack();
            List<Component> tooltips = renderStack.getTooltipLines(tooltipContext, player, tooltipFlag);
            tooltips.add(Component.translatable("istack.beyonddimensions.storage_num.item", amount));
            return tooltips;
        }
        return new ArrayList<>();
    }

    @Override
    public Optional<TooltipComponent> getTooltipImage(IStackKey<?> key)
    {
        if (key instanceof ItemStackKey itemKey)
        {
            ItemStack renderStack = itemKey.getRenderStack();
            return renderStack.getTooltipImage();
        }
        return Optional.empty();
    }

    @Override
    public void renderTooltip(GuiGraphicsExtractor gui, Font font, IStackKey<?> key, long amount, int mouseX, int mouseY)
    {
        var mc = Minecraft.getInstance();
        var ctx = mc.level != null ? Item.TooltipContext.of(mc.level) : Item.TooltipContext.EMPTY;
        ItemStack renderStack = key instanceof ItemStackKey itemKey ? itemKey.getRenderStack() : ItemStack.EMPTY;
        var tooltips = getTooltipLines(key, amount, ctx, mc.player, ClientTooltipFlag.of(mc.options.advancedItemTooltips
                ? TooltipFlag.Default.ADVANCED : TooltipFlag.Default.NORMAL));
        var visualTooltipComponent = getTooltipImage(key);

        List<ClientTooltipComponent> clientTooltips =
                ClientHooks.gatherTooltipComponents(
                        renderStack, tooltips, visualTooltipComponent, mouseX, gui.guiWidth(), gui.guiHeight(), mc.font);

        gui.tooltip(
                mc.font,
                clientTooltips,
                mouseX, mouseY,
                DefaultTooltipPositioner.INSTANCE,
                null,
                TOOLTIP_TITLE_LINES,
                renderStack
        );
    }
}
