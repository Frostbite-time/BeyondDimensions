package com.wintercogs.beyonddimensions.client.ui.component

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.client.ui.base.BdSlotAdapter
import com.wintercogs.beyonddimensions.common.menu.BDBaseMenu
import com.wintercogs.beyonddimensions.common.menu.widget.slot.AbstractStackTypedSlot
import dev.compixel.forge.item.ItemIcon
import dev.compixel.forge.item.MinecraftItemIcon
import dev.compixel.forge.slots.ComposeMenuSlots
import dev.compixel.forge.slots.MenuSlotState
import dev.compixel.ui.ore.inventory.OreSlot
import dev.compixel.ui.ore.inventory.OreSlotAmountSize
import dev.compixel.ui.ore.inventory.OreSlotGroup

const val SLOT_PITCH = 18

/** 空槽底纹换图时淡入淡出的时长，与原版锻造台相同 */
private const val UNDERLAY_FADE_MILLIS = 200

/**
 * 一个原生槽位：直接使用 Ore UI 原生 [OreSlot]（含扁平绘制、跨会话缓存数量文本、标记槽底色与悬停高亮）。
 * 虚拟资源槽默认使用 [OreSlotAmountSize.Compact] 显示紧凑大数值，普通背包/工作台槽使用 [OreSlotAmountSize.Normal]。
 * 槽位只在当前页（[LocalBdPageVisibility]）上响应点击，淡出期间保留最后画面但不注册命中区域。
 */
@Composable
fun BdSlot(
    slots: ComposeMenuSlots<*>,
    id: Int,
    modifier: Modifier = Modifier,
    underlay: ItemIcon? = null,
    amountSize: OreSlotAmountSize? = null,
) {
    val resolvedAmountSize =
        amountSize
            ?: if ((slots.adapter as? BdSlotAdapter<*>)?.isResource(id) == true) OreSlotAmountSize.Compact
            else OreSlotAmountSize.Normal
    val page = LocalBdPageVisibility.current
    val last = remember(id) { arrayOfNulls<MenuSlotState>(1) }
    if (!page.current) {
        Box(modifier.size(SLOT_PITCH.dp)) {
            if (page.visible) last[0]?.let { FrozenSlotLook(it.copy(hovered = false), underlay, resolvedAmountSize) }
        }
        return
    }
    if (underlay == null) {
        slots.Slot(
            slotId = id,
            modifier = modifier.size(SLOT_PITCH.dp),
            amountSize = resolvedAmountSize,
            overlay = { state -> last[0] = state },
        )
    } else {
        slots.Slot(id, modifier.size(SLOT_PITCH.dp)) { slot ->
            last[0] = slot
            FrozenSlotLook(slot, underlay, resolvedAmountSize)
        }
    }
}

@Composable
private fun FrozenSlotLook(
    slot: MenuSlotState,
    underlay: ItemIcon?,
    amountSize: OreSlotAmountSize,
) {
    OreSlot(
        modifier = Modifier.size(SLOT_PITCH.dp),
        marked = slot.marked,
        highlighted = slot.hovered,
        amount = slot.amount,
        amountSize = amountSize,
    ) {
        val icon = slot.icon
        if (icon != null) {
            MinecraftItemIcon(icon, Modifier.fillMaxSize())
        } else if (underlay != null) {
            Crossfade(
                underlay,
                animationSpec = tween(UNDERLAY_FADE_MILLIS),
                label = "slot underlay",
            ) {
                MinecraftItemIcon(it, Modifier.fillMaxSize())
            }
        }
    }
}

/** 按列排布的一组槽位；[grouped] 为 true 时包在 [OreSlotGroup] 内形成统一外亮边与 2dp 内网格线 */
@Composable
fun BdSlotGrid(
    slots: ComposeMenuSlots<*>,
    ids: List<Int>,
    columns: Int,
    modifier: Modifier = Modifier,
    grouped: Boolean = true,
) {
    val rows = remember(ids, columns) { ids.chunked(columns) }
    val grid: @Composable () -> Unit = {
        Column {
            for (row in rows) {
                Row {
                    for (id in row) BdSlot(slots, id)
                }
            }
        }
    }
    if (grouped) OreSlotGroup(modifier) { grid() } else Box(modifier) { grid() }
}

/** 玩家背包：三行主背包与一行快捷栏各自成组，中间间隔 3dp */
@Composable
fun BdPlayerInventory(slots: ComposeMenuSlots<*>, playerSlots: List<Int>, modifier: Modifier = Modifier) {
    val main = remember(playerSlots) { playerSlots.take(27) }
    val hotbar = remember(playerSlots) { playerSlots.drop(27) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        BdSlotGrid(slots, main, 9)
        BdSlotGrid(slots, hotbar, 9)
    }
}

/** 带小标题的一组槽位 */
@Composable
fun BdSlotSection(
    title: String,
    ids: List<Int>,
    slots: ComposeMenuSlots<*>,
    columns: Int = 9,
    hint: String? = null,
) {
    BdSectionLabel(title, hint = hint)
    Spacer(Modifier.height(3.dp))
    BdSlotGrid(slots, ids, columns)
}

/** 带小标题的玩家背包 */
@Composable
fun BdInventorySection(title: String, playerSlots: List<Int>, slots: ComposeMenuSlots<*>) {
    BdSectionLabel(title)
    Spacer(Modifier.height(3.dp))
    BdPlayerInventory(slots, playerSlots)
}

/** 玩家背包的槽位：前 27 个是主背包，后 9 个是快捷栏 */
fun BDBaseMenu.playerSlotIds(): List<Int> = (inventoryStartIndex until inventoryEndIndex).toList()

/** 标记槽：只表示资源种类的虚拟槽位 */
fun BDBaseMenu.flagSlotIds(): List<Int> = slots.filter { it is AbstractStackTypedSlot && it.isFake }.map { it.index }

/** 存放虚拟资源的槽位 */
fun BDBaseMenu.resourceSlotIds(): List<Int> =
    slots.filter { it is AbstractStackTypedSlot && !it.isFake }.map { it.index }
