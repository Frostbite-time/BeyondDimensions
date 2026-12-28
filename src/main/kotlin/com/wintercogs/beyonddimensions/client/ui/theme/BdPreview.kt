package com.wintercogs.beyonddimensions.client.ui.theme

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.client.ui.base.tr
import com.wintercogs.beyonddimensions.client.ui.component.*
import com.wintercogs.beyonddimensions.common.init.BDItems
import com.wintercogs.beyonddimensions.common.machine.setting.SideMode
import dev.compixel.forge.item.ItemIcon
import dev.compixel.forge.item.MinecraftItemIcon
import dev.compixel.ui.ore.button.OreButton
import dev.compixel.ui.ore.button.OreButtonStyle
import dev.compixel.ui.ore.button.OreIconButton
import dev.compixel.ui.ore.display.*
import dev.compixel.ui.ore.input.OreIntField
import dev.compixel.ui.ore.input.OreTextField
import dev.compixel.ui.ore.inventory.OreSlot
import dev.compixel.ui.ore.inventory.OreSlotAmountSize
import dev.compixel.ui.ore.inventory.OreSlotGroup
import dev.compixel.ui.ore.layout.OreDivider
import dev.compixel.ui.ore.overlay.OreTooltip
import dev.compixel.ui.ore.scroll.OreScrollTrack
import dev.compixel.ui.ore.scroll.OreScrollbarStyle
import dev.compixel.ui.ore.selection.OreSwitch
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreSounds
import dev.compixel.ui.ore.theme.OreTheme
import kotlinx.coroutines.launch
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import kotlin.math.roundToInt

private const val COLUMNS = 9
private const val STORAGE_ROWS = 3
private const val TRACK_SPACE = 9
private const val PREVIEW_WIDTH = SLOT_WINDOW_WIDTH + TRACK_SPACE
private const val PREVIEW_HEIGHT = 178

/** 只在打开编辑器时取游戏数据，翻页、搜索和换色均复用图标快照。 */
internal class BdPreviewContent {
    class Stack(item: Item, val amount: String = "", val marked: Boolean = false) {
        val icon: ItemIcon
        val name: String

        init {
            val stack = ItemStack(item)
            icon = ItemIcon.snapshot(stack)
            name = stack.hoverName.string
        }
    }

    val icon = ItemIcon.snapshot(ItemStack(BDItems.NET_TERMINAL_ITEM.get()))
    val items =
        listOf(
            Stack(Items.COBBLESTONE, "1.2K", marked = true),
            Stack(Items.IRON_INGOT, "860"),
            Stack(Items.REDSTONE, "732"),
            Stack(Items.COAL, "615"),
            Stack(Items.OAK_LOG, "482"),
            Stack(Items.COPPER_INGOT, "357"),
            Stack(Items.SAND, "309"),
            Stack(Items.LAPIS_LAZULI, "288"),
            Stack(Items.GOLD_INGOT, "256"),
            Stack(Items.STONE, "208"),
            Stack(Items.GLASS, "196"),
            Stack(Items.SPRUCE_LOG, "162"),
            Stack(Items.QUARTZ, "150"),
            Stack(Items.EMERALD, "128"),
            Stack(Items.AMETHYST_SHARD, "96"),
            Stack(Items.DIAMOND, "64"),
            Stack(Items.GLOWSTONE_DUST, "58"),
            Stack(Items.ENDER_PEARL, "56"),
            Stack(Items.OAK_PLANKS, "48"),
            Stack(Items.BRICKS, "42"),
            Stack(Items.OBSIDIAN, "39"),
            Stack(Items.STICK, "36"),
            Stack(Items.PAPER, "32"),
            Stack(Items.LEATHER, "28"),
            Stack(Items.STRING, "26"),
            Stack(Items.SLIME_BALL, "24"),
            Stack(Items.BLAZE_ROD, "23"),
            Stack(Items.TORCH, "22"),
            Stack(Items.REDSTONE_TORCH, "20"),
            Stack(Items.REPEATER, "18"),
            Stack(Items.PISTON, "16"),
            Stack(Items.HOPPER, "14"),
            Stack(Items.RAIL, "12"),
            Stack(Items.POWERED_RAIL, "10"),
            Stack(Items.CHEST, "9"),
            Stack(Items.FURNACE, "8"),
            Stack(Items.BOOK, "7"),
            Stack(Items.COMPASS, "6"),
            Stack(Items.CLOCK, "5"),
            Stack(Items.TNT, "4"),
            Stack(Items.ANVIL, "3"),
            Stack(Items.LANTERN, "2"),
        )
    val inventory =
        listOf(
            Stack(Items.BREAD, "8"), Stack(Items.APPLE, "5"), Stack(Items.WATER_BUCKET), null, null,
            null, null, Stack(Items.ARROW, "24"), Stack(Items.BOW),
            Stack(Items.OAK_LOG, "16"), Stack(Items.COAL, "12"), null, null, null,
            null, null, null, Stack(Items.COMPASS),
            Stack(Items.LANTERN, "2"), null, null, null, null,
            null, null, null, Stack(Items.CRAFTING_TABLE),
        )
    val hotbar =
        listOf(
            Stack(Items.IRON_SWORD),
            Stack(Items.DIAMOND_PICKAXE),
            Stack(Items.IRON_AXE),
            Stack(Items.TORCH, "32"),
            null,
            null,
            Stack(Items.COBBLESTONE, "64"),
            Stack(Items.COOKED_BEEF, "6"),
            Stack(BDItems.NET_TERMINAL_ITEM.get()),
        )
    val diamond = Stack(Items.DIAMOND)
    val stick = Stack(Items.STICK)
    val pickaxe = Stack(Items.DIAMOND_PICKAXE)
    val smelting =
        listOf(
            Stack(Items.RAW_IRON) to Stack(Items.IRON_INGOT, "12"),
            Stack(Items.RAW_GOLD) to Stack(Items.GOLD_INGOT, "8"),
            Stack(Items.RAW_COPPER) to Stack(Items.COPPER_INGOT, "24"),
            Stack(Items.SAND) to Stack(Items.GLASS, "16"),
            Stack(Items.COBBLESTONE) to Stack(Items.STONE, "32"),
            Stack(Items.CLAY_BALL) to Stack(Items.BRICK, "11"),
            Stack(Items.OAK_LOG) to Stack(Items.CHARCOAL, "5"),
        )
    val storage = tr("ui.beyonddimensions.storage.storage")
    val energy = tr("ui.beyonddimensions.energy.network")
    val furnace = tr("block.beyonddimensions.net_furnace_block")
    val quantity = tr("ui.beyonddimensions.storage.sort.quantity")
    val columns = tr("ui.beyonddimensions.storage.columns")
    val rows = tr("ui.beyonddimensions.storage.rows")
    val layout = tr("ui.beyonddimensions.storage.layout")
    val interaction = tr("ui.beyonddimensions.storage.interaction")
    val crafting = tr("ui.beyonddimensions.storage.workbench")
    val settings = tr("ui.beyonddimensions.color_preview.settings")
    val search = tr("ui.beyonddimensions.storage.search")
    val bag = tr("ui.beyonddimensions.inventory")
    val show = tr("ui.beyonddimensions.storage.workbench.show")
    val hide = tr("ui.beyonddimensions.storage.workbench.hide")
    val menu = tr("ui.beyonddimensions.storage.right_click_menu")
    val menuHint = tr("ui.beyonddimensions.storage.right_click_menu.hint")
    val searchTitle = tr("ui.beyonddimensions.storage.search.title")
    val keep = tr("ui.beyonddimensions.storage.keep_search")
    val sync = tr("ui.beyonddimensions.storage.sync_search")
    val syncHint = tr("ui.beyonddimensions.storage.sync_search.hint")
    val online = tr("ui.beyonddimensions.color_preview.online")
    val sides =
        listOf(SideMode.INPUT, SideMode.OUTPUT, SideMode.BOTH).associateWith {
            tr("ui.beyonddimensions.side.mode.${it.name.lowercase()}")
        }
}

/** 固定 BD 外壳，只有内容区滑动；所有控件只读写本次预览的局部状态。 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun BdPreview(content: BdPreviewContent) {
    val titles = remember(content) { listOf(content.storage, content.energy, content.settings) }
    val pager = rememberPagerState(pageCount = { titles.size })
    val scope = rememberCoroutineScope()
    val index = pager.currentPage
    var showWorkbench by rememberSaveable { mutableStateOf(false) }
    var dragStart by remember { mutableIntStateOf(0) }
    fun show(page: Int) {
        if (page in titles.indices && page != pager.targetPage) scope.launch { pager.animateScrollToPage(page) }
    }

    Box(Modifier.fitPreview().width(PREVIEW_WIDTH.dp)) {
        BdTabbedWindow(
            modifier = Modifier.onPointerEvent(PointerEventType.Scroll) { event ->
                if (event.changes.any { it.isConsumed }) return@onPointerEvent
                val delta = event.changes.firstOrNull()?.scrollDelta ?: return@onPointerEvent
                val axis = if (kotlin.math.abs(delta.x) > kotlin.math.abs(delta.y)) delta.x else delta.y
                if (axis == 0f) return@onPointerEvent
                val next = pager.targetPage + if (axis > 0f) 1 else -1
                if (next in titles.indices) {
                    event.changes.forEach { it.consume() }
                    show(next)
                }
            },
            header = {
                BdHeader(
                    content.icon,
                    if (index == 0) networkHeaderTitle("") else titles[index],
                    tag = if (index == 0) networkHeaderTag(1) else null,
                ) {
                    fun destination(step: Int) = (index + step).coerceIn(titles.indices)
                    OreIconButton(
                        titles[destination(-1)], { show(index - 1) }, Modifier.size(14.dp),
                        enabled = index > 0, style = OreButtonStyle.Ghost, sound = OreTheme.sounds[OreSounds.tab],
                    ) { OreIcon(OreGlyph.ChevronLeft, shadowColor = Color.Transparent) }
                    OreText(
                        "${index + 1} / ${titles.size}",
                        style = OreTheme.typography.mono,
                        color = OreTheme.colors[OreColors.mutedText]
                    )
                    OreIconButton(
                        titles[destination(1)],
                        { show(index + 1) },
                        Modifier.size(14.dp),
                        enabled = index < titles.lastIndex,
                        style = OreButtonStyle.Ghost,
                        sound = OreTheme.sounds[OreSounds.tab],
                    ) { OreIcon(OreGlyph.ChevronRight, shadowColor = Color.Transparent) }
                }
            },
            tabs = {
                BdRailTab(content.storage, index == 0, { show(0) }) { OreIcon(BdIcons.Storage) }
                BdRailTab(content.energy, index == 1, { show(1) }) { OreIcon(OreGlyph.CycleArrows) }
                OreDivider(Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                BdWorkbenchAction(if (index == 0 && showWorkbench) content.hide else content.show) {
                    showWorkbench = index != 0 || !showWorkbench
                    show(0)
                }
            },
            pinned = {
                BdRailTab(content.settings, index == 2, { show(2) }) { OreIcon(OreGlyph.Gear) }
            },
        ) {
            HorizontalPager(
                state = pager,
                // 桌面端 Pager 默认不处理鼠标横拖。以起始页判定意图，跨过中点后偏移量会反号。
                modifier = Modifier.fillMaxWidth().height(PREVIEW_HEIGHT.dp)
                    .draggable(
                        state = rememberDraggableState { delta -> pager.dispatchRawDelta(-delta) },
                        orientation = Orientation.Horizontal,
                        enabled = !pager.isScrollInProgress,
                        onDragStarted = { dragStart = pager.currentPage },
                        onDragStopped = {
                            val offset = pager.currentPage - dragStart + pager.currentPageOffsetFraction
                            val step = when {
                                offset > 0.3f -> 1
                                offset < -0.3f -> -1
                                else -> 0
                            }
                            pager.animateScrollToPage((dragStart + step).coerceIn(titles.indices))
                        },
                    ),
                pageSpacing = 8.dp,
                beyondViewportPageCount = 1,
            ) { page ->
                Column(
                    Modifier.fillMaxSize().padding(horizontal = PAGE_PADDING_X.dp, vertical = PAGE_PADDING_TOP.dp),
                ) {
                    when (page) {
                        0 -> StoragePreview(content, showWorkbench)
                        1 -> MachinePreview(content)
                        else -> SettingsPreview(content)
                    }
                }
            }
        }
    }
}

/** 颜色编辑器右侧固定占宽；窄屏按卡片的自然尺寸等比缩小，不把槽位和右侧控件挤出页面。 */
private fun Modifier.fitPreview() = layout { measurable, constraints ->
    val card = measurable.measure(Constraints())
    val scale = (constraints.maxWidth.toFloat() / card.width.coerceAtLeast(1)).coerceAtMost(1f)
    val width = constraints.constrainWidth((card.width * scale).roundToInt())
    val height = constraints.constrainHeight((card.height * scale).roundToInt())
    layout(width, height) {
        card.placeWithLayer(0, 0) {
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = scale
            scaleY = scale
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun StoragePreview(content: BdPreviewContent, showWorkbench: Boolean) {
    var query by rememberSaveable { mutableStateOf("") }
    var reverse by rememberSaveable { mutableStateOf(false) }
    var scroll by rememberSaveable { mutableIntStateOf(0) }
    val visibleRows = if (showWorkbench) STORAGE_ROWS + 1 else STORAGE_ROWS
    val items = remember(content, query, reverse) {
        val term = query.trim()
        val filtered = content.items.filter { it.name.contains(term, ignoreCase = true) }
        if (reverse) filtered.asReversed() else filtered
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        OreTextField(
            value = query,
            onValueChange = { query = it; scroll = 0 },
            modifier = Modifier.weight(1f).onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { event ->
                if (event.buttons.isSecondaryPressed && event.changes.none { it.isConsumed }) {
                    query = ""
                    scroll = 0
                    event.changes.forEach { it.consume() }
                }
            },
            placeholder = content.search,
            leadingIcon = { OreIcon(OreGlyph.MagnifyingGlass, shadowColor = Color.Transparent) },
        )
        OreButton(
            onClick = { reverse = !reverse; scroll = 0 },
            modifier = Modifier.height(16.dp),
            style = OreButtonStyle.InlineTonal,
        ) {
            OreIcon(OreGlyph.Sort, shadowColor = Color.Transparent)
            OreText(content.quantity)
            OreIcon(
                if (reverse) OreGlyph.ArrowUp else OreGlyph.ArrowDown,
                color = OreTheme.colors[OreColors.indicator],
                shadowColor = Color.Transparent,
            )
        }
    }
    Spacer(Modifier.height(5.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        val rows = (items.size + COLUMNS - 1) / COLUMNS
        val maximum = (rows - visibleRows).coerceAtLeast(0)
        val start = scroll.coerceAtMost(maximum)
        PreviewGrid(visibleRows, compact = true) { items.getOrNull(start * COLUMNS + it) }
        OreScrollTrack(
            position = start,
            maximum = maximum,
            visibleFraction = visibleRows.toFloat() / rows.coerceAtLeast(visibleRows),
            onPositionChange = { scroll = it },
            modifier = Modifier.height((visibleRows * SLOT_PITCH).dp),
            style = OreScrollbarStyle.Minimal,
        )
    }
    Spacer(Modifier.height(5.dp))
    BdSectionLabel(if (showWorkbench) content.crafting else content.bag)
    Spacer(Modifier.height(3.dp))
    if (showWorkbench) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
        ) {
            PreviewGrid(3, columns = 3) { index ->
                when (index) {
                    0, 1, 2 -> content.diamond
                    4, 7 -> content.stick
                    else -> null
                }
            }
            OreIcon(OreGlyph.ArrowRight, color = OreTheme.colors[OreColors.indicator], shadowColor = Color.Transparent)
            PreviewSlot(content.pickaxe)
            OreText(content.pickaxe.name, style = OreTheme.typography.label)
        }
    } else {
        PreviewGrid(3) { content.inventory[it] }
        Spacer(Modifier.height(3.dp))
        PreviewGrid(1) { content.hotbar[it] }
    }
}

@Composable
private fun PreviewGrid(
    rows: Int,
    columns: Int = COLUMNS,
    compact: Boolean = false,
    item: (Int) -> BdPreviewContent.Stack?
) {
    OreSlotGroup {
        Column {
            repeat(rows) { row ->
                Row {
                    repeat(columns) { column ->
                        val stack = item(row * columns + column)
                        PreviewSlot(stack, compact)
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun PreviewSlot(stack: BdPreviewContent.Stack?, compact: Boolean = false) {
    if (stack == null) {
        OreSlot {}
        return
    }
    var hovered by remember { mutableStateOf(false) }
    OreTooltip(stack.name) {
        OreSlot(
            modifier = Modifier
                .onPointerEvent(PointerEventType.Enter) { hovered = true }
                .onPointerEvent(PointerEventType.Exit) { hovered = false },
            marked = stack.marked,
            highlighted = hovered,
            amount = stack.amount,
            amountSize = if (compact) OreSlotAmountSize.Compact else OreSlotAmountSize.Normal,
        ) {
            MinecraftItemIcon(stack.icon, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun MachinePreview(content: BdPreviewContent) {
    val colors = OreTheme.colors
    val flow = remember {
        listOf(3, 4, -2, -3, 1, 3, 6, 5, -1, -2, -4, -3, -1, 3, 4, 7, 5, 4, 2, -1, -3, -4, -2, 1, 2, 5, 7, 8)
            .map { it * 16f }
    }
    val trend = remember { flow.runningFold(32096L) { stored, change -> stored + change.toLong() } }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OreText("32.8K FE", style = OreTheme.typography.headline)
        Spacer(Modifier.weight(1f))
        OreIcon(
            OreGlyph.ArrowUp,
            Modifier.size(9.dp),
            color = colors[OreColors.indicator],
            shadowColor = Color.Transparent
        )
        Spacer(Modifier.width(2.dp))
        OreText("128 FE/t", color = colors[OreColors.text], style = OreTheme.typography.mono)
    }
    Spacer(Modifier.height(3.dp))
    OreProgressBar(.82f, Modifier.height(5.dp))
    Spacer(Modifier.height(4.dp))
    Row(Modifier.fillMaxWidth().height(37.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        BdEnergyTrendChart(trend, trend.size, Modifier.weight(1f).fillMaxHeight())
        BdEnergyFlowChart(flow, flow.size, Modifier.weight(1f).fillMaxHeight())
    }
    Spacer(Modifier.height(7.dp))
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        OreText(content.furnace, style = OreTheme.typography.title)
        OreDivider(Modifier.weight(1f))
        OreBadge(content.online, tone = OreTone.Success)
    }
    Spacer(Modifier.height(4.dp))
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        PreviewGrid(1) { content.smelting.getOrNull(it)?.first }
        Row {
            repeat(COLUMNS) { BdCookConduit(if (it < content.smelting.size) (it * 3 % 7 + 1) / 7f else 0f, null) }
        }
        PreviewGrid(1) { content.smelting.getOrNull(it)?.second }
        Row {
            repeat(COLUMNS) { BdFurnaceFlames(if (it < content.smelting.size) 1f - it / 9f else 0f, it, null) }
        }
    }
    Spacer(Modifier.height(5.dp))
    SideLegend(content.sides)
}

@Composable
private fun SettingsPreview(content: BdPreviewContent) {
    var columns by rememberSaveable { mutableIntStateOf(COLUMNS) }
    var rows by rememberSaveable { mutableIntStateOf(STORAGE_ROWS) }
    var menu by rememberSaveable { mutableStateOf(true) }
    var keep by rememberSaveable { mutableStateOf(false) }
    var sync by rememberSaveable { mutableStateOf(true) }
    BdScrollColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        BdSettingsHeading(content.layout)
        BdSettingRow(content.columns) {
            OreIntField(columns, { columns = it }, Modifier.width(68.dp), range = 9..99)
        }
        BdSettingRow(content.rows) {
            OreIntField(rows, { rows = it }, Modifier.width(68.dp), range = 2..99)
        }
        BdSettingsHeading(content.interaction, first = false)
        BdSettingRow(content.menu, content.menuHint) { OreSwitch(menu, { menu = it }) }
        BdSettingsHeading(content.searchTitle, first = false)
        BdSettingRow(content.keep) { OreSwitch(keep, { keep = it }) }
        BdSettingRow(content.sync, content.syncHint) { OreSwitch(sync, { sync = it }) }
    }
}
