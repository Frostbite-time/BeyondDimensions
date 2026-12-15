package com.wintercogs.beyonddimensions.client.ui.base

import androidx.compose.runtime.*

/** 追踪覆盖在槽位上方的弹出层数量，打开期间暂停原生槽位命中与提示 */
@Stable
class BdPopovers {
    var open by mutableIntStateOf(0)
        private set

    fun acquire() {
        open++
    }

    fun release() {
        open = (open - 1).coerceAtLeast(0)
    }
}

val LocalBdPopovers = staticCompositionLocalOf<BdPopovers?> { null }

/** 在 [active] 为 true 期间占用一个弹出层计数，防止鼠标穿透到下方的原生槽位 */
@Composable
fun BdPopoverGuard(active: Boolean = true) {
    val popovers = LocalBdPopovers.current ?: return
    if (active) {
        DisposableEffect(popovers) {
            popovers.acquire()
            onDispose { popovers.release() }
        }
    }
}
