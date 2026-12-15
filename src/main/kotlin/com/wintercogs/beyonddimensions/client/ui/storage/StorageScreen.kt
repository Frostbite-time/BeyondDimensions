@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.wintercogs.beyonddimensions.client.ui.storage

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.mojang.blaze3d.platform.InputConstants
import com.wintercogs.beyonddimensions.api.ui.page.BdPages
import com.wintercogs.beyonddimensions.api.ui.storage.StorageSidePanelOwner
import com.wintercogs.beyonddimensions.api.ui.storage.StorageSidePanels
import com.wintercogs.beyonddimensions.client.init.BDShortKeys
import com.wintercogs.beyonddimensions.client.ui.base.*
import com.wintercogs.beyonddimensions.client.ui.component.*
import com.wintercogs.beyonddimensions.client.ui.storage.extension.ActiveSidePanel
import com.wintercogs.beyonddimensions.client.ui.storage.extension.StorageSidePanelHost
import com.wintercogs.beyonddimensions.client.ui.storage.extension.StorageWorkbenchHost
import com.wintercogs.beyonddimensions.client.ui.storage.section.*
import com.wintercogs.beyonddimensions.common.init.BDBlocks
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu
import com.wintercogs.beyonddimensions.common.menu.widget.StorageSort
import com.wintercogs.beyonddimensions.common.menu.widget.slot.DisorderedStackTypedSlot
import com.wintercogs.beyonddimensions.config.ClientConfigRuntime
import dev.compixel.forge.item.ItemIcon
import dev.compixel.forge.slots.ComposeMenuSlots
import dev.compixel.host.gameState
import dev.compixel.ui.ore.display.OreGlyph
import dev.compixel.ui.ore.display.OreIcon
import dev.compixel.ui.ore.layout.OreDivider
import dev.compixel.ui.ore.layout.OreVerticalDivider
import net.minecraft.client.Minecraft
import net.minecraft.locale.Language
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.ClickType
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import org.lwjgl.glfw.GLFW

/** 界面不会变化的部分：槽位编号、图标、工作台与文字，在游戏线程构造 */
class StorageLayout(menu: DimensionsNetMenu, workbenches: StorageWorkbenchHost) {
    val storageStart = menu.storageStartIndex
    val playerSlots = (menu.inventoryStartIndex until menu.inventoryEndIndex).toList()
    val icon = ItemIcon.snapshot(ItemStack(BDBlocks.NET_TERMINAL_BLOCK.get()))
    val showSwitcher = !ClientConfigRuntime.disableMultiNetworkSwitching
    val workbenches = workbenches.info
    val text = StorageText.current()
}

class StorageText private constructor() {
    companion object {
        private var cachedLanguage: Language? = null
        private var cachedText: StorageText? = null

        fun current(): StorageText {
            val lang = Language.getInstance()
            val existing = cachedText
            if (existing != null && cachedLanguage === lang) return existing
            return StorageText().also {
                cachedLanguage = lang
                cachedText = it
            }
        }
    }
    val search = tr("ui.beyonddimensions.storage.search")
    val searchTitle = tr("ui.beyonddimensions.storage.search.title")
    val searchHelp = tr("ui.beyonddimensions.storage.search.help")
    val searchSyntax =
        listOf(
            "name",
            "mod",
            "tag",
            "tooltip",
            "id",
            "type",
            "durability",
            "components",
            "exclude",
            "any",
            "escape",
        ).map {
            tr("ui.beyonddimensions.storage.search.help.$it") to tr("ui.beyonddimensions.storage.search.help.$it.hint")
        }
    val searchRule = tr("ui.beyonddimensions.storage.search.help.rule")
    val addCategory = tr("ui.beyonddimensions.storage.category.add")
    val categoryList = tr("ui.beyonddimensions.storage.category.list")
    val edit = tr("ui.beyonddimensions.storage.category.edit")
    val delete = tr("ui.beyonddimensions.storage.category.delete")
    val moveLeft = tr("ui.beyonddimensions.storage.category.move_left")
    val moveRight = tr("ui.beyonddimensions.storage.category.move_right")
    val moveUp = tr("ui.beyonddimensions.storage.category.move_up")
    val moveDown = tr("ui.beyonddimensions.storage.category.move_down")
    val editorTitle = tr("ui.beyonddimensions.storage.category.editor")
    val name = tr("ui.beyonddimensions.storage.category.name")
    val iconHint = tr("ui.beyonddimensions.storage.category.icon.hint")
    val rule = tr("ui.beyonddimensions.storage.category.rule")
    val rulePlaceholder = tr("ui.beyonddimensions.storage.category.rule.placeholder")
    val ruleHelp = tr("ui.beyonddimensions.storage.category.rule.help")
    val matches = tr("ui.beyonddimensions.storage.category.matches")
    val keys = tr("ui.beyonddimensions.storage.category.keys")
    val keysHint = tr("ui.beyonddimensions.storage.category.keys.hint")
    val syntax = tr("ui.beyonddimensions.storage.category.syntax")
    val syntaxHint = tr("ui.beyonddimensions.storage.category.syntax.hint")
    val takeOne = tr("ui.beyonddimensions.storage.slot_menu.take_one")
    val take = tr("ui.beyonddimensions.storage.slot_menu.take")
    val takeUnit = tr("ui.beyonddimensions.storage.slot_menu.take.unit")
    val addTo = tr("ui.beyonddimensions.storage.slot_menu.add_to")
    val storage = tr("ui.beyonddimensions.storage.storage")
    val workbench = tr("ui.beyonddimensions.storage.workbench")
    val switcher = tr("ui.beyonddimensions.storage.switch_network")
    val view = tr("ui.beyonddimensions.storage.view")
    val sort = tr("ui.beyonddimensions.storage.sort")
    val secondarySort = tr("ui.beyonddimensions.storage.secondary_sort")
    val none = tr("ui.beyonddimensions.storage.sort.none")
    val reverse = tr("ui.beyonddimensions.storage.reverse")
    val layout = tr("ui.beyonddimensions.storage.layout")
    val columns = tr("ui.beyonddimensions.storage.columns")
    val rows = tr("ui.beyonddimensions.storage.rows")
    val uiScale = tr("ui.beyonddimensions.storage.ui_scale")
    val uiScaleHelp = tr("ui.beyonddimensions.storage.ui_scale.help")
    val uiScaleAuto = tr("ui.beyonddimensions.storage.ui_scale.auto")
    val uiScaleFollowGame = tr("ui.beyonddimensions.storage.ui_scale.follow_game")
    val autoMinRows = tr("ui.beyonddimensions.storage.auto_min_rows")
    val autoMinRowsHint = tr("ui.beyonddimensions.storage.auto_min_rows.hint")
    val screenTransitions = tr("ui.beyonddimensions.storage.screen_transitions")
    val screenTransitionsHint = tr("ui.beyonddimensions.storage.screen_transitions.hint")
    val interaction = tr("ui.beyonddimensions.storage.interaction")
    val rightClickMenu = tr("ui.beyonddimensions.storage.right_click_menu")
    val rightClickMenuHint = tr("ui.beyonddimensions.storage.right_click_menu.hint")
    val dropKey = tr("ui.beyonddimensions.storage.drop_key")
    val dropKeyHint = tr("ui.beyonddimensions.storage.drop_key.hint", if (Minecraft.ON_OSX) "Command" else "Ctrl")
    val keepSearch = tr("ui.beyonddimensions.storage.keep_search")
    val syncSearch = tr("ui.beyonddimensions.storage.sync_search")
    val syncSearchHint = tr("ui.beyonddimensions.storage.sync_search.hint")
    val inventory = tr("ui.beyonddimensions.inventory")
    val keepCrafting = tr("ui.beyonddimensions.crafting.keep")
    val keepCraftingHint = tr("ui.beyonddimensions.crafting.keep.hint")
    val showWorkbench = tr("ui.beyonddimensions.storage.workbench.show")
    val hideWorkbench = tr("ui.beyonddimensions.storage.workbench.hide")
    val chooseWorkbench = tr("ui.beyonddimensions.storage.workbench.choose")
    val returnStorage = tr("ui.beyonddimensions.storage.workbench.return.storage")
    val returnInventory = tr("ui.beyonddimensions.storage.workbench.return.inventory")
    val returnSwitch = tr("ui.beyonddimensions.storage.workbench.return.switch")
    val sortNames = StorageSort.entries.associateWith { tr("ui.beyonddimensions.storage.sort.${it.name.lowercase()}") }
}

/** 存储终端与合成终端 */
class StorageScreen(private val storageMenu: DimensionsNetMenu, inventory: Inventory, title: Component) :
    BdInventoryScreen<DimensionsNetMenu>(storageMenu, title), StorageSidePanelOwner {
    private val workbenches = StorageWorkbenchHost(storageMenu, this, this.inventory, gameThread, ::requestClose)
    private var fitViewportCallback: () -> Unit = {}
    private var dropKeyDown = false
    internal val sidePanels =
        StorageSidePanelHost(storageMenu, this, this.inventory, gameThread, ::requestClose) { fitViewportCallback() }
    internal val controller =
        StorageController(
            menu = storageMenu,
            workbenches = workbenches,
            sidePanelWidth = { sidePanels.activeTotalWidth },
            onOpenCategoryEditor = { sidePanels.open(StorageSidePanels.CATEGORY_EDITOR) },
            onCloseCategoryEditor = {
                if (sidePanels.activeId == StorageSidePanels.CATEGORY_EDITOR) sidePanels.close()
            },
        )
    internal val layout = StorageLayout(storageMenu, workbenches)

    init {
        fitViewportCallback = controller::fitViewport
        adapter.resourceMenu = controller::openSlotMenu
    }

    override fun openSidePanel(id: ResourceLocation): Boolean = sidePanels.open(id)

    override fun closeSidePanel() = sidePanels.close()

    override fun currentSidePanel(): ResourceLocation? = sidePanels.activeId

    internal fun onCategoryEditorPanelClosed() = controller.clearEditorSelection()

    override fun init() {
        dropKeyDown = false
        dropKeyDown = isDropKeyHeld(Minecraft.getInstance())
        controller.fitViewport()
        super.init()
    }

    override fun guiUnitsPerDp(framebufferWidth: Int, framebufferHeight: Int, guiScale: Int): Float {
        val scale = controller.effectiveScale(framebufferWidth, framebufferHeight, guiScale)
        return if (scale == guiScale) 1f else scale.toFloat() / guiScale
    }

    @Composable
    override fun Content(slots: ComposeMenuSlots<DimensionsNetMenu>) =
        StorageView(controller, slots, layout, pages, workbenches, sidePanels) { block ->
            gameThread.post { controller.block() }
        }

    override fun inventoryTick() {
        dropKeyDown = isDropKeyHeld(Minecraft.getInstance())
        super.inventoryTick()
        controller.tick()
    }

    override fun menuClosed() {
        super.menuClosed()
        sidePanels.closeOnScreenClosed()
        controller.saveSearch()
        controller.saveNow()
    }

    private fun isDropKeyHeld(client: Minecraft): Boolean {
        if (!client.isWindowActive) return false
        val key = client.options.keyDrop.key
        return when (key.type) {
            InputConstants.Type.KEYSYM ->
                key != InputConstants.UNKNOWN && InputConstants.isKeyDown(client.window.window, key.value)
            InputConstants.Type.SCANCODE -> dropKeyDown
            InputConstants.Type.MOUSE -> false
        }
    }

    private fun pointerSlot(client: Minecraft): Slot? {
        val window = client.window
        if (window.screenWidth <= 0 || window.screenHeight <= 0) return null
        val x = client.mouseHandler.xpos() * window.guiScaledWidth / window.screenWidth
        val y = client.mouseHandler.ypos() * window.guiScaledHeight / window.screenHeight
        return slotAt(x, y)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        val client = Minecraft.getInstance()
        val dropBinding = client.options.keyDrop
        val key = InputConstants.getKey(keyCode, scanCode)
        val initialDropPress = !dropKeyDown && client.isWindowActive && dropBinding.isActiveAndMatches(key)
        if (dropBinding.matches(keyCode, scanCode)) dropKeyDown = true

        if (keyCode == GLFW.GLFW_KEY_LEFT_SHIFT || keyCode == GLFW.GLFW_KEY_RIGHT_SHIFT) storageMenu.hasShiftDown = true
        if (!hasTextInputFocus && BDShortKeys.OPEN_GUI_KEY.matches(keyCode, scanCode)) {
            onClose()
            return true
        }
        if (
            !hasTextInputFocus &&
                inventory.interactionsEnabled &&
                keyCode != GLFW.GLFW_KEY_ESCAPE &&
                !client.options.keyInventory.isActiveAndMatches(key) &&
                dropBinding.isActiveAndMatches(key)
        ) {
            val target = pointerSlot(client)
            if (target is DisorderedStackTypedSlot && !target.isFake) {
                if (initialDropPress && controller.dropKey) {
                    slotClicked(target, target.index, if (hasControlDown()) 1 else 0, ClickType.THROW)
                }
                return true
            }
            // 原版 hoveredSlot 来自上一帧渲染；指针已移出存储格时改用当前命中的槽位，避免误丢上一帧的存储格。
            val hovered = hoveredSlot
            if (hovered is DisorderedStackTypedSlot && !hovered.isFake) {
                if (target != null && target.hasItem()) {
                    slotClicked(target, target.index, if (hasControlDown()) 1 else 0, ClickType.THROW)
                }
                return true
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    override fun keyReleased(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (Minecraft.getInstance().options.keyDrop.matches(keyCode, scanCode)) dropKeyDown = false
        val handled = super.keyReleased(keyCode, scanCode, modifiers)
        if (keyCode == GLFW.GLFW_KEY_LEFT_SHIFT || keyCode == GLFW.GLFW_KEY_RIGHT_SHIFT) {
            storageMenu.hasShiftDown = false
            storageMenu.markForceAllUpdateClientView()
            storageMenu.updateViewerStorage(false)
        }
        return handled
    }
}

private const val SCROLLBAR_WIDTH = 6
private const val SCREEN_MARGIN = 8
private const val SIDE_PANEL_MILLIS = 170

/** 格子区域（OreSlotGroup）+ 间隔 + 滚动条总宽 */
internal fun contentWidth(columns: Int) = columns * SLOT_PITCH + 3 + SCROLLBAR_WIDTH

/** 窗口中除格子内容区外的宽度 */
private const val CHROME_WIDTH = SHELL_BORDER_X + RAIL_CHROME_WIDTH + PAGE_PADDING_X * 2

/** 右侧可展开侧边面板占用的分隔栏宽度 */
internal const val SIDE_PANEL_CHROME_WIDTH = GAP + 1 + GAP

/** 除格子行与下方各区外的固定高度 */
private const val CHROME_HEIGHT =
    SHELL_BORDER_Y + HEADER_TOTAL_HEIGHT + PAGE_PADDING_TOP + TOOLBAR_HEIGHT + 3 + CATEGORY_BAR_HEIGHT + 3 + PAGE_PADDING_BOTTOM

/** 存储界面的缩放模式：0 为自动，-1 为跟随游戏，正整数为固定整数倍率 */
internal object StorageUiScale {
    const val FOLLOW_GAME = -1
    const val AUTO = 0
}

internal fun maxWindowScale(framebufferWidth: Int, framebufferHeight: Int): Int {
    var scale = 1
    while (framebufferWidth / (scale + 1) >= 320 && framebufferHeight / (scale + 1) >= 240) {
        scale++
    }
    return scale
}

private fun availableGridSize(
    screenWidth: Int,
    screenHeight: Int,
    sidePanelWidth: Int,
    preferredColumns: Int,
    bottomHeight: (contentWidth: Int) -> Int,
): Pair<Int, Int> {
    // The rail is inside CHROME_WIDTH. Reserve another rail-width in the centering budget because the shell
    // shifts left by half its rail to keep the grid centered; this keeps the left screen margin at the column limit.
    val fitColumns =
        (screenWidth - SCREEN_MARGIN * 2 - CHROME_WIDTH - RAIL_CHROME_WIDTH - contentWidth(0) - sidePanelWidth) /
            SLOT_PITCH
    val columns = fitColumns.coerceAtMost(preferredColumns).coerceAtLeast(9)
    val fitRows = (screenHeight - SCREEN_MARGIN * 2 - CHROME_HEIGHT - bottomHeight(contentWidth(columns))) / SLOT_PITCH
    return columns to fitRows
}

internal fun fittedGridSize(
    screenWidth: Int,
    screenHeight: Int,
    sidePanelWidth: Int,
    preferredColumns: Int,
    preferredRows: Int,
    bottomHeight: (contentWidth: Int) -> Int,
): Pair<Int, Int> {
    val (columns, fitRows) =
        availableGridSize(screenWidth, screenHeight, sidePanelWidth, preferredColumns, bottomHeight)
    return columns to fitRows.coerceAtMost(preferredRows).coerceAtLeast(2)
}

internal fun storageUiScale(
    framebufferWidth: Int,
    framebufferHeight: Int,
    guiScale: Int,
    configuredScale: Int,
    autoMinRows: Int,
    sidePanelWidth: Int,
    preferredColumns: Int,
    preferredRows: Int,
    bottomHeight: (contentWidth: Int) -> Int,
): Int {
    val maxScale = guiScale.coerceAtLeast(1)
    if (configuredScale == StorageUiScale.FOLLOW_GAME) return maxScale
    if (configuredScale > 0) {
        val windowMax = maxOf(maxScale, maxWindowScale(framebufferWidth, framebufferHeight))
        return configuredScale.coerceIn(1, windowMax)
    }
    val minRows = minOf(autoMinRows.coerceAtLeast(2), preferredRows).coerceAtLeast(2)
    for (scale in maxScale downTo 1) {
        val (_, fitRows) =
            availableGridSize(
                screenWidth = framebufferWidth / scale,
                screenHeight = framebufferHeight / scale,
                sidePanelWidth = sidePanelWidth,
                preferredColumns = preferredColumns,
                bottomHeight = bottomHeight,
            )
        if (fitRows >= minRows) return scale
    }
    return 1
}

internal typealias StorageAct = (StorageController.() -> Unit) -> Unit

@Composable
private fun StorageView(
    controller: StorageController,
    slots: ComposeMenuSlots<DimensionsNetMenu>,
    layout: StorageLayout,
    pages: BdPageHost<DimensionsNetMenu>,
    workbenches: StorageWorkbenchHost,
    sidePanels: StorageSidePanelHost,
    act: StorageAct,
) {
    val text = layout.text
    val page = rememberPageSelection()
    val settingsOpen = page.settings
    val popovers = remember { BdPopovers() }
    slots.Interaction(enabled = popovers.open == 0)

    val searchFocus = remember { FocusRequester() }
    var searchFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    // 仅在顶层订阅影响窗口尺寸/布局结构的状态；滚轮、搜索文本、分类、右键菜单各自在叶节点订阅，减少重组范围
    val gridColumns by gameState { controller.columns }
    val gridRows by gameState { controller.rows }
    val activePanel by gameState { sidePanels.activeState() }
    val workbenchShown by gameState { controller.workbenchShown }

    LaunchedEffect(page.main) {
        if (!page.main && searchFocused) focusManager.clearFocus()
    }

    LaunchedEffect(activePanel?.openSerial) {
        if (activePanel != null && !page.main) page.open(BdPages.MAIN)
    }

    CompositionLocalProvider(LocalBdPopovers provides popovers) {
        BdScreenFrame {
            val width = contentWidth(gridColumns)
            val lastPanel = remember { arrayOfNulls<ActiveSidePanel>(1) }
            activePanel?.let { lastPanel[0] = it }
            val panelWidth by
                animateIntAsState(
                    activePanel?.totalWidth ?: 0,
                    tween(SIDE_PANEL_MILLIS, easing = FastOutSlowInEasing),
                    label = "side panel",
                )
            val mainAlpha by animateFloatAsState(if (page.main) 1f else 0f, tween(140), label = "side panel fade")

            BdTabbedWindow(
                modifier =
                    slots.areaModifier()
                        .onPointerEvent(PointerEventType.Scroll) { event ->
                            if (event.changes.any { it.isConsumed }) return@onPointerEvent
                            val delta = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                            if (delta != 0f && page.main) act { scrollBy(if (delta > 0) 1 else -1) }
                        }
                        .onPreviewKeyEvent { event ->
                            if (!page.main || popovers.open != 0 || event.key != Key.Tab) return@onPreviewKeyEvent false
                            if (event.type == KeyEventType.KeyDown) {
                                if (searchFocused) focusManager.clearFocus() else searchFocus.requestFocus()
                            }
                            true
                        }
                        .focusProperties {
                            onEnter = {
                                if (
                                    page.main && popovers.open == 0 &&
                                        (requestedFocusDirection == FocusDirection.Next ||
                                            requestedFocusDirection == FocusDirection.Previous)
                                ) {
                                    searchFocus.requestFocus()
                                }
                            }
                        }
                        .focusGroup(),
                width = (CHROME_WIDTH + width + panelWidth).dp,
                header = { StorageHeader(controller, layout) },
                tabs = {
                    BdRailTab(text.storage, selected = page.main, onClick = { page.open(BdPages.MAIN) }) {
                        OreIcon(BdIcons.Storage)
                    }
                    InjectedTabs(pages, page)
                    if (layout.workbenches.isNotEmpty() || layout.showSwitcher) {
                        OreDivider(Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                    }
                    if (layout.workbenches.isNotEmpty()) {
                        val hide = page.main && workbenchShown
                        BdWorkbenchAction(
                            label = if (hide) text.hideWorkbench else text.showWorkbench,
                            onClick = {
                                act { setShowWorkbench(!hide) }
                                page.open(BdPages.MAIN)
                            },
                        )
                    }
                    if (layout.showSwitcher) {
                        BdRailAction(label = text.switcher, onClick = { act { openSwitcher() } }) {
                            OreIcon(BdIcons.SwitchNetwork, shadowColor = Color.Transparent)
                        }
                    }
                },
                pinned = {
                    BdRailTab(text.view, selected = settingsOpen, onClick = { page.open(BdPages.SETTINGS) }) {
                        OreIcon(OreGlyph.Gear)
                    }
                },
            ) {
                BdMainPage(page.main) {
                    StorageToolbar(controller, act, text, width, searchFocus) { searchFocused = it }
                    Spacer(Modifier.height(3.dp))
                    StorageCategoryBar(controller, act, text, width)
                    Spacer(Modifier.height(3.dp))
                    StorageSlotBay(controller, slots, layout.storageStart, gridColumns, gridRows, act, text)
                    WorkbenchAndInventory(controller, workbenchShown, act, slots, layout, workbenches, width)
                    Spacer(Modifier.width((width + panelWidth).dp))
                }
                val panel = lastPanel[0]
                if (panelWidth > 0 && panel != null) {
                    Box(
                        Modifier.matchParentSize()
                            .padding(
                                top = PAGE_PADDING_TOP.dp,
                                bottom = PAGE_PADDING_BOTTOM.dp,
                                end = PAGE_PADDING_X.dp,
                            )
                            .graphicsLayer { alpha = mainAlpha },
                        contentAlignment = Alignment.TopEnd,
                    ) {
                        Box(Modifier.width(panelWidth.dp).fillMaxHeight().clipToBounds()) {
                            Row(
                                Modifier.wrapContentWidth(Alignment.Start, unbounded = true)
                                    .width(panel.totalWidth.dp)
                                    .fillMaxHeight()
                            ) {
                                Spacer(Modifier.width(GAP.dp))
                                OreVerticalDivider()
                                Spacer(Modifier.width(GAP.dp))
                                key(panel.id) {
                                    BdScrollColumn(Modifier.width(panel.contentWidth.dp).fillMaxHeight()) {
                                        with(sidePanels) {
                                            Content(panel.id, shown = activePanel?.id == panel.id && page.main)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                InjectedPages(pages, page)
                BdTabPage(settingsOpen) { StorageViewOptions(controller, act, text, settingsOpen) }
            }
        }
    }
}

@Composable
private fun StorageHeader(controller: StorageController, layout: StorageLayout) {
    val customName by gameState { controller.networkCustomName }
    val networkId by gameState { controller.networkId }
    BdHeader(
        icon = layout.icon,
        title = if (networkId < 0) layout.text.storage else networkHeaderTitle(customName),
        tag = networkHeaderTag(networkId),
    )
}
