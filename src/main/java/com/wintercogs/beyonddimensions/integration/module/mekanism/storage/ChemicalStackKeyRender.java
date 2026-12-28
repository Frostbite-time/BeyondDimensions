package com.wintercogs.beyonddimensions.integration.module.mekanism.storage;

import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.IStackRender;
import com.wintercogs.beyonddimensions.util.IngredientRenderer;
import com.wintercogs.beyonddimensions.util.StringFormat;
import mekanism.api.chemical.ChemicalStack;
import mekanism.client.render.MekanismRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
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

public class ChemicalStackKeyRender implements IStackRender
{
    public static final ChemicalStackKeyRender INSTANCE = new ChemicalStackKeyRender();

    @Override
    public void render(GuiGraphicsExtractor gui, IStackKey<?> key, int x, int y)
    {
        if (!(key instanceof ChemicalStackKey chemicalKey) || chemicalKey.isEmpty())
            return;
        ChemicalStack stack = chemicalKey.getRenderStack();
        TextureAtlasSprite sprite = MekanismRenderer.getChemicalTexture(stack);
        if (sprite.atlasLocation() != MissingTextureAtlasSprite.getLocation())
            IngredientRenderer.drawTiledSprite(gui, 16, 16, MekanismRenderer.color(stack), 16, sprite, x, y);
    }

    @Override
    public String getCountText(long count)
    {
        return count < 0 ? "" : StringFormat.formatBucket(count);
    }

    @Override
    public Component getDisplayName(IStackKey<?> key)
    {
        if (key instanceof ChemicalStackKey chemicalKey && !chemicalKey.isEmpty())
            return Component.translatable(chemicalKey.getRenderStack().getTranslationKey());
        return Component.empty();
    }

    @Override
    public List<Component> getTooltipLines(IStackKey<?> key, long amount, Item.TooltipContext tooltipContext,
                                           @Nullable net.minecraft.world.entity.player.Player player,
                                           TooltipFlag tooltipFlag)
    {
        List<Component> lines = new ArrayList<>();
        lines.add(getDisplayName(key));
        lines.add(Component.translatable("istack.beyonddimensions.storage_num.fluid", amount));
        return lines;
    }

    @Override
    public Optional<TooltipComponent> getTooltipImage(IStackKey<?> key)
    {
        return Optional.empty();
    }

    @Override
    public void renderTooltip(GuiGraphicsExtractor gui, Font font, IStackKey<?> key, long amount, int mouseX, int mouseY)
    {
        var mc = Minecraft.getInstance();
        var ctx = mc.level != null ? Item.TooltipContext.of(mc.level) : Item.TooltipContext.EMPTY;
        var tooltips = getTooltipLines(key, amount, ctx, mc.player, ClientTooltipFlag.of(mc.options.advancedItemTooltips
                ? TooltipFlag.Default.ADVANCED : TooltipFlag.Default.NORMAL));
        var visualTooltipComponent = getTooltipImage(key);

        List<ClientTooltipComponent> clientTooltips =
                ClientHooks.gatherTooltipComponents(
                        ItemStack.EMPTY, tooltips, visualTooltipComponent, mouseX, gui.guiWidth(), gui.guiHeight(), font);

        gui.tooltip(
                mc.font,
                clientTooltips,
                mouseX, mouseY,
                DefaultTooltipPositioner.INSTANCE,
                null,
                TOOLTIP_TITLE_LINES
        );
    }
}
