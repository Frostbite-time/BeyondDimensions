package com.wintercogs.beyonddimensions.client.ui.storage.extension

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import com.mojang.logging.LogUtils
import com.wintercogs.beyonddimensions.api.menu.widget.ClearableWidget
import com.wintercogs.beyonddimensions.api.ui.storage.StorageWorkbench
import com.wintercogs.beyonddimensions.api.ui.storage.StorageWorkbenchContext
import com.wintercogs.beyonddimensions.api.ui.storage.StorageWorkbenchScope
import com.wintercogs.beyonddimensions.api.ui.storage.StorageWorkbenches
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu
import dev.compixel.forge.slots.ComposeMenuSlots
import dev.compixel.host.GameThread
import net.minecraft.client.gui.screens.Screen

/** 下拉框里的一个工作台，打开界面时取一次；[holdsItems] 时它的菜单部件放着玩家的物品，显示退回方向按钮 */
@Immutable
data class WorkbenchInfo(val id: String, val title: String, val holdsItems: Boolean)

/**
 * 一个存储界面上可用的工作台，按注册顺序：服务端打开菜单时判断出哪些可用，界面只挂上它们。
 * 工作台直接共享存储界面的 `gameState` 与 [gameThread]，用 [Actions] 与 [Content] 画出其中一个
 */
class StorageWorkbenchHost(
    menu: DimensionsNetMenu,
    screen: Screen,
    private val slots: ComposeMenuSlots<*>,
    private val gameThread: GameThread,
    private val requestClose: () -> Unit,
) {
    private val mounted = LinkedHashMap<String, Mounted>()

    private val scope = object : StorageWorkbenchScope {
        override val slots
            get() = this@StorageWorkbenchHost.slots

        override val gameThread
            get() = this@StorageWorkbenchHost.gameThread

        override fun requestClose() = this@StorageWorkbenchHost.requestClose()
    }

    /** 这个界面上有的工作台，按下拉框的顺序 */
    val info: List<WorkbenchInfo>

    /** 工作台内容的宽高：所有工作台里最宽与最高的，切换工作台时工作区大小不变 */
    val contentWidth: Int
    val contentHeight: Int

    init {
        val described = ArrayList<WorkbenchInfo>()
        var width = 0
        var height = 0
        for (workbenchId in menu.workbenches()) {
            val workbench = StorageWorkbenches.get(workbenchId)
            if (workbench == null) {
                logger.warn("Storage workbench {} has no UI registered on the client; it is left out", workbenchId)
                continue
            }
            // 每个工作台一份上下文，各自 remember 的值互不相干
            val context = StorageWorkbenchContext(workbenchId, menu, screen, requestClose)
            val id = workbenchId.toString()
            val size = workbench.size(context)
            if (size.width > StorageWorkbenches.MAX_WIDTH || size.height > StorageWorkbenches.MAX_HEIGHT)
                logger.warn(
                    "Storage workbench {} is {}x{}, larger than {}x{}; it is clipped", id, size.width, size.height,
                    StorageWorkbenches.MAX_WIDTH, StorageWorkbenches.MAX_HEIGHT,
                )
            width = maxOf(width, size.width.coerceAtMost(StorageWorkbenches.MAX_WIDTH))
            height = maxOf(height, size.height.coerceAtMost(StorageWorkbenches.MAX_HEIGHT))
            mounted[id] = Mounted(workbench, context)
            described += WorkbenchInfo(
                id,
                workbench.title(context).string,
                menu.workbenchWidget(workbenchId) is ClearableWidget,
            )
        }
        info = described
        contentWidth = width
        contentHeight = height
    }

    val isEmpty
        get() = mounted.isEmpty()

    /** 要显示的工作台：玩家选的那个；它不在这个界面上时用第一个 */
    fun resolve(id: String): String = if (id in mounted) id else mounted.keys.firstOrNull().orEmpty()

    /** 工作台 [id] 放在下拉框一行右端的按钮 */
    @Composable
    fun Actions(id: String) {
        key(id) { mounted[id]?.let { it.workbench.Actions(it.context, scope) } }
    }

    /** 工作台 [id] 的内容 */
    @Composable
    fun Content(id: String) {
        key(id) { mounted[id]?.let { it.workbench.Content(it.context, scope) } }
    }

    private class Mounted(val workbench: StorageWorkbench, val context: StorageWorkbenchContext)

    private companion object {
        val logger = LogUtils.getLogger()
    }
}
