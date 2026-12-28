package com.wintercogs.beyonddimensions.client.ui.base

import com.wintercogs.beyonddimensions.client.ui.theme.BdDesign
import com.wintercogs.beyonddimensions.common.menu.BDBaseMenu
import dev.compixel.forge.ComposeInventoryScreen
import dev.compixel.forge.ComposeMenuScreen
import dev.compixel.forge.item.NativeItemOptions
import dev.compixel.forge.slots.ComposeMenuSlots
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import net.minecraft.world.inventory.AbstractContainerMenu

/** 取出界面翻译文字 */
fun tr(key: String, vararg args: Any): String = Component.translatable(key, *args).string

// 一屏的图标一帧画完
private const val ICONS_PER_FRAME = 512

/** 窗口纵向空间不足时自动降档整数缩放，保持像素对齐并避免压扁底部物品栏 */
internal fun fitVerticalScale(framebufferHeight: Int, guiScale: Int, minFitHeightDp: Int): Float {
    val maxScale = guiScale.coerceAtLeast(1)
    val needed = minFitHeightDp + 6
    for (scale in maxScale downTo 1) {
        if (framebufferHeight / scale >= needed) {
            return if (scale == maxScale) 1f else scale.toFloat() / maxScale
        }
    }
    return 1f / maxScale
}

// 可打印按键的键码是它输出的字符；退格、回车等是控制字符，方向键、功能键等的键码大于所有字符
private val KeyEvent.isPrintable
    get() = keycode() in 0x20..Character.MAX_CODE_POINT && keycode() != 0x7F

/** 带原版槽位的 BD 菜单界面，用 [BdSlotAdapter] 显示虚拟资源。JEI 与 EMI 的联动按这个类识别 BD 界面 */
abstract class BdInventoryScreen<M : BDBaseMenu>(menu: M, title: Component) :
    ComposeInventoryScreen<M>(
        menu,
        title,
        ComposeMenuSlots(menu, BdSlotAdapter(menu)),
        NativeItemOptions(cacheCapacity = 512, preparationsPerFrame = ICONS_PER_FRAME),
        design = BdDesign,
    ) {
    /** 界面正常排版所需的最小高度（dp），高度不足时自动降档整数缩放 */
    protected open val minFitHeightDp: Int = 228

    @Suppress("UNCHECKED_CAST")
    protected val adapter = inventory.adapter as BdSlotAdapter<M>

    /** 附属模组注入这个界面的页 */
    protected val pages = BdPageHost(container, this, inventory, gameThread, ::requestClose)

    override fun guiUnitsPerDp(framebufferWidth: Int, framebufferHeight: Int, guiScale: Int): Float =
        fitVerticalScale(framebufferHeight, guiScale, minFitHeightDp)

    override fun inventoryTick() {
        adapter.tick()
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val editing = hasTextInputFocus
        val handled = super.keyPressed(event)
        // 编辑文字时占用可打印按键，避免配方查看器把 R、U 等当作快捷键
        return handled || (editing && event.isPrintable)
    }

    override fun menuClosed() {
        adapter.close()
    }
}

/** 没有槽位的 BD 菜单界面 */
abstract class BdMenuScreen<M : AbstractContainerMenu>(menu: M, title: Component) :
    ComposeMenuScreen<M>(
        menu,
        title,
        nativeItemOptions = NativeItemOptions(cacheCapacity = 256, preparationsPerFrame = ICONS_PER_FRAME),
        design = BdDesign,
    ) {
    /** 界面正常排版所需的最小高度（dp），高度不足时自动降档整数缩放 */
    protected open val minFitHeightDp: Int = 228

    /** 附属模组注入这个界面的页 */
    protected val pages = BdPageHost(container, this, null, gameThread, ::requestClose)

    override fun guiUnitsPerDp(framebufferWidth: Int, framebufferHeight: Int, guiScale: Int): Float =
        fitVerticalScale(framebufferHeight, guiScale, minFitHeightDp)
}
