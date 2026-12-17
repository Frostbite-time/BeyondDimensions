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

    const val SortName = "beyonddimensions:icons/16/sort_name.svg"
    const val SortQuantity = "beyonddimensions:icons/16/sort_quantity.svg"
    const val SortMod = "beyonddimensions:icons/16/sort_mod.svg"
    const val SortCreativeTab = "beyonddimensions:icons/16/sort_creative_tab.svg"
    const val SortMaxStack = "beyonddimensions:icons/16/sort_max_stack.svg"
    const val SortInsertedTime = "beyonddimensions:icons/16/sort_inserted_time.svg"
    const val SortModifiedTime = "beyonddimensions:icons/16/sort_modified_time.svg"
    const val SortAsc = "beyonddimensions:icons/16/sort_asc.svg"
    const val SortDesc = "beyonddimensions:icons/16/sort_desc.svg"
}
