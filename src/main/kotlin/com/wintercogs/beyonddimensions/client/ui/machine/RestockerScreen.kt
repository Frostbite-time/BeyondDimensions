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
import com.wintercogs.beyonddimensions.common.menu.NetRestockerMenu
import dev.compixel.forge.item.ItemIcon
import dev.compixel.forge.slots.ComposeMenuSlots
import dev.compixel.host.gameState
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack

/** 网络补货器：补货模板与玩家背包；设置页是总开关、模糊匹配与回收多余物品 */
class RestockerScreen(menu: NetRestockerMenu, inventory: Inventory, title: Component) :
    BdInventoryScreen<NetRestockerMenu>(menu, title) {
    override val minFitHeightDp: Int = 260
    private val icon = ItemIcon.snapshot(ItemStack(BDItems.NET_RESTOCKER_ITEM.get()))
    private val templates = menu.flagSlotIds()
    private val inventoryTemplates = templates.subList(9, 36) + templates.subList(0, 9)
    private val equipmentTemplates = templates.drop(36)
    private val playerSlots = menu.playerSlotIds()
    private val text = RestockerText(title.string)
    private val settingsCache = MachineSettingsCache()

    @Composable
    override fun Content(slots: ComposeMenuSlots<NetRestockerMenu>) {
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
            BdInventorySection(text.templates, inventoryTemplates, slots)
            Spacer(Modifier.height(6.dp))
            BdSlotSection(text.equipment, equipmentTemplates, slots)
            Spacer(Modifier.height(6.dp))
            BdInventorySection(text.inventory, playerSlots, slots)
        }
    }
}

private class RestockerText(val title: String) {
    val settings = tr("ui.beyonddimensions.machine.settings")
    val inventory = tr("ui.beyonddimensions.inventory")
    val templates = tr("ui.beyonddimensions.restocker.templates")
    val equipment = tr("ui.beyonddimensions.restocker.equipment")
}
