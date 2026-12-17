package com.wintercogs.beyonddimensions.client.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.client.ui.theme.BdPalette
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreTheme
import kotlin.math.ceil

const val FURNACE_GLYPH_HEIGHT = 16

private val CONDUIT =
    listOf(0, 1, 3, 4, 6, 7, 9, 10).map { Triple(it, 7, 4) } +
            listOf(Triple(12, 5, 8), Triple(13, 6, 6), Triple(14, 7, 4), Triple(15, 8, 2))

/** 熔炼进度导管：自上而下点亮，熔炼时流光顺着进度下移 */
@Composable
fun BdCookConduit(progress: Float, clock: State<Float>?) {
    val colors = OreTheme.colors
    val startColor = BdPalette.conduitStart(colors)
    val endColor = BdPalette.conduitEnd(colors)
    val idleColor = colors[OreColors.border]
    val highlight = colors[OreColors.text]
    Canvas(Modifier.size(SLOT_PITCH.dp, FURNACE_GLYPH_HEIGHT.dp)) {
        val cell = 1.dp.toPx()
        val lit = (progress.coerceIn(0f, 1f) * CONDUIT.size).toInt()
        val flow = if (clock != null && lit > 0) (clock.value * 2f % 1f) * (lit + 2) - 2 else Float.NaN
        CONDUIT.forEachIndexed { index, (row, from, width) ->
            var color =
                if (index < lit) lerp(startColor, endColor, index / (CONDUIT.size - 1f))
                else idleColor
            if (index < lit && index >= flow && index < flow + 2) color = lerp(color, highlight, 0.55f)
            drawRect(color, Offset(from * cell, row * cell), Size(width * cell, cell))
        }
    }
}

private class FlameTongue(val left: Int, val width: Int, val height: Int, val flicker: Int)

private val TONGUES = listOf(FlameTongue(3, 3, 9, 1), FlameTongue(7, 4, 12, 2), FlameTongue(12, 3, 9, 1))
private const val FLAME_ROWS = 12
private const val FLICKER_FRAMES = 20
private val FLICKER = intArrayOf(0, 1, 0, 2, 1, 0, 0, 1, 2, 1, 0, 1, 0, 0, 2, 1, 1, 0, 1, 0)
private val SWAY = intArrayOf(0, 1, 0, -1, 0, 0, 1, 0, -1, -1, 0, 1, 0, 0, -1, 0, 1, 1, 0, -1)

/** 剩余燃料火焰：三簇像素火苗，燃烧时摇曳起伏，按剩余燃料自上而下熄灭 */
@Composable
fun BdFurnaceFlames(fuel: Float, lane: Int, clock: State<Float>?) {
    val colors = OreTheme.colors
    val outer = BdPalette.flameOuter(colors)
    val middle = BdPalette.flameMiddle(colors)
    val core = BdPalette.flameCore(colors)
    val idle = colors[OreColors.border]
    Canvas(Modifier.size(SLOT_PITCH.dp, FURNACE_GLYPH_HEIGHT.dp)) {
        val cell = 1.dp.toPx()
        val burning = fuel > 0f && clock != null
        val frame = if (burning) (clock.value * FLICKER_FRAMES).toInt() else 0
        val lit = ceil(fuel.coerceIn(0f, 1f) * FLAME_ROWS).toInt()
        TONGUES.forEachIndexed { index, tongue ->
            val step = (frame + lane * 7 + index * 11) % FLICKER_FRAMES
            val drop = if (burning) FLICKER[step].coerceAtMost(tongue.flicker) else 0
            val sway = if (burning) SWAY[step] else 0
            val height = tongue.height - drop
            val coreH = (height + 1) / 2
            for (row in 0 until height) {
                val fromTop = height - 1 - row
                val width = minOf(tongue.width, 1 + fromTop * tongue.width / 3)
                val slack = tongue.width - width
                val start = tongue.left + ((slack + sway * (if (fromTop == 0) 2 else 1)) / 2).coerceIn(0, slack)
                for (x in start until start + width) {
                    val edge = x == start || x == start + width - 1
                    val layer =
                        when {
                            fromTop <= 2 || (edge && row > 0) -> outer
                            row < coreH && !edge -> core
                            else -> middle
                        }
                    drawRect(
                        if (row < lit) layer else idle,
                        Offset(x * cell, (FURNACE_GLYPH_HEIGHT - 1 - row) * cell),
                        Size(cell, cell),
                    )
                }
            }
        }
    }
}
