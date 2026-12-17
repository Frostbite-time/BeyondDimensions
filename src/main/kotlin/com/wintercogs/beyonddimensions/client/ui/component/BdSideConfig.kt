@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.wintercogs.beyonddimensions.client.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.api.machine.SettingEditor
import com.wintercogs.beyonddimensions.api.registry.BDRegistries
import com.wintercogs.beyonddimensions.client.ui.base.tr
import com.wintercogs.beyonddimensions.client.ui.theme.BdPalette
import com.wintercogs.beyonddimensions.common.block.orientation.FacingRule
import com.wintercogs.beyonddimensions.common.machine.MachineSides
import com.wintercogs.beyonddimensions.common.machine.RelativeSide
import com.wintercogs.beyonddimensions.common.machine.setting.SideMode
import com.wintercogs.beyonddimensions.common.menu.machine.MachineSettingsSync
import dev.compixel.forge.item.ItemIcon
import dev.compixel.forge.item.MinecraftItemIcon
import dev.compixel.ui.ore.display.OreText
import dev.compixel.ui.ore.layout.OreSurface
import dev.compixel.ui.ore.layout.OreSurfaceStyle
import dev.compixel.ui.ore.overlay.OreTooltip
import dev.compixel.ui.ore.overlay.OreTooltipMode
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreSounds
import dev.compixel.ui.ore.theme.OreTheme
import dev.compixel.ui.theme.LocalSoundPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import java.util.*

@Immutable
data class SideFace(
    val setting: ResourceLocation,
    val column: Int,
    val row: Int,
    val title: String,
    val options: List<SideMode>,
    val selected: Int,
    val enabled: Boolean,
    val neighbor: ItemIcon?,
)

@Immutable
data class SidesState(val faces: List<SideFace>, val modes: Map<SideMode, String>)

/** 生成设置页上的面配置（游戏线程）；相邻方块不变时沿用已有图标 */
class MachineSidesView(private val level: Level, private val pos: BlockPos) {
    private val neighbors = EnumMap<Direction, Neighbor>(Direction::class.java)
    private val title = tr("ui.beyonddimensions.side.title")

    private class Neighbor(val block: Block, val icon: ItemIcon?, val name: String?)

    /** 快速计算自身朝向与六个相邻方块的签名，供设置缓存判断是否需要重建 */
    fun neighborSignature(): Int {
        var h = FacingRule.orientation(level.getBlockState(pos)).hashCode()
        for (dir in Direction.entries) {
            h = 31 * h + System.identityHashCode(level.getBlockState(pos.relative(dir)).block)
        }
        return h
    }

    fun row(snapshot: MachineSettingsSync.Snapshot): MachineSettingRow? {
        val type = snapshot.machineType() ?: return null
        if (!MachineSides.hasSides(type)) return null
        val orientation = FacingRule.orientation(level.getBlockState(pos))
        val modes = EnumMap<SideMode, String>(SideMode::class.java)
        val faces =
            LAYOUT.map { (side, column, row) ->
                val setting = MachineSides.face(side)
                val entry = checkNotNull(type.entry(setting))
                val editor = entry.editor() as SettingEditor.Choice<SideMode>
                for (mode in editor.options()) modes.getOrPut(mode) { tr(editor.optionLabel().apply(mode)) }
                val neighbor = neighbor(side.direction(orientation))
                val name = tr(entry.labelKey())
                SideFace(
                    checkNotNull(BDRegistries.MACHINE_SETTINGS.get().getKey(setting)),
                    column,
                    row,
                    neighbor.name?.let { tr("ui.beyonddimensions.side.face", name, it) } ?: name,
                    editor.options(),
                    editor.options().indexOf(entry.valueIn(snapshot.settings())),
                    !snapshot.isLocked(setting),
                    neighbor.icon,
                )
            }
        val sides = MachineSettingControl.Sides(SidesState(faces, modes.toMap()))
        return MachineSettingRow(faces.first().setting, title, null, sides, true)
    }

    private fun neighbor(direction: Direction): Neighbor {
        val state = level.getBlockState(pos.relative(direction))
        neighbors[direction]?.takeIf { it.block == state.block }?.let { return it }
        val item = state.block.asItem()
        val icon = if (item == Items.AIR) null else ItemIcon.snapshot(ItemStack(item))
        val name = if (state.isAir) null else state.block.name.string
        return Neighbor(state.block, icon, name).also { neighbors[direction] = it }
    }
}

private val LAYOUT =
    listOf(
        Triple(RelativeSide.TOP, 1, 0),
        Triple(RelativeSide.LEFT, 0, 1),
        Triple(RelativeSide.FRONT, 1, 1),
        Triple(RelativeSide.RIGHT, 2, 1),
        Triple(RelativeSide.BACK, 0, 2),
        Triple(RelativeSide.BOTTOM, 1, 2),
    )

fun machineSidesView(be: BlockEntity?): MachineSidesView? = be?.level?.let { MachineSidesView(it, be.blockPos) }

private const val CELL = 20
private const val CELL_GAP = 2

/** 六面展开配置图：左键顺时针切换模式，右键逆时针切换 */
@Composable
fun BdMachineSides(title: String, state: SidesState, shown: Boolean, onPick: (MachineSettingPick) -> Unit) {
    val colors = OreTheme.colors
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OreText(title, style = OreTheme.typography.body, color = colors[OreColors.text], maxLines = 1)
        OreSurface(Modifier.fillMaxWidth(), style = OreSurfaceStyle.Recessed) {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 5.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.size((3 * CELL + 2 * CELL_GAP).dp)) {
                    for (face in state.faces) {
                        key(face.setting) {
                            FaceCell(
                                face,
                                state.modes,
                                shown,
                                onPick,
                                Modifier.offset(
                                    (face.column * (CELL + CELL_GAP)).dp,
                                    (face.row * (CELL + CELL_GAP)).dp
                                ),
                            )
                        }
                    }
                }
                SideLegend(state.modes)
            }
        }
    }
}

@Composable
private fun sideColor(mode: SideMode?): Color? {
    val colors = OreTheme.colors
    return when (mode) {
        SideMode.INPUT -> BdPalette.sideInput(colors)
        SideMode.OUTPUT -> BdPalette.sideOutput(colors)
        SideMode.BOTH -> BdPalette.sideBoth(colors)
        SideMode.NONE,
        null -> null
    }
}

@Composable
private fun FaceCell(
    face: SideFace,
    modes: Map<SideMode, String>,
    shown: Boolean,
    onPick: (MachineSettingPick) -> Unit,
    modifier: Modifier,
) {
    val colors = OreTheme.colors
    val soundPlayer = LocalSoundPlayer.current
    val toggleSound = OreTheme.sounds[OreSounds.toggle]
    val mode = face.options.getOrNull(face.selected)
    val tint = sideColor(mode)
    val enabled = shown && face.enabled && face.options.isNotEmpty()
    var hovered by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    fun pick(step: Int) {
        if (!enabled) return
        onPick(MachineSettingPick(face.setting, (face.selected + step).mod(face.options.size).toLong()))
        soundPlayer.play(toggleSound)
    }

    val edge =
        when {
            !hovered || !enabled -> tint ?: colors[OreColors.border]
            tint == null -> colors[OreColors.indicator]
            else -> lerp(tint, colors[OreColors.text], 0.4f)
        }
    val fill =
        when {
            tint != null -> tint.copy(alpha = if (hovered && enabled) 0.28f else 0.18f)
            hovered && enabled -> colors[OreColors.hovered]
            else -> colors[OreColors.raised]
        }

    OreTooltip(
        tooltip = {
            OreText(face.title, style = OreTheme.typography.caption, color = colors[OreColors.text])
            mode?.let(modes::get)?.let {
                SideLabel(tint, it, colors[OreColors.text])
            }
        },
        modifier = modifier,
        mode = OreTooltipMode.Immediate,
    ) {
        Box(
            Modifier.size(CELL.dp)
                .alpha(if (face.enabled) 1f else 0.55f)
                .background(fill)
                .border(1.dp, edge)
                .drawBehind {
                    // 焦点环画在单元外侧的留隙中，不覆盖表示面模式的色边。
                    if (focused && enabled) {
                        val width = 1.dp.toPx()
                        drawRect(
                            colors[OreColors.focus],
                            topLeft = Offset(-width / 2, -width / 2),
                            size = Size(size.width + width, size.height + width),
                            style = Stroke(width),
                        )
                    }
                }
                .onFocusChanged { focused = it.isFocused }
                .onKeyEvent {
                    if (it.key != Key.Enter && it.key != Key.NumPadEnter && it.key != Key.Spacebar) return@onKeyEvent false
                    if (it.type == KeyEventType.KeyUp) pick(if (it.isShiftPressed) -1 else 1)
                    true
                }
                .focusable(enabled)
                .onPointerEvent(PointerEventType.Enter) { hovered = true }
                .onPointerEvent(PointerEventType.Exit) { hovered = false }
                .onPointerEvent(PointerEventType.Press) {
                    if (!enabled) return@onPointerEvent
                    val step =
                        when {
                            it.buttons.isPrimaryPressed -> 1
                            it.buttons.isSecondaryPressed -> -1
                            else -> return@onPointerEvent
                        }
                    focusManager.clearFocus()
                    pick(step)
                },
            contentAlignment = Alignment.Center,
        ) {
            face.neighbor?.let { MinecraftItemIcon(it, Modifier.size(16.dp)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SideLegend(modes: Map<SideMode, String>) {
    val colors = OreTheme.colors
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for ((mode, label) in modes) {
            SideLabel(sideColor(mode), label, colors[OreColors.mutedText])
        }
    }
}

/** 色样表示模式，文字不直接使用可能与气泡底色接近的自定义模式色。 */
@Composable
private fun SideLabel(tint: Color?, label: String, ink: Color) {
    val colors = OreTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(
            Modifier.size(6.dp)
                .background(tint?.copy(alpha = 0.22f) ?: colors[OreColors.raised])
                .border(1.dp, tint ?: colors[OreColors.border])
        )
        OreText(label, style = OreTheme.typography.caption, color = ink, maxLines = 1)
    }
}
