package com.wintercogs.beyonddimensions.client.ui.component

import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.wintercogs.beyonddimensions.api.ui.page.BdPageSize
import com.wintercogs.beyonddimensions.api.ui.page.BdPages
import com.wintercogs.beyonddimensions.client.ui.base.BdPageHost
import com.wintercogs.beyonddimensions.client.ui.base.InjectedPages
import com.wintercogs.beyonddimensions.client.ui.base.InjectedTabs
import com.wintercogs.beyonddimensions.client.ui.base.rememberPageSelection
import com.wintercogs.beyonddimensions.client.ui.base.tr
import com.wintercogs.beyonddimensions.config.ClientConfigRuntime
import com.wintercogs.beyonddimensions.integration.ModPresence
import com.wintercogs.beyonddimensions.integration.OtherModIds
import dev.compixel.forge.item.ItemIcon
import dev.compixel.forge.item.MinecraftItemIcon
import dev.compixel.host.ScreenTransition
import dev.compixel.ui.ore.button.OreButtonStyle
import dev.compixel.ui.ore.button.OreIconButton
import dev.compixel.ui.ore.display.OreBadge
import dev.compixel.ui.ore.display.OreGlyph
import dev.compixel.ui.ore.display.OreIcon
import dev.compixel.ui.ore.display.OreText
import dev.compixel.ui.ore.display.OreTone
import dev.compixel.ui.ore.layout.OreDivider
import dev.compixel.ui.ore.layout.OreSurface
import dev.compixel.ui.ore.layout.OreSurfaceStyle
import dev.compixel.ui.ore.navigation.OreNavigationRail
import dev.compixel.ui.ore.navigation.OreNavigationRailStyle
import dev.compixel.ui.ore.navigation.OreNavigationRailItem
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreTheme
import dev.compixel.ui.theme.LocalColorEditor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** OreSurface(Shell) 左右与上下边框占用 */
const val SHELL_BORDER_X = 4
const val SHELL_BORDER_Y = 6

/** 精简标题栏高度（不含 1dp 分隔线） */
const val HEADER_HEIGHT = 17
const val HEADER_TOTAL_HEIGHT = HEADER_HEIGHT + 1

/** 共享窄侧栏：底色内宽 20 dp，不含 Docked 栏贴着页面的 1 dp 接缝。 */
private const val RAIL_SEAM = 1
// JEI 的默认角落工具：6 dp 边距、20 dp 按钮、2 dp 间隔，窗口边另留 1 dp。
private const val JEI_CORNER = 6 + 20 + 1
private const val JEI_LEFT_CORNER = JEI_CORNER + 2 + 20
const val SIDE_RAIL_WIDTH = 20
const val RAIL_CHROME_WIDTH = SIDE_RAIL_WIDTH + RAIL_SEAM
internal const val MACHINE_RAIL_CHROME_WIDTH = RAIL_CHROME_WIDTH

/** 页面内容区留白 */
const val PAGE_PADDING_X = 6
const val PAGE_PADDING_TOP = 5
const val PAGE_PADDING_BOTTOM = 6

/** 9 列窗口从同一个内容宽度出发，侧栏只增加外壳宽度，不挤压槽位。 */
const val COMPACT_SLOT_WINDOW_WIDTH = SHELL_BORDER_X + PAGE_PADDING_X * 2 + 9 * SLOT_PITCH
const val SLOT_WINDOW_WIDTH = COMPACT_SLOT_WINDOW_WIDTH + RAIL_CHROME_WIDTH
internal const val MACHINE_SLOT_WINDOW_WIDTH = SLOT_WINDOW_WIDTH

private const val OPEN_MILLIS = 160
private const val EXIT_MILLIS = 160
private const val RISE_OF_SCREEN = 0.20f
private const val SWITCH_MILLIS = 140
private const val SWITCH_RISE_DP = 5
private const val RESIZE_MILLIS = 170
private const val FOLLOW_STEP_DP = 8
private const val FOLLOW_NANOS = 250_000_000L

/** 全主题统一的半透明深色背景遮罩：仿原版容器界面自上而下压暗渐变（#C0101010 → #D0101010） */
internal val BD_BACKDROP_BRUSH: Brush = Brush.verticalGradient(listOf(Color(0xC0101010), Color(0xD0101010)))

/**
 * 所有 BD 界面的进退场容器：统一半透明深色遮罩与居中窗口平滑进退场。
 */
@Composable
fun BdScreenFrame(window: @Composable BoxScope.(available: DpSize) -> Unit) {
    // Keep the current window and its controls mounted when the preference changes.
    val animate = remember { ClientConfigRuntime.screenTransitions }
    if (animate) {
        ScreenTransition(
            enter = fadeIn(tween(OPEN_MILLIS, easing = LinearOutSlowInEasing)),
            exit = fadeOut(tween(EXIT_MILLIS, easing = LinearEasing)),
        ) {
            BdFrameContents(window) { rise ->
                Modifier.animateEnterExit(
                    enter = slideInVertically(tween(OPEN_MILLIS, easing = LinearOutSlowInEasing)) { rise },
                    exit = slideOutVertically(tween(EXIT_MILLIS, easing = FastOutLinearInEasing)) { rise },
                )
            }
        }
    } else {
        // No ScreenTransition means the host releases the screen immediately on close.
        BdFrameContents(window)
    }
}

@Composable
private fun BdFrameContents(
    window: @Composable BoxScope.(available: DpSize) -> Unit,
    windowModifier: @Composable (rise: Int) -> Modifier = { Modifier },
) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val rise = (constraints.maxHeight * RISE_OF_SCREEN).roundToInt()
        val available = DpSize(maxWidth, maxHeight)
        Box(Modifier.matchParentSize().background(BD_BACKDROP_BRUSH))
        Box(windowModifier(rise)) { window(available) }
    }
}

/** 标题使用原始自定义名称；仅当玩家没有命名时才使用不带编号的本地化名称。 */
internal fun networkHeaderTitle(customName: String): String =
    customName.ifBlank { tr("menu.text.beyonddimensions.net.header_name") }

/** 编号有自己的位置，与标题名称无关；未同步到有效编号时不显示。 */
internal fun networkHeaderTag(networkId: Int): String? =
    if (networkId >= 0) "#%04d".format(java.util.Locale.ROOT, networkId) else null

/**
 * 精简一体化标题栏：无关闭叉号，仅呈现物品图标、标题、可选标签（如网络编号）与轻量的配色入口。
 */
@Composable
fun BdHeader(
    icon: ItemIcon?,
    title: String,
    tag: String? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = OreTheme.colors
    val colorEditor = LocalColorEditor.current
    val paletteLabel = remember { tr("ui.beyonddimensions.colors") }
    Row(
        Modifier.fillMaxWidth()
            .height(HEADER_HEIGHT.dp)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) {
            MinecraftItemIcon(icon, Modifier.size(11.dp))
        }
        OreText(
            title,
            Modifier.weight(1f),
            style = OreTheme.typography.title,
            color = colors[OreColors.text],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (tag != null) {
            OreBadge(tag, tone = OreTone.Neutral)
        }
        if (actions != null) actions()
        if (colorEditor != null) {
            OreIconButton(
                contentDescription = paletteLabel,
                onClick = colorEditor,
                modifier = Modifier.size(13.dp),
                style = OreButtonStyle.Ghost,
            ) {
                OreIcon(BdIcons.Palette, Modifier.size(9.dp), shadowColor = Color.Transparent)
            }
        }
    }
}

/** 左侧导航栏中的页面页签（直接复用 [OreNavigationRailItem]） */
@Composable
fun BdRailTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    OreNavigationRailItem(
        // Docked 点击区包含接缝；图标只在侧栏底色内居中。
        icon = { Box(Modifier.padding(end = RAIL_SEAM.dp)) { icon() } },
        label = label,
        selected = selected,
        onClick = { if (!selected) onClick() },
        modifier = Modifier.height(20.dp),
    )
}

/** 左侧导航栏中的普通动作按钮（如展开工作区、切换网络），不表示页面选中状态 */
@Composable
fun BdRailAction(
    label: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    Box(Modifier.padding(end = RAIL_SEAM.dp)) {
        OreIconButton(
            contentDescription = label,
            onClick = onClick,
            modifier = Modifier.size(width = SIDE_RAIL_WIDTH.dp, height = 20.dp),
            style = OreButtonStyle.Ghost,
            icon = icon,
        )
    }
}

@Composable
internal fun BdWorkbenchAction(label: String, onClick: () -> Unit) {
    BdRailAction(label, onClick) {
        OreIcon(BdIcons.Workbench, shadowColor = Color.Transparent)
    }
}

@Stable
private class BdPageFrame {
    var current by mutableStateOf<BdPageSize>(BdPageSize.Main)
    var mainHeight = 0
}

private val LocalBdPageFrame = compositionLocalOf<BdPageFrame?> { null }
private val LocalBdMainWidth = staticCompositionLocalOf { Dp.Unspecified }

private val pagePadding =
    Modifier.padding(
        start = PAGE_PADDING_X.dp,
        end = PAGE_PADDING_X.dp,
        top = PAGE_PADDING_TOP.dp,
        bottom = PAGE_PADDING_BOTTOM.dp,
    )

/**
 * BD 的单壳 Ore UI 窗口：
 * - 单层 `OreSurface(OreSurfaceStyle.Shell)` 外壳（无嵌套机壳与发光屏）
 * - 顶部精简标题栏（无叉号）+ `OreDivider`
 * - 可选左侧扁平导航竖条（仅多页/多动作界面显示，单页界面省去竖条）
 * - 右侧直接在面板底面上渲染页面内容，换页时平滑动画过渡大小
 */
@Suppress("UNUSED_PARAMETER") // Keep the old machineRail argument source/binary-compatible.
@Composable
fun BdTabbedWindow(
    modifier: Modifier,
    header: @Composable () -> Unit,
    tabs: (@Composable ColumnScope.() -> Unit)? = null,
    pinned: (@Composable ColumnScope.() -> Unit)? = null,
    showRail: Boolean = tabs != null || pinned != null,
    width: Dp = Dp.Unspecified,
    machineRail: Boolean = false,
    pages: @Composable BoxScope.() -> Unit,
) {
    val frame = remember { BdPageFrame() }
    val railWidth = SIDE_RAIL_WIDTH.dp
    val railTotal = if (showRail) RAIL_CHROME_WIDTH.dp else 0.dp
    val mainWidth =
        if (width.isSpecified) (width - SHELL_BORDER_X.dp - railTotal).coerceAtLeast(0.dp) else Dp.Unspecified

    OreSurface(
        modifier = (if (showRail) Modifier.centerContent(railTotal) else Modifier).then(modifier),
        style = OreSurfaceStyle.Shell,
        bottomLedge = 2.dp,
    ) {
        Layout({
            Column {
                header()
                OreDivider()
            }
            Layout({
                CompositionLocalProvider(LocalBdPageFrame provides frame, LocalBdMainWidth provides mainWidth) {
                    Box(
                        Modifier.padding(start = railTotal)
                            .clipToBounds()
                            .animateScreenSize(),
                        content = pages,
                    )
                }
                if (showRail) {
                    OreNavigationRail(
                        style = OreNavigationRailStyle.Docked,
                        width = railWidth,
                    ) {
                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            tabs?.invoke(this)
                        }
                        pinned?.invoke(this)
                    }
                }
            }) { measurables, constraints ->
                val screen = measurables[0]
                val rail = measurables.getOrNull(1)
                val railPx = railTotal.roundToPx()
                val tabsHeight =
                    if (!showRail || rail == null || frame.current == BdPageSize.Main) 0
                    else minOf(rail.minIntrinsicHeight(railPx), frame.mainHeight)
                val page =
                    screen.measure(
                        constraints.copy(
                            minWidth = 0,
                            minHeight = tabsHeight.coerceAtMost(constraints.maxHeight),
                        )
                    )
                val side = rail?.measure(Constraints.fixed(railPx, page.height))
                layout(page.width, page.height) {
                    page.place(0, 0)
                    side?.place(0, 0)
                }
            }
        }) { (top, body), constraints ->
            val headerHeight = top.minIntrinsicHeight(constraints.maxWidth)
            val bodyHeight =
                if (constraints.hasBoundedHeight) (constraints.maxHeight - headerHeight).coerceAtLeast(0)
                else Constraints.Infinity
            val content = body.measure(Constraints(maxWidth = constraints.maxWidth, maxHeight = bodyHeight))
            val windowWidth = content.width.coerceIn(constraints.minWidth, constraints.maxWidth)
            val title = top.measure(Constraints(windowWidth, windowWidth, 0, constraints.maxHeight))
            layout(windowWidth, (title.height + content.height).coerceIn(constraints.minHeight, constraints.maxHeight)) {
                title.place(0, 0)
                content.place(0, title.height)
            }
        }
    }
}

/**
 * 机器与接口界面的通用脚手架：统一标题栏、按需展示左侧导航条、注入页与设置页，避免各机器界面重复样板。
 */
@Composable
fun BdMachineWindow(
    title: String,
    icon: ItemIcon?,
    pages: BdPageHost<*>,
    modifier: Modifier = Modifier,
    tag: String? = null,
    width: Dp = Dp.Unspecified,
    settingsLabel: String = remember { tr("ui.beyonddimensions.machine.settings") },
    settingsContent: (@Composable ColumnScope.(shown: Boolean) -> Unit)? = null,
    framed: Boolean = true,
    mainContent: @Composable ColumnScope.(shown: Boolean) -> Unit,
) {
    val page = rememberPageSelection()
    val hasSettings = settingsContent != null
    val showRail = hasSettings || !pages.isEmpty
    val resolvedWidth =
        if (width.isSpecified) width
        else if (showRail) MACHINE_SLOT_WINDOW_WIDTH.dp else COMPACT_SLOT_WINDOW_WIDTH.dp

    val window: @Composable () -> Unit = {
        BdTabbedWindow(
            modifier = modifier,
            width = resolvedWidth,
            showRail = showRail,
            header = { BdHeader(icon, title, tag) },
            tabs =
                if (showRail) {
                    {
                        BdRailTab(title, selected = page.main, onClick = { page.open(BdPages.MAIN) }) {
                            OreIcon(BdIcons.Storage)
                        }
                        InjectedTabs(pages, page)
                    }
                } else null,
            pinned =
                if (hasSettings) {
                    {
                        BdRailTab(settingsLabel, selected = page.settings, onClick = { page.open(BdPages.SETTINGS) }) {
                            OreIcon(OreGlyph.Gear)
                        }
                    }
                } else null,
        ) {
            BdMainPage(page.main) { mainContent(page.main) }
            InjectedPages(pages, page)
            if (settingsContent != null) {
                BdTabPage(page.settings) { settingsContent(page.settings) }
            }
        }
    }

    if (framed) BdScreenFrame { window() } else window()
}

@Composable
private fun Modifier.animateScreenSize(): Modifier {
    val scope = rememberCoroutineScope()
    val size = remember { ScreenSize(scope) }
    return layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val content = IntSize(placeable.width, placeable.height)
        val shown = constraints.constrain(size.sizeFor(content, FOLLOW_STEP_DP.dp.roundToPx()))
        layout(shown.width, shown.height) { placeable.place(0, 0) }
    }
}

private class ScreenSize(private val scope: CoroutineScope) {
    private var animatable: Animatable<IntSize, AnimationVector2D>? = null
    private var target = IntSize.Zero
    private var changedAt = 0L
    private var following = false

    fun sizeFor(content: IntSize, step: Int): IntSize {
        val size =
            animatable
                ?: Animatable(content, IntSize.VectorConverter, IntSize(1, 1)).also {
                    animatable = it
                    target = content
                }
        if (content != target) {
            val now = System.nanoTime()
            val small = abs(content.width - target.width) <= step && abs(content.height - target.height) <= step
            val follow = !size.isRunning && (small || following && now - changedAt < FOLLOW_NANOS)
            following = follow
            changedAt = now
            target = content
            scope.launch {
                if (follow) size.snapTo(content)
                else size.animateTo(content, tween(RESIZE_MILLIS, easing = FastOutSlowInEasing))
            }
        }
        return if (following) content else size.value
    }
}

private fun Modifier.centerContent(railTotal: Dp) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val room =
        if (constraints.hasBoundedWidth) ((constraints.maxWidth - placeable.width) / 2).coerceAtLeast(0) else 0
    val centered = room - minOf(railTotal.roundToPx() / 2, room)
    // 窄窗口下 JEI 左下的两枚固定按钮可能盖住设置页签。仅碰撞时让位，右下仍留一枚。
    val corner = JEI_CORNER.dp.roundToPx()
    val leftCorner = JEI_LEFT_CORNER.dp.roundToPx()
    val avoidCorner =
        centered < leftCorner && constraints.hasBoundedWidth &&
            constraints.maxWidth - placeable.width >= leftCorner + corner &&
            constraints.hasBoundedHeight && constraints.maxHeight - placeable.height < 2 * corner &&
            ModPresence.isRawLoaded(OtherModIds.JEI)
    val left = if (avoidCorner) leftCorner else centered
    layout(placeable.width, placeable.height) { placeable.place(left - room, 0) }
}

/** 页面的显示状态，由 [BdMainPage] 与 [BdTabPage] 提供给其中的内容 */
@Immutable
data class BdPageVisibility(val current: Boolean, val visible: Boolean)

val LocalBdPageVisibility = compositionLocalOf { BdPageVisibility(current = true, visible = true) }

@Composable
private fun ProvidePageVisibility(shown: Boolean, progress: State<Float>, content: @Composable () -> Unit) {
    val visible by remember(shown) { derivedStateOf { shown || progress.value > 0f } }
    CompositionLocalProvider(LocalBdPageVisibility provides BdPageVisibility(shown, visible), content = content)
}

@Composable
fun BoxScope.BdMainPage(shown: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val progress = switchProgress(shown)
    val frame = LocalBdPageFrame.current
    val width = LocalBdMainWidth.current
    if (shown && frame != null) SideEffect { frame.current = BdPageSize.Main }
    ProvidePageVisibility(shown, progress) {
        Column(
            Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                frame?.mainHeight = placeable.height
                val sizing = shown || frame == null || frame.current == BdPageSize.Main
                layout(if (sizing) placeable.width else 0, if (sizing) placeable.height else 0) {
                    // 主页面仍参与测量以稳定窗口尺寸，淡出结束后不再进入命中和键盘焦点遍历。
                    if (shown || progress.value > 0f) placeable.place(0, 0)
                }
            }
                .then(if (width.isSpecified) Modifier.width(width) else Modifier)
                .graphicsLayer { alpha = progress.value }
                .then(pagePadding),
            content = content,
        )
    }
}

@Composable
fun BoxScope.BdTabPage(
    shown: Boolean,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(5.dp),
    size: BdPageSize = BdPageSize.Main,
    content: @Composable ColumnScope.() -> Unit,
) {
    val progress = switchProgress(shown)
    val frame = LocalBdPageFrame.current
    if (shown && frame != null) SideEffect { frame.current = size }
    if (!shown && progress.value == 0f) return
    val sized =
        when (size) {
            BdPageSize.Main -> Modifier.matchParentSize()
            is BdPageSize.Fixed -> Modifier.size(size.width.dp, size.height.dp)
            is BdPageSize.Content ->
                Modifier.widthIn(max = size.maxWidth?.dp ?: Dp.Infinity)
                    .heightIn(max = size.maxHeight?.dp ?: Dp.Infinity)
                    .width(IntrinsicSize.Max)
        }
    ProvidePageVisibility(shown, progress) {
        BdScrollColumn(
            sized
                .offset { IntOffset(0, ((1f - progress.value) * SWITCH_RISE_DP.dp.toPx()).roundToInt()) }
                .graphicsLayer { alpha = progress.value }
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                .then(pagePadding),
            verticalArrangement,
            content = content,
        )
    }
}

@Composable
private fun switchProgress(shown: Boolean) =
    animateFloatAsState(if (shown) 1f else 0f, tween(SWITCH_MILLIS, easing = FastOutSlowInEasing), label = "page")
