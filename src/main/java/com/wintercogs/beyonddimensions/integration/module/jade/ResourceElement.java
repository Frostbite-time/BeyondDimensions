package com.wintercogs.beyonddimensions.integration.module.jade;

import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.joml.Matrix3x2fStack;
import snownee.jade.api.ui.Element;
import snownee.jade.api.ui.IDisplayHelper;

/**
 * Jade 提示里的一种资源：图标与数量都由资源自己的渲染器画出，与存储界面的格子一致
 */
final class ResourceElement extends Element
{
    private static final int SIZE = 18;
    private static final int SMALL_WIDTH = 10;
    private static final int SMALL_HEIGHT = 9;

    private final KeyAmount stack;
    private final boolean small;

    private ResourceElement(KeyAmount stack, boolean small)
    {
        this.stack = stack;
        this.small = small;
        this.width = small ? SMALL_WIDTH : SIZE;
        this.height = small ? SMALL_HEIGHT : SIZE;
    }

    static Element of(KeyAmount stack)
    {
        return new ResourceElement(stack, false);
    }

    /**
     * 与名称同行的小图标，不带数量
     */
    static Element small(KeyAmount stack)
    {
        return new ResourceElement(stack, true).narration("");
    }

    static String amountText(KeyAmount stack)
    {
        return stack.key().getRender().getCountText(stack.amount());
    }

    /**
     * 资源名称；物品的显示名带方括号，这里用不带括号的名称
     */
    static Component name(IStackKey<?> key)
    {
        if (key instanceof ItemStackKey itemKey)
            return itemKey.getReadOnlyStack().getHoverName();
        return key.getRender().getDisplayName(key);
    }

    @Override
    public void extractRenderState(@NotNull GuiGraphicsExtractor gui, int mouseX, int mouseY, float partialTick)
    {
        // 与 Jade 的物品一样，提示框淡出到一半以下时不画
        if (IDisplayHelper.get().opacity() < 0.5F)
            return;
        IStackKey<?> key = stack.key();
        Matrix3x2fStack pose = gui.pose();
        pose.pushMatrix();
        // 小图标上移一像素，与名称对齐
        pose.translate(getX() + 1, small ? getY() : getY() + 1);
        if (small)
            pose.scale(0.5F);
        key.getRender().render(gui, key, 0, 0);
        if (!small && stack.amount() != 1)
            key.getRender().renderAmount(gui, stack.amount(), 0, 0);
        pose.popMatrix();
    }

    @Override
    public @NotNull Component getNarration()
    {
        return Component.literal(stack.amount() + " ").append(name(stack.key()));
    }
}
