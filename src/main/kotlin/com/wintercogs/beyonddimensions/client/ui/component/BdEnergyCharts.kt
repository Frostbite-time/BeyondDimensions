package com.wintercogs.beyonddimensions.client.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import dev.compixel.ui.ore.layout.OreSurface
import dev.compixel.ui.ore.layout.OreSurfaceStyle
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/** 每格宽度：2px 柱子 + 1px 空隙 */
const val ENERGY_BAR_PITCH = 3

/**
 * 存量趋势柱状图：放在无边框凹槽 [OreSurfaceStyle.Recessed] 内，最新柱在右、越旧越淡。
 */
@Composable
fun BdEnergyTrendChart(values: List<Long>, maxBars: Int, modifier: Modifier = Modifier) {
    val colors = OreTheme.colors
    val barBase = colors[OreColors.indicator]
    val capHighlight = colors[OreColors.text]
    OreSurface(modifier, style = OreSurfaceStyle.Recessed) {
        Canvas(Modifier.fillMaxSize().padding(2.dp)) {
            val cell = 1.dp.toPx()
            val columns = (size.width / cell).toInt()
            val rows = (size.height / cell).toInt()
            val high = values.maxOrNull() ?: return@Canvas
            if (high <= 0L || rows <= 0) return@Canvas
            val low = values.min()
            val range = (high - low).toDouble()
            val below = minOf(low.toDouble(), range / 3.0)
            val span = range + below
            values.asReversed().forEachIndexed { age, value ->
                val left = columns - (age + 1) * ENERGY_BAR_PITCH + 1
                if (left < 0) return@forEachIndexed
                val height =
                    if (span <= 0.0) rows
                    else (((value - low).toDouble() + below) / span * rows).roundToInt().coerceIn(1, rows)
                val color = barBase.copy(alpha = (1f - 0.65f * age / maxBars.coerceAtLeast(1)).coerceIn(0.25f, 1f))
                val top = (rows - height) * cell
                val barW = (ENERGY_BAR_PITCH - 1) * cell
                drawRect(color, Offset(left * cell, top), Size(barW, height * cell))
                drawRect(lerp(color, capHighlight, 0.45f), Offset(left * cell, top), Size(barW, cell))
            }
        }
    }
}

/**
 * 能量收支柱状图：中线以上为流入（success），以下为流出（danger），带半峰值点线。
 */
@Composable
fun BdEnergyFlowChart(bars: List<Float>, maxBars: Int, modifier: Modifier = Modifier) {
    val colors = OreTheme.colors
    val gridColor = colors[OreColors.border].copy(alpha = 0.5f)
    val axisColor = colors[OreColors.border]
    val inColor = colors[OreColors.success]
    val outColor = colors[OreColors.danger]
    val capHighlight = colors[OreColors.text]
    OreSurface(modifier, style = OreSurfaceStyle.Recessed) {
        Canvas(Modifier.fillMaxSize().padding(2.dp)) {
            val cell = 1.dp.toPx()
            val columns = (size.width / cell).toInt()
            val half = ((size.height / cell).toInt() - 1) / 2
            if (half <= 0) return@Canvas
            val middle = half * cell
            for (x in 0 until columns step 4) {
                drawRect(gridColor, Offset(x * cell, (half - half / 2) * cell), Size(cell, cell))
                drawRect(gridColor, Offset(x * cell, (half + half / 2) * cell), Size(cell, cell))
            }
            drawRect(axisColor, Offset(0f, middle), Size(columns * cell, cell))
            val peak = bars.maxOfOrNull { abs(it) } ?: 0f
            if (peak == 0f) return@Canvas
            val barW = (ENERGY_BAR_PITCH - 1) * cell
            bars.asReversed().forEachIndexed { age, value ->
                if (value == 0f) return@forEachIndexed
                val left = columns - (age + 1) * ENERGY_BAR_PITCH + 1
                if (left < 0) return@forEachIndexed
                val rows = (abs(value) / peak * half).toInt().coerceAtLeast(1)
                val base = if (value > 0) inColor else outColor
                val color = base.copy(alpha = (1f - 0.65f * age / maxBars.coerceAtLeast(1)).coerceIn(0.25f, 1f))
                val top = if (value > 0) middle - rows * cell else middle + cell
                drawRect(color, Offset(left * cell, top), Size(barW, rows * cell))
                val cap = if (value > 0) top else top + (rows - 1) * cell
                drawRect(lerp(color, capHighlight, 0.45f), Offset(left * cell, cap), Size(barW, cell))
            }
        }
    }
}
