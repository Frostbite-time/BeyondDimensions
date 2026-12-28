package com.wintercogs.beyonddimensions.client.ui.network

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.api.dimensionnet.NetControlAction
import com.wintercogs.beyonddimensions.api.dimensionnet.NetPermissionlevel
import com.wintercogs.beyonddimensions.client.ui.base.BdMenuScreen
import com.wintercogs.beyonddimensions.client.ui.base.tr
import com.wintercogs.beyonddimensions.client.ui.component.*
import com.wintercogs.beyonddimensions.common.init.BDBlocks
import com.wintercogs.beyonddimensions.common.init.BDItems
import com.wintercogs.beyonddimensions.common.menu.NetControlMenu
import dev.compixel.forge.item.ItemIcon
import dev.compixel.host.gameState
import dev.compixel.ui.ore.button.OreButton
import dev.compixel.ui.ore.button.OreButtonStyle
import dev.compixel.ui.ore.button.OreIconButton
import dev.compixel.ui.ore.display.*
import dev.compixel.ui.ore.layout.OreSurface
import dev.compixel.ui.ore.layout.OreSurfaceStyle
import dev.compixel.ui.ore.navigation.OreListItem
import dev.compixel.ui.ore.overlay.OreTooltip
import dev.compixel.ui.ore.overlay.OreTooltipMode
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreTheme
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import java.util.*

private const val PANEL_WIDTH = 98

data class MemberView(
    val id: UUID,
    val name: String,
    val role: NetPermissionlevel,
    val actions: Set<NetControlAction>,
    val self: Boolean,
)

/** 网络控制器：无边框斑马纹成员列表 + 右侧权限管理面板 */
class NetControlScreen(menu: NetControlMenu, inventory: Inventory, title: Component) :
    BdMenuScreen<NetControlMenu>(menu, title) {
    private val text = NetControlText(title.string)

    private var members = emptyList<NetControlMenu.Member>()
    private var views = emptyList<MemberView>()

    private fun readMembers(): List<MemberView> {
        val current = container.members()
        if (current !== members) {
            members = current
            val self = Minecraft.getInstance().player?.uuid
            views =
                current
                    .map { member ->
                        val actions = NetControlAction.entries.filter(member::allows).toSet()
                        MemberView(member.id(), member.name(), member.role(), actions, member.id() == self)
                    }
                    .sortedWith(compareByDescending<MemberView> { it.role.ordinal }.thenBy { it.name.lowercase() })
        }
        return views
    }

    @Composable
    override fun Content() {
        val networkId by gameState { container.networkId() }
        val customName by gameState { container.networkName() }
        val members by gameState { readMembers() }
        var chosen by remember { mutableStateOf<UUID?>(null) }

        BdScreenFrame {
            if (members.isNotEmpty()) {
                val selected = members.find { it.id == chosen } ?: members.find { it.self } ?: members.first()
                val windowWidth = (if (pages.isEmpty) 264 else 264 + MACHINE_RAIL_CHROME_WIDTH).dp

                BdMachineWindow(
                    title = if (networkId < 0) text.title else networkHeaderTitle(customName),
                    icon = text.icon,
                    pages = pages,
                    tag = networkHeaderTag(networkId),
                    width = windowWidth,
                    framed = false,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            var aloneHelpFocused by remember { mutableStateOf(false) }
                            val colors = OreTheme.colors
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                OreText(
                                    text.members,
                                    style = OreTheme.typography.label,
                                    color = colors[OreColors.mutedText],
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                OreTooltip(
                                    tooltip = { OreText(text.alone, style = OreTheme.typography.caption) },
                                    maxWidth = 190.dp,
                                    mode = OreTooltipMode.Immediate,
                                ) {
                                    Box(
                                        Modifier.size(14.dp)
                                            .then(
                                                if (aloneHelpFocused) Modifier.border(1.dp, colors[OreColors.focus])
                                                else Modifier
                                            )
                                            .onFocusChanged { aloneHelpFocused = it.isFocused }
                                            .focusable()
                                            .semantics { contentDescription = text.alone },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        OreIcon(
                                            OreGlyph.Help,
                                            Modifier.size(9.dp),
                                            color = colors[OreColors.mutedText],
                                            shadowColor = Color.Transparent,
                                        )
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                OreBadge(members.size.toString(), tone = OreTone.Neutral)
                                Spacer(Modifier.width(3.dp))
                                OreIconButton(
                                    contentDescription = text.refresh,
                                    onClick = { gameThread.post { container.refresh() } },
                                    modifier = Modifier.size(14.dp),
                                    style = OreButtonStyle.Ghost,
                                ) {
                                    OreIcon(OreGlyph.CycleArrows, Modifier.size(8.dp))
                                }
                            }
                            OreSurface(Modifier.fillMaxWidth(), style = OreSurfaceStyle.Recessed) {
                                BdScrollColumn(
                                    Modifier.padding(2.dp).heightIn(min = NETWORK_LIST_MIN_HEIGHT.dp, max = 196.dp)
                                ) {
                                    members.forEachIndexed { index, member ->
                                        MemberRow(
                                            member,
                                            selected = member == selected,
                                            striped = index % 2 == 1,
                                            text = text
                                        ) {
                                            chosen = member.id
                                        }
                                    }
                                }
                            }
                        }
                        MemberPanel(selected, text, Modifier.width(PANEL_WIDTH.dp)) { action ->
                            gameThread.post {
                                container.request(NetControlMenu.Request(selected.id, action, selected.role))
                            }
                        }
                    }
                }
            }
        }
    }
}

private class NetControlText(val title: String) {
    val icon = ItemIcon.snapshot(ItemStack(BDBlocks.NET_CONTROL.get()))
    val members = tr("ui.beyonddimensions.network.members")
    val manage = tr("ui.beyonddimensions.network.manage")
    val refresh = tr("ui.beyonddimensions.network.refresh")
    val roles = NetPermissionlevel.entries.associateWith(::roleLabel)
    val actions =
        NetControlAction.entries.associateWith { tr("ui.beyonddimensions.network.action.${it.name.lowercase()}") }
    val actionHints =
        NetControlAction.entries.associateWith { tr("ui.beyonddimensions.network.action.${it.name.lowercase()}.hint") }
    val leave = tr("ui.beyonddimensions.network.action.leave")
    val leaveHint = tr("ui.beyonddimensions.network.action.leave.hint")
    val you = tr("ui.beyonddimensions.network.you")
    val alone =
        tr(
            "ui.beyonddimensions.network.alone",
            tr(BDItems.NET_MEMBER_INVITER.get().descriptionId),
            tr(BDItems.NET_MANAGER_INVITER.get().descriptionId),
        )
}

@Composable
private fun MemberRow(
    member: MemberView,
    selected: Boolean,
    striped: Boolean,
    text: NetControlText,
    onSelect: () -> Unit,
) {
    val colors = OreTheme.colors
    OreListItem(
        selected = selected,
        onClick = if (!selected) onSelect else null,
        modifier = Modifier.fillMaxWidth(),
        striped = striped,
    ) {
        RoleBadge(member.role, text.roles.getValue(member.role))
        OreText(
            member.name,
            Modifier.weight(1f, fill = false),
            color = colors[OreColors.text],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (member.self) {
            OreText(text.you, color = colors[OreColors.mutedText], style = OreTheme.typography.caption, maxLines = 1)
        }
    }
}

@Composable
private fun MemberPanel(
    member: MemberView,
    text: NetControlText,
    modifier: Modifier,
    onAction: (NetControlAction) -> Unit,
) {
    val colors = OreTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BdSectionLabel(text.manage, Modifier.heightIn(min = 14.dp))
        OreSurface(Modifier.fillMaxWidth(), style = OreSurfaceStyle.Recessed) {
            Column(Modifier.fillMaxWidth().padding(5.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                OreText(member.name, color = colors[OreColors.text], maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    RoleBadge(member.role, text.roles.getValue(member.role))
                    if (member.self) {
                        OreText(
                            text.you,
                            color = colors[OreColors.mutedText],
                            style = OreTheme.typography.caption,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for (action in NetControlAction.entries) {
                val leaving = member.self && action == NetControlAction.RemovePlayer
                val label = if (leaving) text.leave else text.actions.getValue(action)
                val hint = if (leaving) text.leaveHint else text.actionHints.getValue(action)
                val danger = action == NetControlAction.RemovePlayer
                val enabled = action in member.actions
                OreTooltip(hint, Modifier.fillMaxWidth(), mode = OreTooltipMode.Immediate) {
                    OreButton(
                        onClick = { onAction(action) },
                        modifier = Modifier.fillMaxWidth().height(16.dp),
                        enabled = enabled,
                        style = if (danger && enabled) OreButtonStyle.Danger else OreButtonStyle.Outlined,
                        contentPadding = PaddingValues(horizontal = 3.dp),
                    ) {
                        OreText(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
