package com.wintercogs.beyonddimensions.client.ui.component

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

private val UNITS = listOf("K" to 1e3, "M" to 1e6, "G" to 1e9, "T" to 1e12, "P" to 1e15, "E" to 1e18)

/** 单独展示的大数值：三位有效数字，如 1.26M、12.6M、126M */
fun formatReadout(amount: Long): String {
    if (amount < 1_000) return amount.toString()
    val (unit, scale) = UNITS.last { amount >= it.second }
    val value = amount / scale
    val digits =
        when {
            value < 10 -> 2
            value < 100 -> 1
            else -> 0
        }
    return String.format(Locale.ROOT, "%.${digits}f%s", value, unit)
}

/** 完整数值，带千位分隔符 */
fun formatExact(amount: Long): String = String.format(Locale.ROOT, "%,d", amount)

/** 速率的大小：小于 100 时保留一位小数 */
fun formatRate(rate: Double): String {
    val magnitude = abs(rate)
    return if (magnitude < 100) String.format(Locale.ROOT, "%.1f", magnitude).removeSuffix(".0")
    else formatReadout(magnitude.roundToLong())
}
