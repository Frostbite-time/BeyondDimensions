package com.wintercogs.beyonddimensions.client.init

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.api.ids.BDConstants
import com.wintercogs.beyonddimensions.api.ui.page.BdPage
import com.wintercogs.beyonddimensions.api.ui.page.BdPageContext
import com.wintercogs.beyonddimensions.api.ui.page.BdPageScope
import com.wintercogs.beyonddimensions.api.ui.page.BdPages
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu
import dev.compixel.ui.ore.display.OreGlyph
import dev.compixel.ui.ore.display.OreIcon
import dev.compixel.ui.ore.display.OreText
import dev.compixel.ui.ore.theme.OreTheme
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.neoforged.fml.loading.FMLEnvironment

/** 临时导航手感测试：与附属注入页共用注册、页签和切页逻辑，不触发菜单动作。 */
internal object DevStoragePages {
    @JvmStatic
    fun register() {
        if (FMLEnvironment.production) return
        listOf(OreGlyph.Star, OreGlyph.Eye, OreGlyph.Folder).forEachIndexed { index, glyph ->
            BdPages.register<DimensionsNetMenu>(
                ResourceLocation.fromNamespaceAndPath(BDConstants.MODID, "dev/storage_tab_${index + 1}"),
                TestPage("测试 ${index + 1}", glyph),
            )
        }
    }

    private class TestPage(val label: String, val glyph: OreGlyph) : BdPage<DimensionsNetMenu> {
        override fun title(context: BdPageContext<DimensionsNetMenu>): Component = Component.literal(label)

        @Composable
        override fun Icon() = OreIcon(glyph)

        @Composable
        override fun ColumnScope.Content(context: BdPageContext<DimensionsNetMenu>, scope: BdPageScope) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon()
                OreText(label, style = OreTheme.typography.title)
            }
        }
    }
}
