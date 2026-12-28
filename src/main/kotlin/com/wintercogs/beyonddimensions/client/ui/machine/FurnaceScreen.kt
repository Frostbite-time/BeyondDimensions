package com.wintercogs.beyonddimensions.client.ui.machine

import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.client.ui.base.BdInventoryScreen
import com.wintercogs.beyonddimensions.client.ui.base.tr
import com.wintercogs.beyonddimensions.client.ui.component.*
import com.wintercogs.beyonddimensions.common.init.BDBlocks
import com.wintercogs.beyonddimensions.common.menu.NetFurnaceMenu
import dev.compixel.forge.item.ItemIcon
import dev.compixel.forge.slots.ComposeMenuSlots
import dev.compixel.host.gameState
import dev.compixel.ui.ore.display.OreText
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreTheme
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack

private const val COLUMN_GAP = 4
private const val FURNACE_WINDOW_WIDTH = MACHINE_SLOT_WINDOW_WIDTH + 2 * (SLOT_PITCH + COLUMN_GAP)
private const val LANES_WIDTH = 9 * SLOT_PITCH
private const val CONDUIT_GAP = 2
private const val LABEL_HEIGHT = 11
private const val CLOCK_MILLIS = 2000

/** 网络熔炉（也用于高炉与烟熏炉）：九列熔炼位、两侧输入与燃料标记、返还容器与燃料储备，以及玩家背包 */
class FurnaceScreen(menu: NetFurnaceMenu, inventory: Inventory, title: Component) :
    BdInventoryScreen<NetFurnaceMenu>(menu, title) {
    private val icon = ItemIcon.snapshot(ItemStack(menu.be?.blockState?.block ?: BDBlocks.NET_FURNACE_BLOCK.get()))
    private val slotIds = FurnaceSlots(menu)
    private val playerSlots = menu.playerSlotIds()
    private val text = FurnaceText(title.string)
    private val settingsCache = MachineSettingsCache(machineSidesView(menu.be))

    @Composable
    override fun Content(slots: ComposeMenuSlots<NetFurnaceMenu>) {
        BdMachineWindow(
            title = text.title,
            icon = icon,
            pages = pages,
            modifier = slots.areaModifier(),
            width = FURNACE_WINDOW_WIDTH.dp,
            settingsLabel = text.settings,
            settingsContent = { shown ->
                val settings by gameState { settingsCache.rows(container.machineSettings().snapshot()) }
                if (settings.firstOrNull()?.section == null) BdSettingsHeading(text.settings)
                BdMachineSettings(settings, shown) { pick ->
                    gameThread.post { container.requestSetting(pick.setting, pick.value) }
                }
            },
        ) {
            val lanes by gameState { container.lanes() }
            FurnaceBody(lanes, slotIds, playerSlots, text, slots)
        }
    }
}

private fun fraction(value: Int, total: Int) = if (total > 0) (value.toFloat() / total).coerceIn(0f, 1f) else 0f

private class FurnaceSlots(menu: NetFurnaceMenu) {
    val inputFilters: List<Int> = menu.inputFilterSlotIds()
    val fuelFilters: List<Int> = menu.fuelFilterSlotIds()
    val inputs: List<Int> = menu.inputStorageSlotIds()
    val outputs: List<Int> = menu.outputStorageSlotIds()
    val fuelReturn: Int = menu.fuelReturnSlotIds().single()
    val fuelStorage: Int = menu.fuelStorageSlotIds().single()
}

private class FurnaceText(val title: String) {
    val settings = tr("ui.beyonddimensions.machine.settings")
    val inventory = tr("ui.beyonddimensions.inventory")
    val input = tr("ui.beyonddimensions.furnace.input")
    val fuel = tr("ui.beyonddimensions.furnace.fuel")
    val smelting = tr("ui.beyonddimensions.furnace.smelting")
}

@Composable
private fun FurnaceBody(
    lanes: List<NetFurnaceMenu.Lane>,
    ids: FurnaceSlots,
    playerSlots: List<Int>,
    text: FurnaceText,
    slots: ComposeMenuSlots<NetFurnaceMenu>,
) {
    val clock = if (lanes.any { it.cooking() > 0 || it.burning() > 0 }) rememberFurnaceClock() else null
    Row {
        FlagColumn(text.input, ids.inputFilters, ids.fuelReturn, slots)
        Spacer(Modifier.width(COLUMN_GAP.dp))
        Column(Modifier.width(LANES_WIDTH.dp)) {
            BdSectionLabel(text.smelting, Modifier.height(LABEL_HEIGHT.dp))
            Spacer(Modifier.height(3.dp))
            BdSlotGrid(slots, ids.inputs, 9)
            Spacer(Modifier.height(CONDUIT_GAP.dp))
            LaneGlyphs(lanes) { lane, _ -> BdCookConduit(fraction(lane.cooking(), lane.cookingTotal()), clock) }
            Spacer(Modifier.height(CONDUIT_GAP.dp))
            BdSlotGrid(slots, ids.outputs, 9)
            LaneGlyphs(lanes) { lane, index ->
                BdFurnaceFlames(fraction(lane.burning(), lane.burningTotal()), index, clock)
            }
            Spacer(Modifier.height(6.dp))
            BdSectionLabel(text.inventory, Modifier.height(LABEL_HEIGHT.dp))
            Spacer(Modifier.height(3.dp))
            BdPlayerInventory(slots, playerSlots)
        }
        Spacer(Modifier.width(COLUMN_GAP.dp))
        FlagColumn(text.fuel, ids.fuelFilters, ids.fuelStorage, slots)
    }
}

@Composable
private fun FlagColumn(label: String, flags: List<Int>, last: Int, slots: ComposeMenuSlots<NetFurnaceMenu>) {
    val lanesHeight =
        LABEL_HEIGHT + 3 + SLOT_PITCH + CONDUIT_GAP + FURNACE_GLYPH_HEIGHT + CONDUIT_GAP + SLOT_PITCH +
                FURNACE_GLYPH_HEIGHT + 6 + LABEL_HEIGHT + 3 + (3 * SLOT_PITCH + 3 + SLOT_PITCH)
    val gap = (lanesHeight - (LABEL_HEIGHT + 3 + 8 * SLOT_PITCH + SLOT_PITCH)).coerceAtLeast(3)
    Column {
        Box(Modifier.width(SLOT_PITCH.dp).height(LABEL_HEIGHT.dp), contentAlignment = Alignment.Center) {
            OreText(
                label,
                Modifier.wrapContentWidth(unbounded = true),
                color = OreTheme.colors[OreColors.mutedText],
                style = OreTheme.typography.label,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(3.dp))
        BdSlotGrid(slots, flags, 1)
        Spacer(Modifier.height(gap.dp))
        BdSlot(slots, last)
    }
}

@Composable
private fun LaneGlyphs(lanes: List<NetFurnaceMenu.Lane>, glyph: @Composable (NetFurnaceMenu.Lane, Int) -> Unit) {
    Row {
        lanes.forEachIndexed { index, lane ->
            Box(Modifier.size(SLOT_PITCH.dp, FURNACE_GLYPH_HEIGHT.dp), contentAlignment = Alignment.Center) {
                glyph(lane, index)
            }
        }
    }
}

@Composable
private fun rememberFurnaceClock(): State<Float> =
    rememberInfiniteTransition(label = "furnace")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(CLOCK_MILLIS, easing = LinearEasing)), label = "clock")
