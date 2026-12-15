package com.wintercogs.beyonddimensions.client.ui.storage.section

import com.wintercogs.beyonddimensions.client.ui.storage.StorageAct
import com.wintercogs.beyonddimensions.client.ui.storage.StorageController
import com.wintercogs.beyonddimensions.client.ui.storage.StorageLayout
import com.wintercogs.beyonddimensions.client.ui.storage.StorageText
import com.wintercogs.beyonddimensions.client.ui.storage.extension.StorageWorkbenchHost
import com.wintercogs.beyonddimensions.client.ui.storage.extension.WorkbenchInfo

import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.client.ui.base.BdPopoverGuard
import com.wintercogs.beyonddimensions.client.ui.component.BdPlayerInventory
import com.wintercogs.beyonddimensions.client.ui.component.BdSectionLabel
import com.wintercogs.beyonddimensions.client.ui.component.SLOT_PITCH
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu
import dev.compixel.forge.slots.ComposeMenuSlots
import dev.compixel.host.gameState
import dev.compixel.ui.ore.button.OreButton
import dev.compixel.ui.ore.button.OreButtonStyle
import dev.compixel.ui.ore.button.OreIconButton
import dev.compixel.ui.ore.display.OreGlyph
import dev.compixel.ui.ore.display.OreIcon
import dev.compixel.ui.ore.display.OreText
import dev.compixel.ui.ore.layout.OreVerticalDivider
import dev.compixel.ui.ore.overlay.OreMenu
import dev.compixel.ui.ore.overlay.OreMenuItem
import dev.compixel.ui.ore.overlay.OreTooltip
import dev.compixel.ui.ore.overlay.OreTooltipMode
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreTheme

/** 工作区下拉框一行与背包标题的高度（与 14dp 行内幽灵按钮对齐） */
internal const val LABEL_HEIGHT = 14
internal const val WORKBENCH_CONTENT_TOP = LABEL_HEIGHT + 3

/** 背包区：9 列×3 行 + 3dp 间隔 + 9 列×1 行 */
internal const val INVENTORY_WIDTH = 9 * SLOT_PITCH
internal const val INVENTORY_HEIGHT = 3 * SLOT_PITCH + 3 + SLOT_PITCH

internal const val GAP = 6
internal const val SECTION_GAP = 4
internal const val SPLIT_WIDTH = GAP + 1 + GAP
internal const val WORKBENCH_MILLIS = 170

internal fun workbenchAreaHeight(workbenches: StorageWorkbenchHost) = WORKBENCH_CONTENT_TOP + workbenches.contentHeight

internal fun workbenchBeside(width: Int, workbenches: StorageWorkbenchHost) =
    !workbenches.isEmpty && width >= workbenches.contentWidth + SPLIT_WIDTH + INVENTORY_WIDTH

internal fun bottomHeight(width: Int, workbenches: StorageWorkbenchHost, shown: Boolean): Int {
    val areas =
        when {
            workbenchBeside(width, workbenches) ->
                maxOf(workbenchAreaHeight(workbenches), WORKBENCH_CONTENT_TOP + INVENTORY_HEIGHT)
            !shown -> WORKBENCH_CONTENT_TOP + INVENTORY_HEIGHT
            else -> workbenchAreaHeight(workbenches) + SECTION_GAP + INVENTORY_HEIGHT
        }
    return SECTION_GAP + areas
}

/**
 * 存储格下方：背包区，展开时还有工作区。内容区够宽时工作区并排在背包区左侧，否则在背包区上方。
 */
@Composable
internal fun WorkbenchAndInventory(
    controller: StorageController,
    workbenchShown: Boolean,
    act: StorageAct,
    slots: ComposeMenuSlots<DimensionsNetMenu>,
    layout: StorageLayout,
    workbenches: StorageWorkbenchHost,
    width: Int,
) {
    val resize = tween<IntSize>(WORKBENCH_MILLIS, easing = FastOutSlowInEasing)
    val fade = tween<Float>(WORKBENCH_MILLIS, easing = FastOutSlowInEasing)
    Spacer(Modifier.height(SECTION_GAP.dp))
    if (workbenchBeside(width, workbenches)) {
        val height = maxOf(workbenchAreaHeight(workbenches), WORKBENCH_CONTENT_TOP + INVENTORY_HEIGHT)
        Row(Modifier.width(width.dp).height(height.dp), horizontalArrangement = Arrangement.Center) {
            AnimatedVisibility(
                workbenchShown,
                enter = expandHorizontally(resize, Alignment.End) + fadeIn(fade),
                exit = shrinkHorizontally(resize, Alignment.End) + fadeOut(fade),
            ) {
                Row(Modifier.fillMaxHeight()) {
                    WorkbenchArea(controller, act, layout, workbenches)
                    Spacer(Modifier.width(GAP.dp))
                    OreVerticalDivider()
                    Spacer(Modifier.width(GAP.dp))
                }
            }
            InventoryArea(slots, layout, titled = true)
        }
    } else {
        val columnWidth = maxOf(workbenches.contentWidth, INVENTORY_WIDTH)
        Box(Modifier.width(width.dp), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.width(columnWidth.dp)) {
                AnimatedVisibility(
                    workbenchShown,
                    enter = expandVertically(resize, Alignment.Top) + fadeIn(fade),
                    exit = shrinkVertically(resize, Alignment.Top) + fadeOut(fade),
                ) {
                    Column {
                        WorkbenchArea(controller, act, layout, workbenches)
                        Spacer(Modifier.height(SECTION_GAP.dp))
                    }
                }
                InventoryArea(slots, layout, titled = !workbenchShown, width = columnWidth)
            }
        }
    }
}

@Composable
private fun InventoryArea(
    slots: ComposeMenuSlots<DimensionsNetMenu>,
    layout: StorageLayout,
    titled: Boolean,
    width: Int = INVENTORY_WIDTH,
) {
    val resize = tween<IntSize>(WORKBENCH_MILLIS, easing = FastOutSlowInEasing)
    val fade = tween<Float>(WORKBENCH_MILLIS, easing = FastOutSlowInEasing)
    Column(Modifier.width(width.dp)) {
        AnimatedVisibility(
            titled,
            enter = expandVertically(resize, Alignment.Top) + fadeIn(fade),
            exit = shrinkVertically(resize, Alignment.Top) + fadeOut(fade),
        ) {
            Column {
                BdSectionLabel(layout.text.inventory, Modifier.height(LABEL_HEIGHT.dp))
                Spacer(Modifier.height((WORKBENCH_CONTENT_TOP - LABEL_HEIGHT).dp))
            }
        }
        Box(Modifier.align(Alignment.CenterHorizontally)) {
            BdPlayerInventory(slots, layout.playerSlots)
        }
    }
}

@Composable
private fun WorkbenchArea(
    controller: StorageController,
    act: StorageAct,
    layout: StorageLayout,
    workbenches: StorageWorkbenchHost,
) {
    val id by gameState { controller.workbench }
    val returnToStorage by gameState { controller.returnToStorage }
    Column(Modifier.width(workbenches.contentWidth.dp)) {
        Row(
            Modifier.fillMaxWidth().height(LABEL_HEIGHT.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                WorkbenchChooser(layout.workbenches, id, layout.text) { chosen -> act { selectWorkbench(chosen) } }
            }
            workbenches.Actions(id)
            if (layout.workbenches.firstOrNull { it.id == id }?.holdsItems == true) {
                Spacer(Modifier.width(2.dp))
                ReturnToggle(returnToStorage, layout.text) { enabled -> act { setReturnToStorage(enabled) } }
            }
        }
        Spacer(Modifier.height(3.dp))
        Layout(
            { Box { workbenches.Content(id) } },
            Modifier.size(workbenches.contentWidth.dp, workbenches.contentHeight.dp).clipToBounds(),
        ) { measurables, constraints ->
            val workbench = measurables.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
            val pixel = 1.dp.roundToPx().coerceAtLeast(1)
            layout(constraints.maxWidth, constraints.maxHeight) {
                workbench.place(
                    (constraints.maxWidth - workbench.width) / 2 / pixel * pixel,
                    (constraints.maxHeight - workbench.height) / 2 / pixel * pixel,
                )
            }
        }
    }
}

@Composable
private fun ReturnToggle(toStorage: Boolean, text: StorageText, onChange: (Boolean) -> Unit) {
    val colors = OreTheme.colors
    OreTooltip(
        tooltip = {
            OreText(
                if (toStorage) text.returnStorage else text.returnInventory,
                style = OreTheme.typography.caption,
                color = colors[OreColors.text],
            )
            OreText(text.returnSwitch, style = OreTheme.typography.caption, color = colors[OreColors.mutedText])
        },
        mode = OreTooltipMode.Immediate,
    ) {
        OreIconButton(
            contentDescription = "",
            onClick = { onChange(!toStorage) },
            modifier = Modifier.size(LABEL_HEIGHT.dp),
            style = OreButtonStyle.Ghost,
        ) {
            OreIcon(if (toStorage) OreGlyph.ArrowUp else OreGlyph.ArrowDown, Modifier.size(8.dp))
        }
    }
}

@Composable
private fun WorkbenchChooser(
    workbenches: List<WorkbenchInfo>,
    selected: String,
    text: StorageText,
    onSelect: (String) -> Unit,
) {
    val colors = OreTheme.colors
    val current = workbenches.firstOrNull { it.id == selected } ?: return
    val enabled = workbenches.size > 1
    var open by remember { mutableStateOf(false) }

    BdPopoverGuard(open)

    if (!enabled) {
        OreText(
            current.title,
            style = OreTheme.typography.label,
            color = colors[OreColors.mutedText],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        return
    }

    Box {
        OreTooltip(text.chooseWorkbench, enabled = !open, mode = OreTooltipMode.Immediate) {
            OreButton(
                onClick = { open = !open },
                modifier = Modifier.height(LABEL_HEIGHT.dp),
                style = OreButtonStyle.Ghost,
                selected = open,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
            ) {
                OreText(
                    current.title,
                    style = OreTheme.typography.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                OreIcon(if (open) OreGlyph.ChevronUp else OreGlyph.ChevronDown, Modifier.size(8.dp))
            }
        }
        OreMenu(
            expanded = open,
            onDismissRequest = { open = false },
            items =
                workbenches.map { wb ->
                    OreMenuItem(
                        id = wb.id,
                        label = wb.title,
                        checked = wb.id == selected,
                    ) {
                        onSelect(wb.id)
                    }
                },
        )
    }
}
