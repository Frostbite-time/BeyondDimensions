package com.wintercogs.beyonddimensions.client.ui.storage.section

import com.wintercogs.beyonddimensions.client.ui.storage.StorageAct
import com.wintercogs.beyonddimensions.client.ui.storage.StorageController
import com.wintercogs.beyonddimensions.client.ui.storage.StorageText
import com.wintercogs.beyonddimensions.client.ui.storage.StorageUiScale

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.client.ui.component.BdSettingsHeading
import com.wintercogs.beyonddimensions.client.ui.component.BdSettingRow
import dev.compixel.host.gameState
import dev.compixel.ui.ore.input.OreIntField
import dev.compixel.ui.ore.selection.OreSelect
import dev.compixel.ui.ore.selection.OreSwitch
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreTheme

/** 存储设置页：行列、缩放、右键菜单、搜索行为与工作台保留偏好 */
@Composable
internal fun StorageViewOptions(
    controller: StorageController,
    act: StorageAct,
    text: StorageText,
    shown: Boolean,
) {
    val preferredColumns by gameState { controller.preferredColumns }
    val preferredRows by gameState { controller.preferredRows }
    val uiScale by gameState { controller.uiScale }
    val autoMinRows by gameState { controller.autoMinRows }
    val screenTransitions by gameState { controller.screenTransitions }
    val maxUiScale by gameState { controller.maxUiScale }
    val rightClickMenu by gameState { controller.rightClickMenu }
    val dropKey by gameState { controller.dropKey }
    val keepSearch by gameState { controller.keepSearch }
    val syncSearch by gameState { controller.syncSearch }
    val keepCrafting by gameState { controller.keepCrafting }
    val colors = OreTheme.colors

    BdSettingsHeading(text.layout)
    BdSettingRow(text.columns) {
        OreIntField(
            value = preferredColumns,
            onValueChange = { columns -> act { setPreferredSize(columns, preferredRows) } },
            modifier = Modifier.width(68.dp),
            range = 9..99,
            enabled = shown,
        )
    }
    BdSettingRow(text.rows) {
        OreIntField(
            value = preferredRows,
            onValueChange = { rows -> act { setPreferredSize(preferredColumns, rows) } },
            modifier = Modifier.width(68.dp),
            range = 2..99,
            enabled = shown,
        )
    }
    Column(Modifier.fillMaxWidth()) {
        BdSettingRow(text.uiScale, titleHelp = text.uiScaleHelp) {
            ScaleChooser(uiScale, maxUiScale, text, shown) { scale -> act { setUiScale(scale) } }
        }
        if (uiScale == StorageUiScale.AUTO) {
            Spacer(Modifier.height(3.dp))
            Box(
                Modifier.fillMaxWidth()
                    .padding(start = 4.dp)
                    .drawBehind {
                        drawRect(colors[OreColors.border], Offset.Zero, Size(1.dp.toPx(), size.height))
                    }
                    .padding(start = 6.dp, top = 2.dp, bottom = 2.dp),
            ) {
                BdSettingRow(text.autoMinRows, text.autoMinRowsHint) {
                    OreIntField(
                        value = autoMinRows,
                        onValueChange = { rows -> act { setAutoMinRows(rows) } },
                        modifier = Modifier.width(68.dp),
                        range = 2..99,
                        enabled = shown,
                    )
                }
            }
        }
    }
    BdSettingRow(text.screenTransitions, text.screenTransitionsHint) {
        OreSwitch(checked = screenTransitions, onCheckedChange = { act { setScreenTransitions(it) } }, enabled = shown)
    }
    BdSettingsHeading(text.interaction, first = false)
    BdSettingRow(text.rightClickMenu, text.rightClickMenuHint) {
        OreSwitch(checked = rightClickMenu, onCheckedChange = { act { setRightClickMenu(it) } }, enabled = shown)
    }
    BdSettingRow(text.dropKey, text.dropKeyHint) {
        OreSwitch(checked = dropKey, onCheckedChange = { act { setDropKey(it) } }, enabled = shown)
    }
    BdSettingsHeading(text.searchTitle, first = false)
    BdSettingRow(text.keepSearch) {
        OreSwitch(checked = keepSearch, onCheckedChange = { act { setKeepSearch(it) } }, enabled = shown)
    }
    BdSettingRow(text.syncSearch, text.syncSearchHint) {
        OreSwitch(checked = syncSearch, onCheckedChange = { act { setSyncSearch(it) } }, enabled = shown)
    }
    BdSettingsHeading(text.workbench, first = false)
    BdSettingRow(text.keepCrafting, text.keepCraftingHint) {
        OreSwitch(checked = keepCrafting, onCheckedChange = { act { setKeepCrafting(it) } }, enabled = shown)
    }
}

@Composable
private fun ScaleChooser(
    selected: Int,
    maxScale: Int,
    text: StorageText,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    val options =
        remember(maxScale, selected) {
            buildList {
                add(StorageUiScale.AUTO)
                add(StorageUiScale.FOLLOW_GAME)
                val upper = maxOf(1, maxScale, selected)
                for (scale in 1..upper) add(scale)
            }
        }
    OreSelect(
        options = options,
        selected = selected,
        onSelectionChange = onSelect,
        modifier = Modifier.width(84.dp),
        enabled = enabled,
        optionLabel = { value ->
            when (value) {
                StorageUiScale.AUTO -> text.uiScaleAuto
                StorageUiScale.FOLLOW_GAME -> text.uiScaleFollowGame
                else -> "${value}x"
            }
        },
    )
}
