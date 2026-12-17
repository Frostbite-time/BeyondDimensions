package com.wintercogs.beyonddimensions.client.ui.machine

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.client.ui.base.BdInventoryScreen
import com.wintercogs.beyonddimensions.client.ui.base.tr
import com.wintercogs.beyonddimensions.client.ui.component.*
import com.wintercogs.beyonddimensions.common.init.BDBlocks
import com.wintercogs.beyonddimensions.common.menu.NetHopperMenu
import dev.compixel.forge.item.ItemIcon
import dev.compixel.forge.slots.ComposeMenuSlots
import dev.compixel.host.gameState
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack

/** 网络漏斗：主页面是过滤槽与玩家背包；设置页分为收集与过滤两组 */
class HopperScreen(menu: NetHopperMenu, inventory: Inventory, title: Component) :
    BdInventoryScreen<NetHopperMenu>(menu, title) {
    private val icon = ItemIcon.snapshot(ItemStack(BDBlocks.NET_HOPPER_BLOCK.get()))
    private val filterSlots = menu.flagSlotIds()
    private val playerSlots = menu.playerSlotIds()
    private val text = HopperText(title.string)
    private val settingsCache = MachineSettingsCache()

    @Composable
    override fun Content(slots: ComposeMenuSlots<NetHopperMenu>) {
        BdMachineWindow(
            title = text.title,
            icon = icon,
            pages = pages,
            modifier = slots.areaModifier(),
            settingsLabel = text.settings,
            settingsContent = { shown ->
                val settings by gameState { settingsCache.rows(container.machineSettings().snapshot()) }
                BdMachineSettings(settings, shown) { pick ->
                    gameThread.post { container.requestSetting(pick.setting, pick.value) }
                }
            },
        ) {
            BdSlotSection(text.filters, filterSlots, slots)
            Spacer(Modifier.height(6.dp))
            BdInventorySection(text.inventory, playerSlots, slots)
        }
    }
}

private class HopperText(val title: String) {
    val settings = tr("ui.beyonddimensions.machine.settings")
    val inventory = tr("ui.beyonddimensions.inventory")
    val filters = tr("ui.beyonddimensions.machine.filter_slots")
}
