package com.wintercogs.beyonddimensions.client.ui.machine

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.client.ui.base.BdInventoryScreen
import com.wintercogs.beyonddimensions.client.ui.base.tr
import com.wintercogs.beyonddimensions.client.ui.component.*
import com.wintercogs.beyonddimensions.common.init.BDItems
import com.wintercogs.beyonddimensions.common.item.XpExchangeSettings
import com.wintercogs.beyonddimensions.common.menu.XpExchangeMenu
import dev.compixel.forge.item.ItemIcon
import dev.compixel.forge.slots.ComposeMenuSlots
import dev.compixel.host.gameState
import dev.compixel.ui.ore.display.OreCallout
import dev.compixel.ui.ore.display.OreText
import dev.compixel.ui.ore.display.OreTone
import dev.compixel.ui.ore.input.OreIntField
import dev.compixel.ui.ore.selection.OreSwitch
import dev.compixel.ui.ore.theme.OreTheme
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack

private val TARGET_RANGE = 0..XpExchangeSettings.MAX_TARGET_LEVEL

/** 经验棒：目标等级与维持等级开关、提示卡片与玩家背包（单页无多余导航条） */
class XpExchangeScreen(menu: XpExchangeMenu, inventory: Inventory, title: Component) :
    BdInventoryScreen<XpExchangeMenu>(menu, title) {
    private val icon = ItemIcon.snapshot(ItemStack(BDItems.XP_EXCHANGE_ITEM.get()))
    private val playerSlots = menu.playerSlotIds()
    private val text = XpExchangeText(title.string)

    @Composable
    override fun Content(slots: ComposeMenuSlots<XpExchangeMenu>) {
        BdMachineWindow(
            title = text.title,
            icon = icon,
            pages = pages,
            modifier = slots.areaModifier(),
        ) {
            val target by gameState { container.target() }
            val targetEditable by gameState { container.targetEditable() }
            val keep by gameState { container.keep() }
            val keepEditable by gameState { container.keepEditable() }
            BdSectionLabel(text.level)
            Spacer(Modifier.height(4.dp))
            BdSettingRow(text.target, text.targetHint) {
                OreIntField(
                    value = target,
                    onValueChange = { level -> gameThread.post { container.requestTarget(level) } },
                    modifier = Modifier.width(68.dp),
                    range = TARGET_RANGE,
                    enabled = targetEditable,
                )
            }
            Spacer(Modifier.height(4.dp))
            BdSettingRow(text.keep, text.keepHint) {
                OreSwitch(
                    checked = keep,
                    onCheckedChange = { enabled -> gameThread.post { container.requestKeep(enabled) } },
                    enabled = keepEditable,
                )
            }
            Spacer(Modifier.height(6.dp))
            OreCallout(tone = OreTone.Info) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    for (line in text.usageLines) {
                        OreText(line, style = OreTheme.typography.caption)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            BdInventorySection(text.inventory, playerSlots, slots)
        }
    }
}

private class XpExchangeText(val title: String) {
    val inventory = tr("ui.beyonddimensions.inventory")
    val level = tr("ui.beyonddimensions.xp.level")
    val usageLines = tr("tooltip.beyonddimensions.item.xp_exchange").split('\n')
    val keep = tr("ui.beyonddimensions.xp.keep")
    val keepHint = tr("ui.beyonddimensions.xp.keep.hint")
    val target = tr("ui.beyonddimensions.xp.target")
    val targetHint = tr("ui.beyonddimensions.xp.target.hint", XpExchangeSettings.MAX_TARGET_LEVEL)
}
