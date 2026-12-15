@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.wintercogs.beyonddimensions.client.ui.storage.section

import com.wintercogs.beyonddimensions.client.ui.storage.CategoryEditor
import com.wintercogs.beyonddimensions.client.ui.storage.StorageAct
import com.wintercogs.beyonddimensions.client.ui.storage.StorageText

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.client.ui.component.BdSectionLabel
import com.wintercogs.beyonddimensions.client.ui.component.SLOT_PITCH
import dev.compixel.forge.item.ItemIcon
import dev.compixel.forge.item.MinecraftItemIcon
import dev.compixel.ui.ore.button.OreButton
import dev.compixel.ui.ore.button.OreButtonStyle
import dev.compixel.ui.ore.button.OreIconButton
import dev.compixel.ui.ore.display.OreGlyph
import dev.compixel.ui.ore.display.OreIcon
import dev.compixel.ui.ore.display.OreText
import dev.compixel.ui.ore.input.OreTextField
import dev.compixel.ui.ore.inventory.OreSlot
import dev.compixel.ui.ore.inventory.OreSlotGroup
import dev.compixel.ui.ore.inventory.OreSlotStyle
import dev.compixel.ui.ore.overlay.OreTooltip
import dev.compixel.ui.ore.overlay.OreTooltipMode
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreTheme

private const val EDITOR_COLUMNS = 7

/** 分类编辑侧边面板：图标与名称、搜索式（带语法提示）、特定补充槽位与快捷语法片 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.CategoryEditorPanel(
    editor: CategoryEditor,
    act: StorageAct,
    text: StorageText,
    enabled: Boolean,
) {
    val colors = OreTheme.colors
    BdSectionLabel(
        title = text.editorTitle,
        trailing = {
            OreIconButton(
                contentDescription = "",
                onClick = { act { closeEditor() } },
                style = OreButtonStyle.Ghost,
                modifier = Modifier.size(14.dp),
            ) {
                OreIcon(OreGlyph.Cross, Modifier.size(8.dp))
            }
        },
    )
    Spacer(Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        OreTooltip(text.iconHint, mode = OreTooltipMode.Immediate) {
            MarkerSlot(editor.icon, name = null, selected = false, enabled = enabled, standalone = true) { right ->
                act { clickCategoryIcon(right) }
            }
        }
        val name = rememberLocalText(editor.name)
        OreTextField(
            value = name.value,
            onValueChange = { name.edit(it) { value -> act { renameCategory(value) } } },
            placeholder = text.name,
            enabled = enabled,
            modifier = Modifier.weight(1f),
        )
    }
    Spacer(Modifier.height(6.dp))
    BdSectionLabel(
        title = text.rule,
        trailing = {
            OreTooltip(
                tooltip = { SearchHelp(text, text.ruleHelp) },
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
    )
    Spacer(Modifier.height(3.dp))
    val search = rememberLocalText(editor.search)
    val ruleState = rememberTextFieldState(search.value)
    LaunchedEffect(search.value) {
        if (ruleState.text.toString() != search.value) {
            ruleState.setTextAndPlaceCursorAtEnd(search.value)
        }
    }
    LaunchedEffect(ruleState) {
        snapshotFlow { ruleState.text.toString() }.collect { current ->
            if (current != search.value) {
                search.edit(current) { value -> act { setCategorySearch(value) } }
            }
        }
    }
    OreTextField(
        state = ruleState,
        placeholder = text.rulePlaceholder,
        enabled = enabled,
        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 5),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(2.dp))
    OreText(
        text.matches.format(editor.matches),
        style = OreTheme.typography.caption,
        color = colors[OreColors.mutedText],
        maxLines = 1,
    )
    Spacer(Modifier.height(6.dp))
    BdSectionLabel(text.keys, hint = text.keysHint)
    Spacer(Modifier.height(3.dp))
    OreSlotGroup {
        Column {
            for (row in (0..editor.keys.size).chunked(EDITOR_COLUMNS)) {
                Row {
                    for (index in row) {
                        val key = editor.keys.getOrNull(index)
                        MarkerSlot(
                            icon = key?.icon,
                            name = key?.name,
                            selected = index == editor.inspected,
                            enabled = enabled,
                            standalone = false,
                        ) { right ->
                            act { clickCategoryKey(index, right) }
                        }
                    }
                }
            }
        }
    }
    if (editor.chips.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        BdSectionLabel(text.syntax, hint = text.syntaxHint)
        Spacer(Modifier.height(3.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for (chip in editor.chips) {
                OreButton(
                    onClick = { act { appendToSearch(chip) } },
                    enabled = enabled,
                    style = OreButtonStyle.InlineTonal,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) {
                    OreText(
                        chip,
                        style = OreTheme.typography.caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun MarkerSlot(
    icon: ItemIcon?,
    name: String?,
    selected: Boolean,
    enabled: Boolean,
    standalone: Boolean,
    onClick: (right: Boolean) -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    OreTooltip(name.orEmpty(), enabled = name != null, mode = OreTooltipMode.Immediate) {
        Box(
            Modifier.size(SLOT_PITCH.dp)
                .onPointerEvent(PointerEventType.Enter) { hovered = true }
                .onPointerEvent(PointerEventType.Exit) { hovered = false }
                .onPointerEvent(PointerEventType.Press) {
                    if (!enabled) return@onPointerEvent
                    when {
                        it.buttons.isPrimaryPressed -> onClick(false)
                        it.buttons.isSecondaryPressed -> onClick(true)
                    }
                }
        ) {
            OreSlot(
                modifier = Modifier.matchParentSize(),
                marked = true,
                highlighted = selected || hovered,
                style = if (standalone) OreSlotStyle.Recessed else OreSlotStyle.Auto,
            ) {
                icon?.let { MinecraftItemIcon(it, Modifier.fillMaxSize()) }
            }
        }
    }
}
