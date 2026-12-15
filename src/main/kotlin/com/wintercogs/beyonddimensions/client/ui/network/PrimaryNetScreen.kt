@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.wintercogs.beyonddimensions.client.ui.network

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet
import com.wintercogs.beyonddimensions.api.dimensionnet.NetPermissionlevel
import com.wintercogs.beyonddimensions.api.dimensionnet.PrimaryNetOption
import com.wintercogs.beyonddimensions.api.dimensionnet.PrimaryNetSwitchAction
import com.wintercogs.beyonddimensions.client.gui.NetMenuType
import com.wintercogs.beyonddimensions.client.ui.base.BdMenuScreen
import com.wintercogs.beyonddimensions.client.ui.base.tr
import com.wintercogs.beyonddimensions.client.ui.component.*
import com.wintercogs.beyonddimensions.common.init.BDBlocks
import com.wintercogs.beyonddimensions.common.menu.PrimaryNetSwitcherMenu
import com.wintercogs.beyonddimensions.network.packet.c2s.OpenNetGuiPacket
import com.wintercogs.beyonddimensions.network.packet.c2s.PrimaryNetSwitchActionPacket
import com.wintercogs.beyonddimensions.network.packet.c2s.RenameNetPacket
import com.wintercogs.beyonddimensions.util.UIDataHelper
import dev.compixel.forge.item.ItemIcon
import dev.compixel.host.gameState
import dev.compixel.ui.ore.button.OreButton
import dev.compixel.ui.ore.button.OreButtonStyle
import dev.compixel.ui.ore.button.OreIconButton
import dev.compixel.ui.ore.display.OreBadge
import dev.compixel.ui.ore.display.OreGlyph
import dev.compixel.ui.ore.display.OreIcon
import dev.compixel.ui.ore.display.OreText
import dev.compixel.ui.ore.display.OreTone
import dev.compixel.ui.ore.input.OreTextField
import dev.compixel.ui.ore.layout.OreSurface
import dev.compixel.ui.ore.layout.OreSurfaceStyle
import dev.compixel.ui.ore.navigation.OreListItem
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreTheme
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.network.PacketDistributor

private fun PrimaryNetOption.displayName(): String = DimensionsNet.getNetworkName(netId(), customName()).string

/** 主网络切换：搜索、选择与重命名可用网络，并一键打开主网络终端 */
class PrimaryNetScreen(menu: PrimaryNetSwitcherMenu, inventory: Inventory, title: Component) :
    BdMenuScreen<PrimaryNetSwitcherMenu>(menu, title) {
    private val text = PrimaryNetText(title.string)

    private fun selectNet(id: Int) =
        PacketDistributor.sendToServer(PrimaryNetSwitchActionPacket(PrimaryNetSwitchAction.SET_EXPLICIT, id))

    private fun renameNet(id: Int, name: String) = PacketDistributor.sendToServer(RenameNetPacket(id, name))

    private fun clearPrimary() =
        PacketDistributor.sendToServer(
            PrimaryNetSwitchActionPacket(PrimaryNetSwitchAction.CLEAR_PRIMARY, DimensionsNet.NO_PRIMARY_NET_ID)
        )

    private fun openTerminal() {
        UIDataHelper.isTransfer = true
        PacketDistributor.sendToServer(OpenNetGuiPacket(container.player.stringUUID, NetMenuType.NET_MENU))
    }

    @Composable
    override fun Content() {
        val primary by gameState { container.currentPrimaryNetId }
        val options by gameState { container.options }
        val colors = OreTheme.colors
        var query by remember { mutableStateOf("") }
        var renaming by remember { mutableStateOf<Int?>(null) }
        val current = options.find { it.netId() == primary }
        val windowWidth = (if (pages.isEmpty) 244 else 244 + MACHINE_RAIL_CHROME_WIDTH).dp

        BdMachineWindow(
            title = text.title,
            icon = text.icon,
            pages = pages,
            tag = current?.let { "#%04d".format(it.netId()) },
            width = windowWidth,
        ) {
            OreTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = text.search,
                leadingIcon = { OreIcon(OreGlyph.MagnifyingGlass) },
                trailingIcon =
                    if (query.isNotEmpty()) {
                        {
                            Box(
                                Modifier.size(10.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        role = Role.Button,
                                    ) {
                                        query = ""
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                OreIcon(
                                    OreGlyph.Cross,
                                    Modifier.size(7.dp),
                                    color = colors[OreColors.mutedText],
                                    shadowColor = Color.Transparent,
                                )
                            }
                        }
                    } else null,
                modifier =
                    Modifier.fillMaxWidth().onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { event ->
                        if (event.buttons.isSecondaryPressed && event.changes.none { it.isConsumed }) {
                            if (query.isNotEmpty()) query = ""
                            event.changes.forEach { it.consume() }
                        }
                    },
            )
            Spacer(Modifier.height(5.dp))
            BdSectionLabel(
                title = text.networks,
                trailing = { OreBadge(options.size.toString(), tone = OreTone.Neutral) },
            )
            Spacer(Modifier.height(3.dp))
            val shown =
                remember(options, query) {
                    val needle = query.trim().removePrefix("#")
                    options.filter {
                        query.isBlank() ||
                            it.displayName().contains(query, ignoreCase = true) ||
                            it.netId().toString().contains(needle)
                    }
                }
            OreSurface(Modifier.fillMaxWidth(), style = OreSurfaceStyle.Recessed) {
                if (shown.isEmpty()) {
                    Box(
                        Modifier.fillMaxWidth().height(NETWORK_LIST_MIN_HEIGHT.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        OreText(text.empty, color = colors[OreColors.mutedText], style = OreTheme.typography.caption)
                    }
                } else {
                    BdScrollColumn(Modifier.padding(2.dp).heightIn(min = NETWORK_LIST_MIN_HEIGHT.dp, max = 168.dp)) {
                        shown.forEachIndexed { index, option ->
                            NetworkRow(
                                option = option,
                                selected = option.netId() == primary,
                                striped = index % 2 == 1,
                                renaming = renaming == option.netId(),
                                text = text,
                                onSelect = { gameThread.post { selectNet(option.netId()) } },
                                onRename = { renaming = option.netId() },
                                onCommit = { name ->
                                    renaming = null
                                    if (name != null) gameThread.post { renameNet(option.netId(), name) }
                                },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OreText(text.primary, color = colors[OreColors.mutedText], style = OreTheme.typography.caption, maxLines = 1)
                OreText(
                    current?.displayName() ?: text.none,
                    Modifier.weight(1f),
                    color = colors[OreColors.text],
                    style = OreTheme.typography.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                OreButton(
                    text = text.clear,
                    onClick = { gameThread.post { clearPrimary() } },
                    enabled = current != null,
                    style = OreButtonStyle.InlineTonal,
                )
                OreButton(
                    text = text.open,
                    onClick = { gameThread.post { openTerminal() } },
                    enabled = current != null,
                    style = OreButtonStyle.InlinePrimary,
                )
            }
        }
    }
}

private class PrimaryNetText(val title: String) {
    val icon = ItemIcon.snapshot(ItemStack(BDBlocks.NET_CONTROL.get()))
    val networks = tr("ui.beyonddimensions.primary.networks")
    val search = tr("ui.beyonddimensions.primary.search")
    val primary = tr("ui.beyonddimensions.primary.current")
    val none = tr("ui.beyonddimensions.primary.none")
    val empty = tr("ui.beyonddimensions.primary.empty")
    val rename = tr("ui.beyonddimensions.primary.rename")
    val clear = tr("ui.beyonddimensions.primary.clear")
    val open = tr("ui.beyonddimensions.primary.open")
    val roles = NetPermissionlevel.entries.associateWith(::roleLabel)
}

@Composable
private fun NetworkRow(
    option: PrimaryNetOption,
    selected: Boolean,
    striped: Boolean,
    renaming: Boolean,
    text: PrimaryNetText,
    onSelect: () -> Unit,
    onRename: () -> Unit,
    onCommit: (String?) -> Unit,
) {
    val colors = OreTheme.colors
    val name = option.displayName()
    OreListItem(
        selected = selected,
        onClick = if (!selected && !renaming) onSelect else null,
        modifier = Modifier.fillMaxWidth(),
        striped = striped,
    ) {
        if (renaming) {
            RenameField(name, onCommit)
        } else {
            OreText(
                name,
                Modifier.weight(1f),
                color = colors[OreColors.text],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            OreText(
                "#%04d".format(option.netId()),
                color = colors[OreColors.mutedText],
                style = OreTheme.typography.mono,
                maxLines = 1,
            )
            RoleBadge(option.permission(), text.roles.getValue(option.permission()))
            if (option.permission() != NetPermissionlevel.Member) {
                OreIconButton(
                    contentDescription = text.rename,
                    onClick = onRename,
                    modifier = Modifier.size(14.dp),
                    style = OreButtonStyle.Ghost,
                ) {
                    OreIcon(OreGlyph.Pencil, Modifier.size(8.dp))
                }
            }
        }
    }
}

@Composable
private fun RowScope.RenameField(initial: String, onCommit: (String?) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    OreTextField(
        value = value,
        onValueChange = { value = it.take(DimensionsNet.MAX_NETWORK_NAME_LENGTH) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onCommit(value) }),
        modifier = Modifier.weight(1f),
    )
    OreIconButton(
        contentDescription = "",
        onClick = { onCommit(value) },
        style = OreButtonStyle.InlinePrimary,
    ) {
        OreIcon(OreGlyph.Checkmark)
    }
    OreIconButton(
        contentDescription = "",
        onClick = { onCommit(null) },
        style = OreButtonStyle.InlineTonal,
    ) {
        OreIcon(OreGlyph.Cross)
    }
}
