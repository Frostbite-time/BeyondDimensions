@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.wintercogs.beyonddimensions.client.ui.storage.section

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.client.ui.component.BdIcons
import com.wintercogs.beyonddimensions.client.ui.component.BdSettingRow
import com.wintercogs.beyonddimensions.client.ui.storage.StorageAct
import com.wintercogs.beyonddimensions.client.ui.storage.StorageController
import com.wintercogs.beyonddimensions.client.ui.storage.StorageText
import com.wintercogs.beyonddimensions.common.menu.widget.StorageSort
import dev.compixel.host.gameState
import dev.compixel.ui.clearFocusOnOutsidePress
import dev.compixel.ui.ore.button.OreButton
import dev.compixel.ui.ore.button.OreButtonStyle
import dev.compixel.ui.ore.display.OreGlyph
import dev.compixel.ui.ore.display.OreIcon
import dev.compixel.ui.ore.display.OreText
import dev.compixel.ui.ore.input.OreTextField
import dev.compixel.ui.ore.layout.OreSurface
import dev.compixel.ui.ore.layout.OreSurfaceStyle
import dev.compixel.ui.ore.layout.OreVerticalDivider
import dev.compixel.ui.ore.navigation.OreListItem
import dev.compixel.ui.ore.overlay.OrePopover
import dev.compixel.ui.ore.overlay.OreTooltip
import dev.compixel.ui.ore.overlay.OreTooltipMode
import dev.compixel.ui.ore.selection.OreSwitch
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreTheme

/** 工具栏高度（与 OreTextField 默认高度一致） */
internal const val TOOLBAR_HEIGHT = 16
private const val TOOLBAR_GAP = 4
private const val SORT_BUTTON_WIDTH = 31 // 4dp 边距 + 8dp 排序方式 + 3dp 间隔 + 1dp 分割线 + 3dp 间隔 + 8dp 排序顺序 + 4dp 边距
private val SORT_POPOVER_MAX_WIDTH = 224.dp
private val SORT_POPOVER_PADDING = 6.dp
private val SORT_GRID_GAP = 1.dp
private val SORT_ROW_MIN_HEIGHT = 14.dp

private fun sortIcon(policy: StorageSort): String =
    when (policy) {
        StorageSort.NAME -> BdIcons.SortName
        StorageSort.QUANTITY -> BdIcons.SortQuantity
        StorageSort.MODID -> BdIcons.SortMod
        StorageSort.CREATIVE_TAB -> BdIcons.SortCreativeTab
        StorageSort.MAX_STACK -> BdIcons.SortMaxStack
        StorageSort.INSERTED_TIME -> BdIcons.SortInsertedTime
        StorageSort.MODIFIED_TIME -> BdIcons.SortModifiedTime
    }

/**
 * 输入框的本地文字，不必等一刻的往返。快照带回的较早文字不算外部改动；
 * 外部改动（如配方查看器同步搜索、点击语法标签）才同步进来。
 */
internal class LocalText(initial: String) {
    var value by mutableStateOf(initial)
        private set
    private val pending = ArrayDeque<String>()

    fun edit(text: String, send: (String) -> Unit) {
        value = text
        pending.addLast(text)
        send(text)
    }

    fun receive(external: String) {
        val echo = pending.indexOf(external)
        if (echo >= 0) repeat(echo + 1) { pending.removeFirst() } else value = external
    }
}

@Composable
internal fun rememberLocalText(external: String): LocalText {
    val text = remember { LocalText(external) }
    LaunchedEffect(external) { text.receive(external) }
    return text
}

/** 存储顶部工具栏：左侧 OreTextField 搜索框（右键清空，悬停查看语法），右侧双图标排序按钮（左方式｜右顺序） */
@Composable
internal fun StorageToolbar(
    controller: StorageController,
    act: StorageAct,
    text: StorageText,
    width: Int,
    searchFocus: FocusRequester,
    onSearchFocus: (Boolean) -> Unit,
) {
    val externalSearch by gameState { controller.searchText }
    val sort by gameState { controller.sort }
    val secondarySort by gameState { controller.secondarySort }
    val reverse by gameState { controller.reverse }
    val search = rememberLocalText(externalSearch)
    val colors = OreTheme.colors
    var sortOpen by remember { mutableStateOf(false) }

    Row(
        Modifier.width(width.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TOOLBAR_GAP.dp),
    ) {
        OreTextField(
            value = search.value,
            onValueChange = { search.edit(it) { value -> act { search(value) } } },
            placeholder = text.search,
            leadingIcon = { OreIcon(OreGlyph.MagnifyingGlass) },
            trailingIcon = {
                OreTooltip(
                    tooltip = { SearchHelp(text) },
                    maxWidth = 220.dp,
                    mode = OreTooltipMode.Immediate,
                ) {
                    OreIcon(
                        OreGlyph.Help,
                        Modifier.size(8.dp),
                        color = colors[OreColors.mutedText],
                        shadowColor = Color.Transparent,
                    )
                }
            },
            modifier =
                Modifier.weight(1f)
                    .height(TOOLBAR_HEIGHT.dp)
                    .clearFocusOnOutsidePress()
                    .onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { event ->
                        if (event.buttons.isSecondaryPressed && event.changes.none { it.isConsumed }) {
                            if (search.value.isNotEmpty()) {
                                search.edit("") { value -> act { search(value) } }
                            }
                            event.changes.forEach { it.consume() }
                        }
                    }
                    .focusRequester(searchFocus)
                    .onFocusChanged { onSearchFocus(it.hasFocus) },
        )
        Box {
            OreTooltip(
                tooltip = {
                    val style = OreTheme.typography.caption
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OreText(text.sort, style = style, color = colors[OreColors.mutedText], maxLines = 1)
                        OreText(
                            text.sortNames[sort] ?: text.sort,
                            style = style,
                            color = colors[OreColors.text],
                            maxLines = 1,
                        )
                    }
                    secondarySort?.let { secondary ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            OreText(
                                text.secondarySort,
                                style = style,
                                color = colors[OreColors.mutedText],
                                maxLines = 1
                            )
                            OreText(
                                text.sortNames[secondary] ?: "",
                                style = style,
                                color = colors[OreColors.text],
                                maxLines = 1,
                            )
                        }
                    }
                    if (reverse) {
                        OreText(text.reverse, style = style, color = colors[OreColors.indicator], maxLines = 1)
                    }
                },
                enabled = !sortOpen,
                mode = OreTooltipMode.Immediate,
            ) {
                OreButton(
                    onClick = { sortOpen = !sortOpen },
                    modifier = Modifier.size(SORT_BUTTON_WIDTH.dp, TOOLBAR_HEIGHT.dp),
                    style = OreButtonStyle.InlineTonal,
                    selected = sortOpen,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) {
                    OreIcon(sortIcon(sort), Modifier.size(8.dp), shadowColor = Color.Transparent)
                    Box(
                        Modifier.width(1.dp)
                            .height(8.dp)
                            .background(colors[OreColors.mutedText].copy(alpha = 0.35f))
                    )
                    OreIcon(
                        if (reverse) BdIcons.SortDesc else BdIcons.SortAsc,
                        Modifier.size(8.dp),
                        color = colors[OreColors.indicator],
                        shadowColor = Color.Transparent,
                    )
                }
            }
            OrePopover(
                expanded = sortOpen,
                onDismissRequest = { sortOpen = false },
                caret = false,
                maxWidth = SORT_POPOVER_MAX_WIDTH,
                contentPadding = PaddingValues(SORT_POPOVER_PADDING),
            ) {
                SortOptionsPopover(controller, act, text)
            }
        }
    }
}

/** 搜索框语法说明表：左侧等宽示例列，右侧折行释义，底部组合规则 */
@Composable
internal fun SearchHelp(text: StorageText, rule: String = text.searchRule) {
    val colors = OreTheme.colors
    val style = OreTheme.typography.caption
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val exampleWidth =
        remember(text.searchSyntax, style, density) {
            with(density) {
                text.searchSyntax.maxOf { (example, _) -> measurer.measure(example, style, maxLines = 1).size.width }
                    .toDp()
            }
        }
    OreText(text.searchHelp, style = style, color = colors[OreColors.text], maxLines = 1)
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        for ((example, meaning) in text.searchSyntax) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OreText(
                    example,
                    Modifier.width(exampleWidth),
                    style = style,
                    color = colors[OreColors.indicator],
                    maxLines = 1,
                )
                OreText(meaning, style = style, color = colors[OreColors.mutedText])
            }
        }
    }
    OreText(rule, style = style, color = colors[OreColors.disabledText])
}

/** 两列共用相同的行顺序；「无」是次要列的清除动作，不占选项行。 */
@Composable
private fun SortOptionsPopover(controller: StorageController, act: StorageAct, text: StorageText) {
    val sort by gameState { controller.sort }
    val secondarySort by gameState { controller.secondarySort }
    val reverse by gameState { controller.reverse }
    val colors = OreTheme.colors
    val size = rememberSortGridSize(text)
    val divider = colors[OreColors.mutedText].copy(alpha = 0.25f)
    val panel = colors[OreColors.panel]
    // 浅色浮层的基底比面板亮，直接放入原凹底会把可操作行压成一大块禁用灰。
    val well =
        if (panel.luminance() >= 0.25f) lerp(panel, Color.White, 0.66f)
        else lerp(colors[OreColors.canvas], panel, 0.66f)

    Column(Modifier.width(size.column * 2 + SORT_GRID_GAP), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(SORT_GRID_GAP),
        ) {
            SortColumnHeader(text.sort, Modifier.weight(1f))
            SortColumnHeader(text.secondarySort, Modifier.weight(1f), text.none, size.reset, secondarySort == null) {
                act { setSecondarySort(null) }
            }
        }
        OreSurface(Modifier.fillMaxWidth(), color = well, style = OreSurfaceStyle.Recessed) {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(2.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f)) {
                    for (policy in StorageSort.entries) {
                        SortOptionRow(
                            text.sortNames.getValue(policy),
                            size.rowHeights.getValue(policy),
                            selected = sort == policy,
                        ) {
                            act { setSort(policy) }
                        }
                    }
                }
                OreVerticalDivider(Modifier.fillMaxHeight(), color = divider)
                Column(Modifier.weight(1f)) {
                    for (policy in StorageSort.entries) {
                        SortOptionRow(
                            text.sortNames.getValue(policy),
                            size.rowHeights.getValue(policy),
                            selected = secondarySort == policy,
                            enabled = sort != policy,
                        ) {
                            act { setSecondarySort(policy) }
                        }
                    }
                }
            }
        }
        Box(Modifier.padding(horizontal = 3.dp, vertical = 1.dp)) {
            BdSettingRow(text.reverse) {
                OreSwitch(checked = reverse, onCheckedChange = { enabled -> act { setReverse(enabled) } })
            }
        }
    }
}

private data class SortGridSize(val column: Dp, val reset: Dp, val rowHeights: Map<StorageSort, Dp>)

@Composable
private fun rememberSortGridSize(text: StorageText): SortGridSize {
    val measurer = rememberTextMeasurer()
    val style = OreTheme.typography.label
    val caption = OreTheme.typography.caption
    val density = LocalDensity.current
    val viewport = LocalWindowInfo.current.containerSize.width
    return remember(text, style, caption, density, viewport, measurer) {
        with(density) {
            fun width(label: String) = measurer.measure(label, style, softWrap = false).size.width.toDp()
            val nameWidth = text.sortNames.values.maxOf(::width) + 18.dp
            val resetWidth =
                maxOf(20.dp, measurer.measure(text.none, caption, softWrap = false).size.width.toDp() + 8.dp)
            val headerWidth = maxOf(width(text.sort) + 12.dp, width(text.secondarySort) + resetWidth + 14.dp)
            val available =
                minOf(SORT_POPOVER_MAX_WIDTH, viewport.toDp() - 10.dp) - SORT_POPOVER_PADDING * 2 - SORT_GRID_GAP
            val column = minOf(maxOf(62.dp, nameWidth, headerWidth), (available / 2).coerceAtLeast(1.dp))
            val inner = (column - 18.dp).roundToPx().coerceAtLeast(1)
            val rows = text.sortNames.mapValues { (_, name) ->
                val measured = measurer.measure(name, style, maxLines = 3, constraints = Constraints(maxWidth = inner))
                maxOf(SORT_ROW_MIN_HEIGHT, measured.size.height.toDp() + 6.dp)
            }
            SortGridSize(column, minOf(resetWidth, column / 2), rows)
        }
    }
}

@Composable
private fun SortColumnHeader(
    label: String,
    modifier: Modifier,
    reset: String? = null,
    resetWidth: Dp = 0.dp,
    isReset: Boolean = false,
    onReset: () -> Unit = {},
) {
    Row(
        modifier.height(15.dp).padding(start = 8.dp, end = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OreText(
            label,
            modifier = Modifier.weight(1f),
            style = OreTheme.typography.label,
            color = OreTheme.colors[OreColors.text],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (reset != null) {
            if (isReset) {
                Box(
                    Modifier.height(13.dp).width(resetWidth).background(OreTheme.colors[OreColors.rowSelected])
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    OreText(reset, style = OreTheme.typography.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                OreButton(
                    onClick = onReset,
                    modifier = Modifier.height(13.dp).width(resetWidth),
                    style = OreButtonStyle.Outlined,
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) {
                    OreText(reset, style = OreTheme.typography.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun SortOptionRow(label: String, height: Dp, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = OreTheme.colors
    OreListItem(
        selected = selected,
        onClick = if (enabled && !selected) onClick else null,
        modifier = Modifier.fillMaxWidth().height(height),
        enabled = enabled,
    ) {
        OreText(
            label,
            style = OreTheme.typography.label,
            color = colors[if (enabled) OreColors.text else OreColors.disabledText],
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
