@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.wintercogs.beyonddimensions.client.ui.storage.section

import com.wintercogs.beyonddimensions.client.ui.storage.StorageAct
import com.wintercogs.beyonddimensions.client.ui.storage.StorageController
import com.wintercogs.beyonddimensions.client.ui.storage.StorageText

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.client.ui.storage.contentWidth
import kotlin.math.ceil
import com.wintercogs.beyonddimensions.client.ui.base.BdPopoverGuard
import com.wintercogs.beyonddimensions.client.ui.component.BdSectionLabel
import com.wintercogs.beyonddimensions.client.ui.component.BdSettingRow
import com.wintercogs.beyonddimensions.common.menu.widget.StorageSort
import dev.compixel.host.gameState
import dev.compixel.ui.ore.button.OreButton
import dev.compixel.ui.ore.button.OreButtonStyle
import dev.compixel.ui.ore.display.OreGlyph
import dev.compixel.ui.ore.display.OreIcon
import dev.compixel.ui.ore.display.OreText
import dev.compixel.ui.ore.input.OreTextField
import dev.compixel.ui.ore.layout.OreDivider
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
private const val MIN_SEARCH_WIDTH = 80 // 搜索、帮助和边距占 34 dp，另给输入内容留空间
private const val SORT_CHROME = 2 * 8 + 2 * 3 + 2 * 5 // 两枚图标、间距和内边距

/** 只把与当前选项无关的测量结果交给游戏线程，视口和工具栏共享同一份分行规则。 */
internal data class ToolbarSize(val sortWidth: Int = 0, val sortHeight: Int = TOOLBAR_HEIGHT) {
    fun stacked(width: Int) = width < MIN_SEARCH_WIDTH + TOOLBAR_GAP + sortWidth

    fun extraHeight(width: Int) = if (stacked(width)) TOOLBAR_GAP + sortHeight else 0
}

@Composable
private fun rememberToolbarSize(text: StorageText): ToolbarSize {
    val measurer = rememberTextMeasurer()
    val style = OreTheme.typography.label
    val density = LocalDensity.current
    return remember(text, style, measurer, density) {
        with(density) {
            val labels = text.sortNames.values
            val longest = labels.maxOf { measurer.measure(it, style, softWrap = false).size.width }
            val width = ceil(longest / this.density).toInt() + SORT_CHROME + 1
            // 极长的资源包译名即使单独占一行仍可能换行，按最窄九列预留所有选项需要的高度。
            if (width <= contentWidth(9)) ToolbarSize(width)
            else {
                val limit = Constraints(maxWidth = (contentWidth(9) - SORT_CHROME).dp.roundToPx())
                val height = labels.maxOf { measurer.measure(it, style, constraints = limit).size.height }
                ToolbarSize(width, maxOf(TOOLBAR_HEIGHT, ceil(height / this.density).toInt() + 4))
            }
        }
    }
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

/** 存储顶部工具栏：左侧 OreTextField 搜索框（右键清空，悬停查看语法），右侧紧凑排序弹出按钮 */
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
    val reverse by gameState { controller.reverse }
    val search = rememberLocalText(externalSearch)
    val colors = OreTheme.colors
    var sortOpen by remember { mutableStateOf(false) }

    BdPopoverGuard(sortOpen)

    val size = rememberToolbarSize(text)
    LaunchedEffect(size) { act { updateToolbarSize(size) } }
    val stacked = size.stacked(width)
    val buttonWidth = if (stacked) width else size.sortWidth
    val buttonHeight = if (stacked) size.sortHeight else TOOLBAR_HEIGHT

    val searchField: @Composable (Modifier) -> Unit = { fieldModifier ->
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
                fieldModifier.height(TOOLBAR_HEIGHT.dp)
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
    }
    val sortButton: @Composable () -> Unit = {
        Box {
            OreButton(
                onClick = { sortOpen = !sortOpen },
                modifier = Modifier.size(buttonWidth.dp, buttonHeight.dp),
                style = OreButtonStyle.InlineTonal,
                contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp),
            ) {
                OreIcon(OreGlyph.Sort, Modifier.size(8.dp), shadowColor = Color.Transparent)
                OreText(
                    text.sortNames[sort] ?: text.sort,
                    style = OreTheme.typography.label,
                    modifier = Modifier.weight(1f, fill = false),
                )
                OreIcon(
                    if (reverse) OreGlyph.ArrowUp else OreGlyph.ArrowDown,
                    Modifier.size(8.dp),
                    color = colors[OreColors.indicator],
                    shadowColor = Color.Transparent,
                )
            }
            OrePopover(
                expanded = sortOpen,
                onDismissRequest = { sortOpen = false },
                caret = false,
                maxWidth = 230.dp,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp),
            ) {
                SortOptionsPopover(controller, act, text)
            }
        }
    }

    if (stacked) {
        Column(Modifier.width(width.dp), verticalArrangement = Arrangement.spacedBy(TOOLBAR_GAP.dp)) {
            searchField(Modifier.fillMaxWidth())
            sortButton()
        }
    } else {
        Row(
            Modifier.width(width.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TOOLBAR_GAP.dp),
        ) {
            searchField(Modifier.weight(1f))
            sortButton()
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
                text.searchSyntax.maxOf { (example, _) -> measurer.measure(example, style, maxLines = 1).size.width }.toDp()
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

@Composable
private fun SortOptionsPopover(controller: StorageController, act: StorageAct, text: StorageText) {
    val sort by gameState { controller.sort }
    val secondarySort by gameState { controller.secondarySort }
    val reverse by gameState { controller.reverse }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.width(IntrinsicSize.Max), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            BdSectionLabel(text.sort)
            Spacer(Modifier.height(2.dp))
            for (policy in StorageSort.entries) {
                CompactOptionRow(text.sortNames.getValue(policy), selected = sort == policy) {
                    act { setSort(policy) }
                }
            }
        }
        Column(Modifier.width(IntrinsicSize.Max), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            BdSectionLabel(text.secondarySort)
            Spacer(Modifier.height(2.dp))
            CompactOptionRow(text.none, selected = secondarySort == null) {
                act { setSecondarySort(null) }
            }
            for (policy in StorageSort.entries) {
                CompactOptionRow(
                    text.sortNames.getValue(policy),
                    selected = secondarySort == policy,
                    enabled = policy != sort,
                ) {
                    act { setSecondarySort(policy) }
                }
            }
        }
    }
    OreDivider()
    BdSettingRow(text.reverse) {
        OreSwitch(checked = reverse, onCheckedChange = { enabled -> act { setReverse(enabled) } })
    }
}

@Composable
internal fun CompactOptionRow(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = OreTheme.colors
    OreListItem(
        selected = selected,
        onClick = if (enabled && !selected) onClick else null,
        modifier = Modifier.fillMaxWidth().height(15.dp),
        enabled = enabled,
    ) {
        OreText(
            label,
            style = OreTheme.typography.label,
            color =
                when {
                    !enabled -> colors[OreColors.disabledText]
                    selected -> colors[OreColors.text]
                    else -> colors[OreColors.mutedText]
                },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
