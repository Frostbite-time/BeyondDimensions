@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.wintercogs.beyonddimensions.client.ui.storage.section

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.zIndex
import com.wintercogs.beyonddimensions.client.ui.component.BdScrollColumn
import com.wintercogs.beyonddimensions.client.ui.storage.CategoryTab
import com.wintercogs.beyonddimensions.client.ui.storage.StorageAct
import com.wintercogs.beyonddimensions.client.ui.storage.StorageController
import com.wintercogs.beyonddimensions.client.ui.storage.StorageText
import dev.compixel.forge.item.MinecraftItemIcon
import dev.compixel.host.gameState
import dev.compixel.ui.ore.button.OreButtonStyle
import dev.compixel.ui.ore.button.OreIconButton
import dev.compixel.ui.ore.display.OreGlyph
import dev.compixel.ui.ore.display.OreIcon
import dev.compixel.ui.ore.display.OreText
import dev.compixel.ui.ore.navigation.OreListItem
import dev.compixel.ui.ore.overlay.OreMenu
import dev.compixel.ui.ore.overlay.OreMenuItem
import dev.compixel.ui.ore.overlay.OrePopover
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreSounds
import dev.compixel.ui.ore.theme.OreTheme
import dev.compixel.ui.theme.LocalSoundPlayer
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 分类标签栏高度 */
internal const val CATEGORY_BAR_HEIGHT = 15

/**
 * 分类标签栏：滚轮横向滚动、拖动排序、右键打开 OreMenu、末尾附带新建按钮与全部标签下拉按钮。
 */
@Composable
internal fun StorageCategoryBar(
    controller: StorageController,
    act: StorageAct,
    text: StorageText,
    width: Int,
) {
    val categories by gameState { controller.categoryTabs }
    val selectedCategory by gameState { controller.selectedCategory }
    val editing by gameState { controller.editorState()?.index ?: -1 }

    val colors = OreTheme.colors
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { 24.dp.toPx() }
    var dragged by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val spans = remember { HashMap<Int, Pair<Float, Float>>() }
    var viewport by remember { mutableIntStateOf(0) }
    val count = categories.size

    fun dropIndex(): Int {
        val (start, size) = spans[dragged] ?: return dragged
        val center = start + dragOffset + size / 2
        return (0 until count).count { it != dragged && spans[it]?.let { (s, w) -> s + w / 2 < center } == true }
    }

    suspend fun reveal(index: Int) {
        withFrameNanos {}
        val (start, size) = spans[index] ?: return
        val target =
            when {
                start < scroll.value -> start
                start + size > scroll.value + viewport -> start + size - viewport
                else -> return
            }
        scroll.scrollTo(target.roundToInt())
    }

    LaunchedEffect(selectedCategory) { if (selectedCategory >= 0) reveal(selectedCategory) }
    LaunchedEffect(editing) { if (editing >= 0) reveal(editing) }

    Row(
        Modifier.width(width.dp)
            .height(CATEGORY_BAR_HEIGHT.dp)
            .drawBehind {
                val px = 1.dp.toPx().roundToInt().coerceAtLeast(1).toFloat()
                drawRect(colors[OreColors.border], Offset(0f, size.height - px), Size(size.width, px))
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f, fill = false)
                    .fillMaxHeight()
                    .onSizeChanged { viewport = it.width }
                    .onPointerEvent(PointerEventType.Scroll) { event ->
                        val delta = event.changes.sumOf { (it.scrollDelta.y + it.scrollDelta.x).toDouble() }
                        if (scroll.maxValue > 0 && delta != 0.0) {
                            scope.launch { scroll.scrollBy(if (delta > 0) step else -step) }
                            event.changes.forEach { it.consume() }
                        }
                    }
                    .horizontalScroll(scroll, enabled = false),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                categories.forEachIndexed { index, tab ->
                    CategoryTabView(
                        tab = tab,
                        index = index,
                        count = count,
                        selected = index == selectedCategory,
                        editing = index == editing,
                        act = act,
                        text = text,
                        modifier =
                            Modifier.onGloballyPositioned {
                                spans[index] = it.positionInParent().x to it.size.width.toFloat()
                            }
                                .then(
                                    if (index == dragged) Modifier.zIndex(1f)
                                        .graphicsLayer { translationX = dragOffset }
                                    else Modifier
                                )
                                .pointerInput(index, count) {
                                    detectDragGestures(
                                        onDragStart = {
                                            act { selectCategory(index) }
                                            dragged = index
                                            dragOffset = 0f
                                        },
                                        onDragEnd = {
                                            val target = dropIndex()
                                            if (target != dragged) {
                                                val from = dragged
                                                act { moveCategory(from, target) }
                                            }
                                            dragged = -1
                                        },
                                        onDragCancel = { dragged = -1 },
                                    ) { change, amount ->
                                        change.consume()
                                        dragOffset += amount.x
                                    }
                                },
                    )
                }
            }
            Spacer(Modifier.width(if (count > 0) 2.dp else 0.dp))
            OreIconButton(
                contentDescription = text.addCategory,
                onClick = { act { addCategory() } },
                modifier = Modifier.padding(bottom = 1.dp).size(14.dp),
                style = OreButtonStyle.Ghost,
            ) {
                OreIcon(OreGlyph.Plus, Modifier.size(8.dp))
            }
        }
        Spacer(Modifier.width(3.dp))
        CategoryListDropdown(categories, selectedCategory, editing, act, text)
    }
}

@Composable
private fun CategoryTabView(
    tab: CategoryTab,
    index: Int,
    count: Int,
    selected: Boolean,
    editing: Boolean,
    act: StorageAct,
    text: StorageText,
    modifier: Modifier,
) {
    val colors = OreTheme.colors
    val soundPlayer = LocalSoundPlayer.current
    val tabSound = OreTheme.sounds[OreSounds.tab]
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var menuAt by remember { mutableStateOf<IntOffset?>(null) }

    val bg =
        when {
            selected -> colors[OreColors.rowSelected]
            hovered -> colors[OreColors.rowHover]
            else -> Color.Transparent
        }
    val ink = if (selected || hovered) colors[OreColors.text] else colors[OreColors.mutedText]
    val barColor = colors[OreColors.indicator]

    Box(
        modifier
            .width(IntrinsicSize.Max)
            .fillMaxHeight()
            .drawBehind {
                if (bg.alpha > 0f) drawRect(bg)
                if (selected) {
                    val bar = 2.dp.toPx().roundToInt().coerceAtLeast(1).toFloat()
                    drawRect(barColor, Offset(0f, size.height - bar), Size(size.width, bar))
                }
            }
            .clickable(interaction, indication = null, enabled = !selected, role = Role.Tab) {
                act { selectCategory(index) }
                soundPlayer.play(tabSound)
            }
            .onPointerEvent(PointerEventType.Press) {
                if (it.buttons.isSecondaryPressed) menuAt = it.changes.first().position.round()
            }
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (tab.icon != null) {
                MinecraftItemIcon(tab.icon, Modifier.size(8.dp))
            } else if (tab.name.isBlank()) {
                OreIcon(OreGlyph.Funnel, Modifier.size(8.dp), color = ink, shadowColor = Color.Transparent)
            }
            if (tab.name.isNotEmpty()) {
                OreText(tab.name, style = OreTheme.typography.label, color = ink, maxLines = 1)
            }
            if (editing) {
                OreIcon(
                    OreGlyph.Pencil,
                    Modifier.size(7.dp),
                    color = colors[OreColors.indicator],
                    shadowColor = Color.Transparent,
                )
            }
        }
        menuAt?.let { point ->
            CategoryContextMenu(point, index, count, vertical = false, act, text, onDismiss = { menuAt = null })
        }
    }
}

@Composable
private fun CategoryContextMenu(
    point: IntOffset,
    index: Int,
    count: Int,
    vertical: Boolean,
    act: StorageAct,
    text: StorageText,
    onDismiss: () -> Unit,
    onEdit: () -> Unit = {},
) {
    val density = LocalDensity.current
    val offset = remember(point, density) { with(density) { DpOffset(point.x.toDp(), point.y.toDp()) } }
    val items = buildList {
        add(
            OreMenuItem(
                id = "edit",
                label = text.edit,
                icon = { OreIcon(OreGlyph.Pencil) },
            ) {
                onEdit()
                act { editCategory(index) }
            }
        )
        if (index > 0) {
            add(
                OreMenuItem(
                    id = "move_prev",
                    label = if (vertical) text.moveUp else text.moveLeft,
                    icon = { OreIcon(if (vertical) OreGlyph.ArrowUp else OreGlyph.ArrowLeft) },
                ) {
                    act { moveCategory(index, index - 1) }
                }
            )
        }
        if (index < count - 1) {
            add(
                OreMenuItem(
                    id = "move_next",
                    label = if (vertical) text.moveDown else text.moveRight,
                    icon = { OreIcon(if (vertical) OreGlyph.ArrowDown else OreGlyph.ArrowRight) },
                ) {
                    act { moveCategory(index, index + 1) }
                }
            )
        }
        add(
            OreMenuItem(
                id = "delete",
                label = text.delete,
                icon = { OreIcon(OreGlyph.Trash) },
                danger = true,
                dividerBefore = true,
            ) {
                act { deleteCategory(index) }
            }
        )
    }
    OreMenu(expanded = true, onDismissRequest = onDismiss, items = items, offset = offset)
}

@Composable
private fun CategoryListDropdown(
    categories: List<CategoryTab>,
    selectedCategory: Int,
    editing: Int,
    act: StorageAct,
    text: StorageText,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OreIconButton(
            contentDescription = text.categoryList,
            onClick = { open = !open },
            modifier = Modifier.padding(bottom = 1.dp).size(14.dp),
            enabled = categories.isNotEmpty(),
            style = OreButtonStyle.Ghost,
            selected = open,
        ) {
            OreIcon(if (open) OreGlyph.ChevronUp else OreGlyph.ChevronDown, Modifier.size(8.dp))
        }
        OrePopover(
            expanded = open,
            onDismissRequest = { open = false },
            caret = false,
            maxWidth = 170.dp,
            maxHeight = 160.dp,
            contentPadding = PaddingValues(3.dp),
        ) {
            BdScrollColumn(Modifier.widthIn(min = 100.dp, max = 160.dp).heightIn(max = 150.dp)) {
                categories.forEachIndexed { index, tab ->
                    CategoryListOption(
                        tab = tab,
                        index = index,
                        count = categories.size,
                        selected = index == selectedCategory,
                        editing = index == editing,
                        act = act,
                        text = text,
                        onEdit = { open = false },
                    ) {
                        act { selectCategory(index) }
                        open = false
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryListOption(
    tab: CategoryTab,
    index: Int,
    count: Int,
    selected: Boolean,
    editing: Boolean,
    act: StorageAct,
    text: StorageText,
    onEdit: () -> Unit,
    onClick: () -> Unit,
) {
    val colors = OreTheme.colors
    var menuAt by remember { mutableStateOf<IntOffset?>(null) }
    Box {
        menuAt?.let { point ->
            CategoryContextMenu(point, index, count, vertical = true, act, text, { menuAt = null }, onEdit)
        }
        OreListItem(
            selected = selected,
            onClick = if (!selected) onClick else null,
            modifier =
                Modifier.fillMaxWidth()
                    .height(16.dp)
                    .onPointerEvent(PointerEventType.Press) {
                        if (it.buttons.isSecondaryPressed) menuAt = it.changes.first().position.round()
                    },
            striped = index % 2 == 1,
        ) {
            Box(Modifier.size(8.dp), contentAlignment = Alignment.Center) {
                if (tab.icon != null) MinecraftItemIcon(tab.icon, Modifier.fillMaxSize())
                else OreIcon(
                    OreGlyph.Funnel,
                    Modifier.size(8.dp),
                    color = colors[OreColors.mutedText],
                    shadowColor = Color.Transparent
                )
            }
            OreText(
                tab.name,
                Modifier.weight(1f, fill = false),
                style = OreTheme.typography.label,
                color = if (selected) colors[OreColors.text] else colors[OreColors.mutedText],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (editing) {
                OreIcon(
                    OreGlyph.Pencil,
                    Modifier.size(7.dp),
                    color = colors[OreColors.indicator],
                    shadowColor = Color.Transparent
                )
            }
        }
    }
}
