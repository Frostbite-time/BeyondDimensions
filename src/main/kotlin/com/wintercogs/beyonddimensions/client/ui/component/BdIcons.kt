package com.wintercogs.beyonddimensions.client.ui.component

/**
 * 超越维度专属的 SVG 图标资源路径（存放于 `assets/beyonddimensions/icons/16/`），
 * 直接通过 `OreIcon(BdIcons.Storage)` 加载并支持资源包热重载覆写；
 * 通用图标优先直接使用 CompixelUI 内置的 `OreGlyph`。
 */
object BdIcons {
    const val Storage = "beyonddimensions:icons/16/storage.svg"
    const val Workbench = "beyonddimensions:icons/16/workbench.svg"
    const val SwitchNetwork = "beyonddimensions:icons/16/switch_network.svg"
    const val Palette = "beyonddimensions:icons/16/palette.svg"
}
