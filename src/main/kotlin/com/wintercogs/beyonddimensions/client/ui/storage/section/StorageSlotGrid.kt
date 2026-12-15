@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.wintercogs.beyonddimensions.client.ui.storage.section

import com.wintercogs.beyonddimensions.client.ui.storage.SlotMenu
import com.wintercogs.beyonddimensions.client.ui.storage.StorageAct
import com.wintercogs.beyonddimensions.client.ui.storage.StorageController
import com.wintercogs.beyonddimensions.client.ui.storage.StorageText

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.wintercogs.beyonddimensions.client.ui.base.BdPopoverGuard
import com.wintercogs.beyonddimensions.client.ui.component.BdScrollColumn
import com.wintercogs.beyonddimensions.client.ui.component.BdSlot
import com.wintercogs.beyonddimensions.client.ui.component.LocalBdPageVisibility
import com.wintercogs.beyonddimensions.client.ui.component.SLOT_PITCH
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu
import dev.compixel.forge.slots.ComposeMenuSlots
import dev.compixel.host.gameState
import dev.compixel.ui.ore.button.OreButton
import dev.compixel.ui.ore.button.OreButtonStyle
import dev.compixel.ui.ore.display.OreText
import dev.compixel.ui.ore.input.OreIntField
import dev.compixel.ui.ore.inventory.OreSlotAmountSize
import dev.compixel.ui.ore.inventory.OreSlotGroup
import dev.compixel.ui.ore.layout.OreDivider
import dev.compixel.ui.ore.navigation.OreListItem
import dev.compixel.ui.ore.overlay.OrePopover
import dev.compixel.ui.ore.scroll.OreScrollTrack
import dev.compixel.ui.ore.scroll.OreScrollbarStyle
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreTheme

private const val MENU_CATEGORY_ROWS = 8

/**
 * 存储槽位区与滚动条：将 `firstRow`、`totalRows`、`slotMenu` 的 `gameState` 读取收敛在本组件叶节点，
 * 避免滚轮翻页或资源数量变化触发整个存储界面重组。
 */
@Composable
internal fun StorageSlotBay(
    controller: StorageController,
    slots: ComposeMenuSlots<DimensionsNetMenu>,
    storageStart: Int,
    gridColumns: Int,
    gridRows: Int,
    act: StorageAct,
    text: StorageText,
) {
    val firstRowState = gameState { controller.firstRow }
    val slotMenu by gameState { controller.slotMenuState() }

    BdPopoverGuard(slotMenu != null)

    val gridHeight by
        animateIntAsState(
            gridRows * SLOT_PITCH,
            tween(WORKBENCH_MILLIS, easing = FastOutSlowInEasing),
            label = "storage rows",
        )
    var pressAt by remember { mutableStateOf(IntOffset.Zero) }

    val gridActive = LocalBdPageVisibility.current.current
    Row(
        Modifier.height(gridHeight.dp)
            .onPointerEvent(PointerEventType.Scroll) { event ->
                if (!gridActive || event.changes.any { it.isConsumed }) return@onPointerEvent
                val delta = event.changes.firstOrNull()?.scrollDelta ?: Offset.Zero
                if (delta == Offset.Zero) return@onPointerEvent
                if (delta.y != 0f) act { scrollBy(if (delta.y > 0) 1 else -1) }
                // 到边界或只有一页也由网格接管，避免滚轮搬运模组收到未消费的 Post。
                event.changes.forEach { it.consume() }
            },
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier.width((gridColumns * SLOT_PITCH).dp)
                .fillMaxHeight()
                .clipToBounds()
                .onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) {
                    pressAt = it.changes.first().position.round()
                }
        ) {
            OreSlotGroup {
                StorageSlotGrid(slots, storageStart, gridColumns, gridRows) { firstRowState.value }
            }
            slotMenu?.let { menu ->
                key(menu.serial) {
                    SlotMenuPopup(menu, pressAt, gridColumns, gridRows, act, text)
                }
            }
        }
        Spacer(Modifier.width(3.dp))
        StorageScrollTrack(controller, firstRowState, gridRows, act)
    }
}

@Composable
private fun StorageScrollTrack(
    controller: StorageController,
    firstRowState: State<Int>,
    gridRows: Int,
    act: StorageAct,
) {
    val totalRows by gameState { controller.totalRows }
    val maxFirst = (totalRows - gridRows).coerceAtLeast(0)
    val visibleFraction = if (totalRows > 0) (gridRows.toFloat() / totalRows).coerceIn(0f, 1f) else 1f
    OreScrollTrack(
        position = firstRowState.value,
        maximum = maxFirst,
        visibleFraction = visibleFraction,
        onPositionChange = { row -> act { scrollTo(row) } },
        modifier = Modifier.fillMaxHeight(),
        style = OreScrollbarStyle.Minimal,
    )
}

/**
 * 存储格子：通过 lambda [firstRow] 延迟到布局摆放阶段读取行偏移，滚轮翻页或总行数变化时零重组、零槽位重建。
 */
@Composable
private fun StorageSlotGrid(
    slots: ComposeMenuSlots<*>,
    storageStart: Int,
    columns: Int,
    rows: Int,
    firstRow: () -> Int,
) {
    val count = columns * rows
    Layout({
        for (index in 0 until count) {
            BdSlot(slots, storageStart + index, amountSize = OreSlotAmountSize.Compact)
        }
    }) { measurables, _ ->
        val pitch = SLOT_PITCH.dp.roundToPx()
        val placeables = measurables.map { it.measure(Constraints.fixed(pitch, pitch)) }
        layout(columns * pitch, rows * pitch) {
            val currentFirstRow = firstRow()
            placeables.forEachIndexed { index, placeable ->
                val row = DimensionsNetMenu.displayRow(index / columns, currentFirstRow, rows)
                placeable.place((index % columns) * pitch, row * pitch)
            }
        }
    }
}

/** 锚定在点击槽位的存储格右键气泡浮层：取出一个、取出指定数量，以及加入分类 */
@Composable
private fun SlotMenuPopup(
    menu: SlotMenu,
    point: IntOffset,
    gridColumns: Int,
    gridRows: Int,
    act: StorageAct,
    text: StorageText,
) {
    val colors = OreTheme.colors
    var amount by remember { mutableIntStateOf((menu.takeable + 1) / 2) }
    val dismiss = { act { closeSlotMenu() } }
    val pitchPx = with(LocalDensity.current) { SLOT_PITCH.dp.roundToPx() }.coerceAtLeast(1)
    val col = (point.x / pitchPx).coerceIn(0, (gridColumns - 1).coerceAtLeast(0))
    val row = (point.y / pitchPx).coerceIn(0, (gridRows - 1).coerceAtLeast(0))
    val slotOrigin = IntOffset(col * pitchPx, row * pitchPx)

    Box(Modifier.offset { slotOrigin }.size(SLOT_PITCH.dp)) {
        OrePopover(
            expanded = true,
            onDismissRequest = dismiss,
            modifier = Modifier.widthIn(min = 112.dp),
            caret = true,
            maxWidth = 176.dp,
            maxHeight = 220.dp,
            contentPadding = PaddingValues(horizontal = 5.dp, vertical = 4.dp),
        ) {
            Column(
                Modifier.width(IntrinsicSize.Max),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                OreText(
                    menu.name,
                    Modifier.padding(horizontal = 3.dp, vertical = 1.dp),
                    style = OreTheme.typography.caption,
                    color = colors[OreColors.mutedText],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (menu.takeable > 0) {
                    OreListItem(
                        headline = text.takeOne,
                        onClick = { act { takeFromMenu(1) } },
                        modifier = Modifier.fillMaxWidth().height(16.dp),
                    )
                    if (menu.takeable > 1) {
                        TakeAmountRow(amount, { amount = it }, menu.takeable, text) {
                            act { takeFromMenu(amount) }
                        }
                    }
                }
                if (menu.categories.isNotEmpty()) {
                    if (menu.takeable > 0) OreDivider()
                    OreText(
                        text.addTo,
                        Modifier.padding(horizontal = 3.dp, vertical = 1.dp),
                        style = OreTheme.typography.caption,
                        color = colors[OreColors.mutedText],
                        maxLines = 1,
                    )
                    BdScrollColumn(Modifier.heightIn(max = (16 * MENU_CATEGORY_ROWS).dp)) {
                        for ((index, name) in menu.categories.withIndex()) {
                            OreListItem(
                                headline = name,
                                onClick = { act { addToCategory(index) } },
                                modifier = Modifier.fillMaxWidth().height(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TakeAmountRow(
    amount: Int,
    onAmountChange: (Int) -> Unit,
    max: Int,
    text: StorageText,
    onTake: () -> Unit,
) {
    val focus = LocalFocusManager.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        OreIntField(
            value = amount,
            onValueChange = onAmountChange,
            modifier = Modifier.width(64.dp),
            range = 1..max,
        )
        OreButton(
            text = if (text.takeUnit.isNotEmpty()) "${text.take}${text.takeUnit}" else text.take,
            onClick = {
                focus.clearFocus()
                onTake()
            },
            style = OreButtonStyle.InlinePrimary,
        )
    }
}
