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
import com.wintercogs.beyonddimensions.common.init.BDItems
import com.wintercogs.beyonddimensions.common.menu.NetFeederMenu
import dev.compixel.forge.item.ItemIcon
import dev.compixel.forge.slots.ComposeMenuSlots
import dev.compixel.host.gameState
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack

/** 网络喂食器：可喂的食物与玩家背包；设置页是总开关与喂食方式 */
class FeederScreen(menu: NetFeederMenu, inventory: Inventory, title: Component) :
    BdInventoryScreen<NetFeederMenu>(menu, title) {
    private val icon = ItemIcon.snapshot(ItemStack(BDItems.NET_FEEDER_ITEM.get()))
    private val foodSlots = menu.flagSlotIds()
    private val playerSlots = menu.playerSlotIds()
    private val text = FeederText(title.string)
    private val settingsCache = MachineSettingsCache()

    @Composable
    override fun Content(slots: ComposeMenuSlots<NetFeederMenu>) {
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
            BdSlotSection(text.foods, foodSlots, slots)
            Spacer(Modifier.height(6.dp))
            BdInventorySection(text.inventory, playerSlots, slots)
        }
    }
}

private class FeederText(val title: String) {
    val settings = tr("ui.beyonddimensions.machine.settings")
    val inventory = tr("ui.beyonddimensions.inventory")
    val foods = tr("ui.beyonddimensions.feeder.foods")
}
