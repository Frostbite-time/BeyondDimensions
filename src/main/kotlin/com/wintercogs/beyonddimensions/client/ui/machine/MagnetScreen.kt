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
import com.wintercogs.beyonddimensions.common.init.BDMachineSettings
import com.wintercogs.beyonddimensions.common.item.NetMagnetItem
import com.wintercogs.beyonddimensions.common.machine.setting.PickupTarget
import com.wintercogs.beyonddimensions.common.menu.NetMagnetMenu
import dev.compixel.forge.item.ItemIcon
import dev.compixel.forge.slots.ComposeMenuSlots
import dev.compixel.host.gameState
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack

/** 网络磁铁：过滤槽、例外槽与玩家背包；设置页的分组由机器类型声明 */
class MagnetScreen(menu: NetMagnetMenu, inventory: Inventory, title: Component) :
    BdInventoryScreen<NetMagnetMenu>(menu, title) {
    override val minFitHeightDp: Int = 264
    private val icon = ItemIcon.snapshot(ItemStack(BDItems.NET_MAGNET_ITEM.get()))
    private val filterSlots = menu.flagSlotIds().take(NetMagnetItem.FILTER_SLOTS)
    private val exceptionSlots = menu.flagSlotIds().drop(NetMagnetItem.FILTER_SLOTS)
    private val playerSlots = menu.playerSlotIds()
    private val text = MagnetText(title.string)
    private val settingsCache = MachineSettingsCache()

    private fun readPickupTarget(): PickupTarget {
        val snapshot = container.machineSettings().snapshot()
        return snapshot.machineType()?.entry(BDMachineSettings.PICKUP_TARGET.get())?.valueIn(snapshot.settings())
            ?: PickupTarget.NETWORK_ONLY
    }

    @Composable
    override fun Content(slots: ComposeMenuSlots<NetMagnetMenu>) {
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
            val target by gameState { readPickupTarget() }
            BdSlotSection(text.filters, filterSlots, slots)
            Spacer(Modifier.height(6.dp))
            BdSlotSection(
                if (target.prefersNetwork()) text.toInventory else text.toNetwork,
                exceptionSlots,
                slots,
                hint = text.exceptionHints.getValue(target),
            )
            Spacer(Modifier.height(6.dp))
            BdInventorySection(text.inventory, playerSlots, slots)
        }
    }
}

private class MagnetText(val title: String) {
    val settings = tr("ui.beyonddimensions.machine.settings")
    val inventory = tr("ui.beyonddimensions.inventory")
    val filters = tr("ui.beyonddimensions.machine.filter_slots")
    val toInventory = tr("ui.beyonddimensions.magnet.exceptions.inventory")
    val toNetwork = tr("ui.beyonddimensions.magnet.exceptions.network")
    val exceptionHints =
        PickupTarget.entries.associateWith { tr("ui.beyonddimensions.magnet.exceptions.hint.${it.name.lowercase()}") }
}
