package com.wintercogs.beyonddimensions.client.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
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
 * 存量趋势像素面积折线图：最新采样在右并带实时亮点，越旧越淡；
 * [framed] 为 true 时自带无边框凹槽 [OreSurfaceStyle.Recessed]，嵌入统一仪表盘时可传 false。
 */
@Composable
fun BdEnergyTrendChart(
    values: List<Long>,
    maxBars: Int,
    modifier: Modifier = Modifier,
    framed: Boolean = true,
) {
    val colors = OreTheme.colors
    val lineBase = colors[OreColors.indicator]
    val capHighlight = colors[OreColors.text]
    val gridColor = colors[OreColors.border].copy(alpha = 0.38f)
    val dark = colors[OreColors.panel].luminance() < 0.25f

    val drawChart: @Composable (Modifier) -> Unit = { canvasModifier ->
        Canvas(canvasModifier) {
            val cell = 1.dp.toPx()
            val columns = (size.width / cell).toInt()
            val rows = (size.height / cell).toInt()
            if (columns <= 0 || rows <= 0) return@Canvas

            val gridRows = if (rows >= 28) intArrayOf(rows / 4, rows / 2, rows * 3 / 4) else intArrayOf(rows / 2)
            for (row in gridRows) {
                for (x in 0 until columns step 4) {
                    drawRect(gridColor, Offset(x * cell, row * cell), Size(cell, cell))
                }
            }

            val high = values.maxOrNull() ?: return@Canvas
            if (high <= 0L) return@Canvas
            val low = values.min()
            val range = (high - low).toDouble()
            val topMarginRows = if (rows >= 6) 2 else 1
            val usableRows = (rows - topMarginRows).coerceAtLeast(1)
            val below = minOf(low.toDouble(), range / 3.0)
            val span = range + below
            val fillMaxAlpha = if (dark) 0.34f else 0.24f
            var newerTop: Float? = null
            var newestDotX = 0f
            var newestDotY = 0f

            values.asReversed().forEachIndexed { age, value ->
                val rightCol = columns - age * ENERGY_BAR_PITCH
                val leftCol = rightCol - ENERGY_BAR_PITCH
                if (rightCol <= 0) return@forEachIndexed
                val clippedLeft = leftCol.coerceAtLeast(0)
                val segWidth = (rightCol - clippedLeft) * cell
                if (segWidth <= 0f) return@forEachIndexed

                val heightRows =
                    if (span <= 0.0) (usableRows * 0.65f).roundToInt().coerceIn(1, usableRows)
                    else (((value - low).toDouble() + below) / span * usableRows).roundToInt().coerceIn(1, usableRows)
                val top = (rows - heightRows) * cell
                val ageFactor = (1f - 0.68f * age / maxBars.coerceAtLeast(1)).coerceIn(0.22f, 1f)
                val fillHeight = (rows * cell - top - cell).coerceAtLeast(0f)

                if (fillHeight > 0f) {
                    drawRect(
                        brush =
                            Brush.verticalGradient(
                                colors =
                                    listOf(
                                        lineBase.copy(alpha = fillMaxAlpha * ageFactor),
                                        lineBase.copy(alpha = 0.02f * ageFactor),
                                    ),
                                startY = top + cell,
                                endY = rows * cell,
                            ),
                        topLeft = Offset(clippedLeft * cell, top + cell),
                        size = Size(segWidth, fillHeight),
                    )
                }

                val contour = lerp(lineBase, capHighlight, if (dark) 0.28f else 0.08f).copy(alpha = ageFactor)
                drawRect(contour, Offset(clippedLeft * cell, top), Size(segWidth, cell))

                val prevTop = newerTop
                if (prevTop != null && prevTop != top) {
                    val riseTop = minOf(top, prevTop)
                    val riseHeight = abs(top - prevTop) + cell
                    val riserX = (rightCol - 1).coerceAtLeast(0) * cell
                    drawRect(contour, Offset(riserX, riseTop), Size(cell, riseHeight))
                }
                if (age == 0) {
                    newestDotX = (rightCol - 2).coerceAtLeast(0) * cell
                    newestDotY = top.coerceAtMost(((rows - 2).coerceAtLeast(0)) * cell)
                }
                newerTop = top
            }

            if (newerTop != null) {
                val haloLeft = (newestDotX - cell).coerceAtLeast(0f)
                val haloTop = (newestDotY - cell).coerceAtLeast(0f)
                val haloRight = (newestDotX + 3f * cell).coerceAtMost(size.width)
                val haloBottom = (newestDotY + 3f * cell).coerceAtMost(size.height)
                drawRect(
                    lineBase.copy(alpha = if (dark) 0.28f else 0.22f),
                    Offset(haloLeft, haloTop),
                    Size((haloRight - haloLeft).coerceAtLeast(0f), (haloBottom - haloTop).coerceAtLeast(0f)),
                )
                drawRect(
                    lerp(lineBase, capHighlight, if (dark) 0.65f else 0.20f),
                    Offset(newestDotX, newestDotY),
                    Size(2f * cell, 2f * cell),
                )
            }
        }
    }

    if (framed) {
        OreSurface(modifier, style = OreSurfaceStyle.Recessed) {
            drawChart(Modifier.fillMaxSize().padding(2.dp))
        }
    } else {
        drawChart(modifier)
    }
}

/**
 * 能量收支柱状图：中线以上为流入（success），以下为流出（danger），带半峰值点线；
 * [framed] 为 true 时自带无边框凹槽 [OreSurfaceStyle.Recessed]，嵌入统一仪表盘时可传 false。
 */
@Composable
fun BdEnergyFlowChart(
    bars: List<Float>,
    maxBars: Int,
    modifier: Modifier = Modifier,
    framed: Boolean = true,
) {
    val colors = OreTheme.colors
    val gridColor = colors[OreColors.border].copy(alpha = 0.45f)
    val axisColor = colors[OreColors.border]
    val inColor = colors[OreColors.success]
    val outColor = colors[OreColors.danger]
    val capHighlight = colors[OreColors.text]

    val drawChart: @Composable (Modifier) -> Unit = { canvasModifier ->
        Canvas(canvasModifier) {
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

    if (framed) {
        OreSurface(modifier, style = OreSurfaceStyle.Recessed) {
            drawChart(Modifier.fillMaxSize().padding(2.dp))
        }
    } else {
        drawChart(modifier)
    }
}
