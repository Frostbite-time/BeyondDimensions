package com.wintercogs.beyonddimensions.client.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import dev.compixel.ui.UiDesign
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreSounds
import dev.compixel.ui.ore.theme.OreTheme
import dev.compixel.ui.theme.ColorSchemeOwner
import dev.compixel.ui.theme.ColorValues
import dev.compixel.ui.theme.SoundSchemeOwner
import dev.compixel.ui.theme.colors
import dev.compixel.ui.theme.sounds

/**
 * 超越维度的界面设计：基于 Ore UI 配色与音效体系，以 `beyonddimensions` 命名空间持有独立配色列表
 * （包含 Ore 深浅两套内置配色与 BD 机壳配色），并向颜色编辑器提供 BD 实时预览。
 */
object BdDesign : UiDesign {
    override val colorOwner = ColorSchemeOwner("beyonddimensions", OreColors)
    override val soundOwner = SoundSchemeOwner("beyonddimensions", OreSounds)

    @Composable
    override fun Decorate(content: @Composable () -> Unit) {
        OreTheme(colors = colorOwner.colors(), sounds = soundOwner.sounds(), content = content)
    }

    override fun preview(): @Composable () -> Unit {
        val preview = BdPreviewContent()
        return { BdPreview(preview) }
    }
}

/** 从当前 Ore 配色自动推导的 BD 领域语义色（面配置、熔炉导管与火焰），自适应所有深浅与自定义配色 */
object BdPalette {
    fun sideInput(colors: ColorValues): Color = colors[OreColors.danger]

    fun sideOutput(colors: ColorValues): Color = colors[OreColors.info]

    fun sideBoth(colors: ColorValues): Color {
        val mixed = lerp(colors[OreColors.danger], colors[OreColors.info], 0.52f)
        return if (colors[OreColors.panel].luminance() < 0.25f) lerp(mixed, Color.White, 0.26f)
        else lerp(mixed, Color(0xFF8C46B8), 0.35f)
    }

    fun conduitStart(colors: ColorValues): Color = colors[OreColors.indicator]

    fun conduitEnd(colors: ColorValues): Color = colors[OreColors.primary]

    fun flameOuter(colors: ColorValues): Color = lerp(colors[OreColors.danger], colors[OreColors.warning], 0.42f)

    fun flameMiddle(colors: ColorValues): Color = colors[OreColors.warning]

    fun flameCore(colors: ColorValues): Color = lerp(colors[OreColors.warning], Color.White, 0.52f)
}
