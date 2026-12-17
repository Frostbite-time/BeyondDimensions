package com.wintercogs.beyonddimensions.client.ui.machine

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.api.registry.BDRegistries
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey
import com.wintercogs.beyonddimensions.client.ui.base.BdInventoryScreen
import com.wintercogs.beyonddimensions.client.ui.base.tr
import com.wintercogs.beyonddimensions.client.ui.component.*
import com.wintercogs.beyonddimensions.common.init.BDBlocks
import com.wintercogs.beyonddimensions.common.init.BDMachineSettings
import com.wintercogs.beyonddimensions.common.menu.NetStockEmitterMenu
import com.wintercogs.beyonddimensions.common.menu.widget.slot.AbstractStackTypedSlot
import dev.compixel.forge.item.ItemIcon
import dev.compixel.forge.slots.ComposeMenuSlots
import dev.compixel.host.gameState
import dev.compixel.ui.ore.display.OreBadge
import dev.compixel.ui.ore.display.OreText
import dev.compixel.ui.ore.display.OreTone
import dev.compixel.ui.ore.input.OreLongField
import dev.compixel.ui.ore.layout.OreSurface
import dev.compixel.ui.ore.layout.OreSurfaceStyle
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreTheme
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack

/** 存量发信器：标记要监测的资源，设定发信条件与阈值，下面是玩家背包；设置页是模糊匹配 */
class StockEmitterScreen(menu: NetStockEmitterMenu, inventory: Inventory, title: Component) :
    BdInventoryScreen<NetStockEmitterMenu>(menu, title) {
    private val icon = ItemIcon.snapshot(ItemStack(BDBlocks.NET_STOCK_EMITTER.get()))
    private val markSlot = menu.flagSlotIds().single()
    private val playerSlots = menu.playerSlotIds()
    private val text = StockEmitterText(title.string)
    private val emitSetting = BDRegistries.MACHINE_SETTINGS.get().getKey(BDMachineSettings.EMIT.get())
    private val editable = !inventory.player.isSpectator
    private val settingsCache = MachineSettingsCache()

    private fun readMark(): String? {
        val key = (container.getSlot(markSlot) as AbstractStackTypedSlot).stack.key()
        return when {
            key.isEmpty -> null
            key is ItemStackKey -> key.readOnlyStack.hoverName.string
            else -> key.render.getDisplayName(key).string
        }
    }

    @Composable
    override fun Content(slots: ComposeMenuSlots<NetStockEmitterMenu>) {
        val colors = OreTheme.colors
        BdMachineWindow(
            title = text.title,
            icon = icon,
            pages = pages,
            modifier = slots.areaModifier(),
            settingsLabel = text.settings,
            settingsContent = { shown ->
                val settings by gameState {
                    settingsCache.rows(container.machineSettings().snapshot()).filter { it.setting != emitSetting }
                }
                if (settings.firstOrNull()?.section == null) BdSettingsHeading(text.settings)
                BdMachineSettings(settings, shown) { pick ->
                    gameThread.post { container.requestSetting(pick.setting, pick.value) }
                }
            },
        ) { shown ->
            val mark by gameState { readMark() }
            val amount by gameState { container.amount() }
            val threshold by gameState { container.threshold() }
            val emitting by gameState { container.emitting() }
            val condition by gameState {
                settingsCache.rows(container.machineSettings().snapshot()).firstOrNull { it.setting == emitSetting }
            }

            BdSectionLabel(
                title = text.watched,
                trailing = {
                    OreBadge(
                        text = if (emitting) text.on else text.off,
                        tone = if (emitting) OreTone.Success else OreTone.Neutral,
                    )
                },
            )
            Spacer(Modifier.height(3.dp))
            OreSurface(Modifier.fillMaxWidth(), style = OreSurfaceStyle.Recessed) {
                Row(
                    Modifier.fillMaxWidth().padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BdSlot(slots, markSlot)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        OreText(
                            mark ?: text.unmarked,
                            color = colors[if (mark != null) OreColors.text else OreColors.disabledText],
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        OreText(
                            tr("ui.beyonddimensions.emitter.amount", formatExact(amount)),
                            color = colors[OreColors.mutedText],
                            style = OreTheme.typography.caption,
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            condition?.let {
                BdMachineSettings(listOf(it), shown) { pick ->
                    gameThread.post { container.requestSetting(pick.setting, pick.value) }
                }
            }
            Spacer(Modifier.height(4.dp))
            BdSettingRow(text.threshold) {
                OreLongField(
                    value = threshold,
                    onValueChange = { value -> gameThread.post { container.requestThreshold(value) } },
                    modifier = Modifier.width(78.dp),
                    range = 0L..Long.MAX_VALUE,
                    enabled = editable,
                )
            }
            Spacer(Modifier.height(6.dp))
            BdInventorySection(text.inventory, playerSlots, slots)
        }
    }
}

private class StockEmitterText(val title: String) {
    val settings = tr("ui.beyonddimensions.machine.settings")
    val inventory = tr("ui.beyonddimensions.inventory")
    val watched = tr("ui.beyonddimensions.emitter.watched")
    val unmarked = tr("ui.beyonddimensions.emitter.unmarked")
    val on = tr("ui.beyonddimensions.emitter.on")
    val off = tr("ui.beyonddimensions.emitter.off")
    val threshold = tr("ui.beyonddimensions.emitter.threshold")
}
