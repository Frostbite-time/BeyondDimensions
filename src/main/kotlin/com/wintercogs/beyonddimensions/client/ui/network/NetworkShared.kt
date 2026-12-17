package com.wintercogs.beyonddimensions.client.ui.network

import androidx.compose.runtime.Composable
import com.wintercogs.beyonddimensions.api.dimensionnet.NetPermissionlevel
import com.wintercogs.beyonddimensions.client.ui.base.tr
import dev.compixel.ui.ore.display.OreBadge
import dev.compixel.ui.ore.display.OreTone

internal const val NETWORK_LIST_MIN_HEIGHT = 104

internal fun roleLabel(role: NetPermissionlevel) = tr("ui.beyonddimensions.network.role.${role.name.lowercase()}")

@Composable
internal fun RoleBadge(role: NetPermissionlevel, label: String) {
    val tone =
        when (role) {
            NetPermissionlevel.Owner -> OreTone.Primary
            NetPermissionlevel.Manager -> OreTone.Info
            NetPermissionlevel.Member -> OreTone.Neutral
        }
    OreBadge(label, tone = tone)
}
