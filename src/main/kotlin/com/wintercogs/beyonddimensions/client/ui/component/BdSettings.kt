package com.wintercogs.beyonddimensions.client.ui.component

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.api.machine.MachineType
import com.wintercogs.beyonddimensions.api.machine.SettingEditor
import com.wintercogs.beyonddimensions.api.registry.BDRegistries
import com.wintercogs.beyonddimensions.client.ui.base.tr
import com.wintercogs.beyonddimensions.common.machine.MachineSides
import com.wintercogs.beyonddimensions.common.menu.machine.MachineSettingsSync
import dev.compixel.ui.ore.button.OreButton
import dev.compixel.ui.ore.button.OreButtonStyle
import dev.compixel.ui.ore.display.OreGlyph
import dev.compixel.ui.ore.display.OreIcon
import dev.compixel.ui.ore.display.OreText
import dev.compixel.ui.ore.input.OreLongField
import dev.compixel.ui.ore.layout.OreDivider
import dev.compixel.ui.ore.overlay.OreTooltip
import dev.compixel.ui.ore.overlay.OreTooltipMode
import dev.compixel.ui.ore.selection.OreChip
import dev.compixel.ui.ore.selection.OreChipGroup
import dev.compixel.ui.ore.selection.OreSegmentedButton
import dev.compixel.ui.ore.selection.OreSelect
import dev.compixel.ui.ore.selection.OreSwitch
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreTheme
import net.minecraft.resources.ResourceLocation

/** 设置页大类与同一组的设置项靠近；独立短标签（背包、弹窗等）仍使用 [BdSectionLabel]。 */
@Composable
fun BdSettingsHeading(title: String, first: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().padding(top = if (first) 0.dp else 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        OreText(
            title,
            style = OreTheme.typography.title,
            color = OreTheme.colors[OreColors.text],
        )
        OreDivider(Modifier.weight(1f))
    }
}

/** 分组小标题：轻量无堆砌，可选说明图标与右侧操作区 */
@Composable
fun BdSectionLabel(
    title: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = OreTheme.colors
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        OreText(
            title,
            style = OreTheme.typography.label,
            color = colors[OreColors.mutedText],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (hint != null) {
            OreTooltip(hint, mode = OreTooltipMode.Immediate) {
                OreIcon(
                    OreGlyph.InformationCircle,
                    Modifier.size(8.dp),
                    color = colors[OreColors.disabledText],
                    shadowColor = Color.Transparent,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        if (trailing != null) trailing()
    }
}

/** 横向设置行：左侧标题与说明，右侧控件 */
@Composable
fun BdSettingRow(
    title: String,
    description: String? = null,
    titleHelp: String? = null,
    control: @Composable () -> Unit,
) {
    val colors = OreTheme.colors
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                OreText(title, style = OreTheme.typography.body, color = colors[OreColors.text], maxLines = 1)
                if (titleHelp != null) {
                    OreTooltip(titleHelp, mode = OreTooltipMode.Immediate) {
                        OreIcon(
                            OreGlyph.InformationCircle,
                            Modifier.size(8.dp),
                            color = colors[OreColors.disabledText],
                            shadowColor = Color.Transparent,
                        )
                    }
                }
            }
            if (description != null) {
                OreText(description, style = OreTheme.typography.caption, color = colors[OreColors.mutedText])
            }
        }
        control()
    }
}

/** 纵向选择设置：上方标题与说明，下方铺满控件（分段按钮/下拉/循环） */
@Composable
fun BdChoiceSetting(
    title: String,
    description: String? = null,
    control: @Composable () -> Unit,
) {
    val colors = OreTheme.colors
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            OreText(title, style = OreTheme.typography.body, color = colors[OreColors.text], maxLines = 1)
            if (description != null) {
                OreText(description, style = OreTheme.typography.caption, color = colors[OreColors.mutedText])
            }
        }
        control()
    }
}

/** 设置页的一行，由游戏线程按机器类型生成 */
@Immutable
data class MachineSettingRow(
    val setting: ResourceLocation,
    val title: String,
    val description: String?,
    val control: MachineSettingControl,
    val enabled: Boolean,
    val section: String? = null,
)

/** 一行设置用的控件，与 [SettingEditor] 一一对应，另有六个面合成的面配置 */
@Immutable
sealed interface MachineSettingControl {
    data class Buttons(val options: List<String>, val selected: Int) : MachineSettingControl
    data class Cycle(val options: List<String>, val selected: Int) : MachineSettingControl
    data class Dropdown(val options: List<String>, val selected: Int) : MachineSettingControl
    data class Toggle(val on: Boolean) : MachineSettingControl
    data class Chip(val label: String, val on: Boolean) : MachineSettingControl
    data class NumberField(val value: Long, val range: LongRange) : MachineSettingControl
    data class Sides(val state: SidesState) : MachineSettingControl
}

/** 设置页上的一次修改 */
data class MachineSettingPick(val setting: ResourceLocation, val value: Long)

/**
 * 机器设置行缓存器（运行在游戏线程）：仅在同步快照或相邻方块状态真正变化时重算设置行，避免每刻重复构建列表与翻译。
 */
class MachineSettingsCache(private val sides: MachineSidesView? = null) {
    private var lastSnapshot: MachineSettingsSync.Snapshot? = null
    private var lastNeighbors: Int = 0
    private var cachedRows: List<MachineSettingRow> = emptyList()

    fun rows(snapshot: MachineSettingsSync.Snapshot): List<MachineSettingRow> {
        val neighbors = sides?.neighborSignature() ?: 0
        if (snapshot == lastSnapshot && neighbors == lastNeighbors) return cachedRows
        lastSnapshot = snapshot
        lastNeighbors = neighbors
        cachedRows = machineSettingRows(snapshot, sides)
        return cachedRows
    }
}

/** 按菜单同步来的设置生成设置页的各行，顺序与分组与机器类型的声明相同；在游戏线程调用 */
fun machineSettingRows(
    snapshot: MachineSettingsSync.Snapshot,
    sides: MachineSidesView? = null,
): List<MachineSettingRow> {
    val type = snapshot.machineType() ?: return emptyList()
    val firstFace = type.settings().firstOrNull { MachineSides.isFace(it.setting()) }
    return type.settings().mapNotNull { entry ->
        val row =
            when {
                !MachineSides.isSideSetting(type, entry.setting()) -> settingRow(entry, snapshot)
                sides == null -> null
                entry === firstFace -> sides.row(snapshot)
                MachineSides.isFace(entry.setting()) -> null
                else -> settingRow(entry, snapshot)
            }
        val section = entry.sectionKey()
        if (row == null || section == null) row else row.copy(section = tr(section))
    }
}

private fun <T> settingRow(entry: MachineType.Entry<T>, snapshot: MachineSettingsSync.Snapshot): MachineSettingRow? {
    val setting = entry.setting()
    val id = BDRegistries.MACHINE_SETTINGS.getKey(setting) ?: return null
    val value = entry.valueIn(snapshot.settings())
    val locked = snapshot.isLocked(setting)
    val hint = (if (locked) entry.lockedHintKey() ?: entry.hintKey() else entry.hintKey())?.let(::tr)
    val title = tr(entry.labelKey())
    return when (val editor = entry.editor()) {
        is SettingEditor.Choice<T> -> {
            val selected = editor.options().indexOf(value).coerceAtLeast(0)
            val options = editor.options().map { tr(editor.optionLabel().apply(it)) }
            val control =
                when (editor) {
                    is SettingEditor.Buttons<T> -> MachineSettingControl.Buttons(options, selected)
                    is SettingEditor.Cycle<T> -> MachineSettingControl.Cycle(options, selected)
                    is SettingEditor.Dropdown<T> -> MachineSettingControl.Dropdown(options, selected)
                }
            val description = editor.optionHint()?.apply(editor.options()[selected])?.let(::tr) ?: hint
            MachineSettingRow(id, title, description, control, !locked)
        }

        is SettingEditor.Toggle<T> ->
            MachineSettingRow(id, title, hint, MachineSettingControl.Toggle(value == editor.on()), !locked)

        is SettingEditor.Chip<T> ->
            MachineSettingRow(
                id,
                title,
                hint,
                MachineSettingControl.Chip(tr(editor.labelKey()), value == editor.on()),
                !locked,
            )

        is SettingEditor.NumberField<T> -> {
            val number =
                MachineSettingControl.NumberField(editor.toLong().applyAsLong(value), editor.min()..editor.max())
            MachineSettingRow(id, title, hint, number, !locked)
        }
    }
}

/** 机器的设置页，每项设置一行，相邻短开关合为 [OreChipGroup]，全部采用原生 Ore UI 控件 */
@Composable
fun BdMachineSettings(rows: List<MachineSettingRow>, shown: Boolean, onPick: (MachineSettingPick) -> Unit) {
    var start = 0
    while (start < rows.size) {
        val row = rows[start]
        var end = start + 1
        if (row.control is MachineSettingControl.Chip) {
            while (end < rows.size && rows[end].control is MachineSettingControl.Chip && rows[end].section == row.section) {
                end++
            }
        }
        val opensSection = row.section != null && (start == 0 || rows[start - 1].section != row.section)
        val first = start == 0
        val group = rows.subList(start, end)
        key(row.setting) {
            if (opensSection) {
                BdSettingsHeading(row.section, first = first)
            }
            if (row.control is MachineSettingControl.Chip) {
                SettingChips(group, shown, onPick)
            } else {
                SettingRow(row, shown, onPick)
            }
        }
        start = end
    }
}

@Composable
private fun SettingRow(row: MachineSettingRow, shown: Boolean, onPick: (MachineSettingPick) -> Unit) {
    val enabled = shown && row.enabled
    val pick = { value: Long -> onPick(MachineSettingPick(row.setting, value)) }
    val pickOption = { index: Int -> pick(index.toLong()) }
    when (val control = row.control) {
        is MachineSettingControl.Buttons ->
            BdChoiceSetting(row.title, row.description) {
                if (control.options.size <= 3) {
                    OreSegmentedButton(
                        options = control.options,
                        selectedIndex = control.selected,
                        onSelectionChange = pickOption,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = enabled,
                    )
                } else {
                    val indices = control.options.indices.toList()
                    OreSelect(
                        options = indices,
                        selected = control.selected.takeIf { it in control.options.indices },
                        onSelectionChange = pickOption,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = enabled,
                        optionLabel = { control.options[it] },
                    )
                }
            }

        is MachineSettingControl.Cycle ->
            BdChoiceSetting(row.title, row.description) {
                val label = control.options.getOrElse(control.selected) { "" }
                OreButton(
                    text = label,
                    onClick = {
                        if (control.options.isNotEmpty()) {
                            pickOption((control.selected + 1) % control.options.size)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = enabled && control.options.isNotEmpty(),
                    style = OreButtonStyle.Secondary,
                    trailingIcon = { OreIcon(OreGlyph.CycleArrows, Modifier.size(9.dp)) },
                )
            }

        is MachineSettingControl.Dropdown ->
            BdChoiceSetting(row.title, row.description) {
                val indices = control.options.indices.toList()
                OreSelect(
                    options = indices,
                    selected = control.selected.takeIf { it in control.options.indices },
                    onSelectionChange = pickOption,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = enabled,
                    optionLabel = { control.options[it] },
                )
            }

        is MachineSettingControl.Toggle ->
            BdSettingRow(row.title, row.description) {
                OreSwitch(checked = control.on, onCheckedChange = { pick(if (it) 0 else 1) }, enabled = enabled)
            }

        is MachineSettingControl.Chip -> SettingChips(listOf(row), shown, onPick)

        is MachineSettingControl.NumberField ->
            BdSettingRow(row.title, row.description) {
                OreLongField(
                    value = control.value,
                    onValueChange = pick,
                    modifier = Modifier.width(74.dp),
                    range = control.range,
                    enabled = enabled,
                )
            }

        is MachineSettingControl.Sides -> BdMachineSides(row.title, control.state, shown, onPick)
    }
}

@Composable
private fun SettingChips(rows: List<MachineSettingRow>, shown: Boolean, onPick: (MachineSettingPick) -> Unit) {
    val colors = OreTheme.colors
    OreChipGroup(Modifier.fillMaxWidth()) {
        for (row in rows) {
            key(row.setting) {
                val chip = row.control as MachineSettingControl.Chip
                OreTooltip(
                    tooltip = {
                        OreText(row.title, style = OreTheme.typography.caption, color = colors[OreColors.text])
                        row.description?.let {
                            OreText(it, style = OreTheme.typography.caption, color = colors[OreColors.mutedText])
                        }
                    },
                    modifier = Modifier.weight(1f),
                    mode = OreTooltipMode.Immediate,
                ) {
                    OreChip(
                        label = chip.label,
                        selected = chip.on,
                        onClick = { onPick(MachineSettingPick(row.setting, if (chip.on) 1 else 0)) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = shown && row.enabled,
                    )
                }
            }
        }
    }
}
