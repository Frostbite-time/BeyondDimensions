package com.wintercogs.beyonddimensions.client.ui.storage

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.client.ui.base.BdInventoryScreen
import com.wintercogs.beyonddimensions.client.ui.base.tr
import com.wintercogs.beyonddimensions.client.ui.component.*
import com.wintercogs.beyonddimensions.common.block.entity.NetInterfaceBlockEntity
import com.wintercogs.beyonddimensions.common.init.BDBlocks
import com.wintercogs.beyonddimensions.common.menu.NetInterfaceBaseMenu
import dev.compixel.forge.item.ItemIcon
import dev.compixel.forge.slots.ComposeMenuSlots
import dev.compixel.host.gameState
import dev.compixel.ui.ore.inventory.OreSlotGroup
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack

/** 网络接口：每行标记槽下方是对应的缓存槽，标记决定从网络中保持哪些资源 */
class InterfaceScreen(menu: NetInterfaceBaseMenu, inventory: Inventory, title: Component) :
    BdInventoryScreen<NetInterfaceBaseMenu>(menu, title) {
    override val minFitHeightDp: Int = 260
    private val icon = ItemIcon.snapshot(ItemStack(BDBlocks.NET_INTERFACE.get()))
    private val flagRows = menu.flagSlotIds().chunked(9)
    private val storedRows = menu.resourceSlotIds().chunked(9)
    private val playerSlots = menu.playerSlotIds()
    private val text = InterfaceText(title.string)
    private val settingsCache = MachineSettingsCache(machineSidesView(menu.access as? NetInterfaceBlockEntity))

    @Composable
    override fun Content(slots: ComposeMenuSlots<NetInterfaceBaseMenu>) {
        BdMachineWindow(
            title = text.title,
            icon = icon,
            pages = pages,
            modifier = slots.areaModifier(),
            settingsLabel = text.settings,
            settingsContent = { shown ->
                val settings by gameState { settingsCache.rows(container.machineSettings().snapshot()) }
                if (settings.firstOrNull()?.section == null) BdSettingsHeading(text.settings)
                BdMachineSettings(settings, shown) { pick ->
                    gameThread.post { container.requestSetting(pick.setting, pick.value) }
                }
            },
        ) {
            BdSectionLabel(text.slots)
            Spacer(Modifier.height(3.dp))
            for (row in flagRows.indices) {
                OreSlotGroup {
                    Column {
                        BdSlotGrid(slots, flagRows[row], 9, grouped = false)
                        BdSlotGrid(slots, storedRows[row], 9, grouped = false)
                    }
                }
                if (row < flagRows.lastIndex) Spacer(Modifier.height(3.dp))
            }
            Spacer(Modifier.height(6.dp))
            BdInventorySection(text.inventory, playerSlots, slots)
        }
    }
}

private class InterfaceText(val title: String) {
    val settings = tr("ui.beyonddimensions.machine.settings")
    val inventory = tr("ui.beyonddimensions.inventory")
    val slots = tr("ui.beyonddimensions.interface.slots")
}
