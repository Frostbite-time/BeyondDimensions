package com.wintercogs.beyonddimensions.client.ui.storage.extension

import com.wintercogs.beyonddimensions.client.ui.storage.section.LABEL_HEIGHT

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.wintercogs.beyonddimensions.api.ui.storage.*
import com.wintercogs.beyonddimensions.client.ui.base.BdPopoverGuard
import com.wintercogs.beyonddimensions.client.ui.base.tr
import com.wintercogs.beyonddimensions.client.ui.component.BdSlot
import com.wintercogs.beyonddimensions.client.ui.component.BdSlotGrid
import com.wintercogs.beyonddimensions.client.ui.component.SLOT_PITCH
import com.wintercogs.beyonddimensions.client.ui.component.bdWheelStep
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu
import com.wintercogs.beyonddimensions.common.menu.widget.AnvilWidget
import com.wintercogs.beyonddimensions.common.menu.widget.SmithingWidget
import com.wintercogs.beyonddimensions.common.menu.widget.StonecutterWidget
import com.wintercogs.beyonddimensions.config.ClientConfigRuntime
import com.wintercogs.beyonddimensions.integration.ModPresence
import com.wintercogs.beyonddimensions.integration.OtherModIds
import com.wintercogs.beyonddimensions.integration.module.polymorph.ComposeRecipeChoices
import dev.compixel.forge.drawing.NativeRefresh
import dev.compixel.forge.item.ItemIcon
import dev.compixel.forge.item.MinecraftItemIcon
import dev.compixel.host.gameState
import dev.compixel.ui.ore.button.OreButton
import dev.compixel.ui.ore.button.OreButtonStyle
import dev.compixel.ui.ore.display.OreBadge
import dev.compixel.ui.ore.display.OreGlyph
import dev.compixel.ui.ore.display.OreIcon
import dev.compixel.ui.ore.display.OreText
import dev.compixel.ui.ore.display.OreTone
import dev.compixel.ui.ore.input.OreTextField
import dev.compixel.ui.ore.inventory.OreSlotGroup
import dev.compixel.ui.ore.layout.OreSurface
import dev.compixel.ui.ore.layout.OreSurfaceStyle
import dev.compixel.ui.ore.overlay.OreMenu
import dev.compixel.ui.ore.overlay.OreMenuItem
import dev.compixel.ui.ore.overlay.OreTooltip
import dev.compixel.ui.ore.overlay.OreTooltipMode
import dev.compixel.ui.ore.scroll.OreScrollbar
import dev.compixel.ui.ore.scroll.OreScrollbarStyle
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.ore.theme.OreSounds
import dev.compixel.ui.ore.theme.OreTheme
import dev.compixel.ui.theme.LocalSoundPlayer
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.inventory.AnvilMenu
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.SmithingTemplateItem

private const val RESULT_BOX = SLOT_PITCH + 4
private const val ARROW = 6 + 10 + 6
private const val CAPTION_HEIGHT = 10
private const val ANVIL_FIELD_HEIGHT = 16
private const val STONECUTTER_SCROLLBAR = 6

internal fun sendWorkbenchPreference(menu: DimensionsNetMenu) =
    menu.commands().preference(ClientConfigRuntime.craftingReturnToStorage, ClientConfigRuntime.craftingKeepGrid)

@Composable
private fun WorkbenchArrow() {
    Spacer(Modifier.width(6.dp))
    OreIcon(
        OreGlyph.ArrowRight,
        Modifier.size(10.dp),
        color = OreTheme.colors[OreColors.indicator],
        shadowColor = Color.Transparent,
    )
    Spacer(Modifier.width(6.dp))
}

/** 产物槽：单层强调细边标识产出位 */
@Composable
private fun ResultSlot(scope: StorageWorkbenchScope, id: Int) {
    Box(Modifier.border(1.dp, OreTheme.colors[OreColors.indicator]).padding(1.dp)) {
        BdSlot(scope.slots, id)
    }
}

// —— 合成台 ——

internal object CraftingWorkbench : StorageWorkbench {
    override fun title(context: StorageWorkbenchContext): Component =
        Component.translatable("ui.beyonddimensions.storage.workbench.crafting")

    override fun size(context: StorageWorkbenchContext) =
        StorageWorkbenchSize(StorageWorkbenches.MAX_WIDTH, 3 * SLOT_PITCH)

    private fun recipeChoices(context: StorageWorkbenchContext) =
        context.remember("recipe_choices") {
            if (ModPresence.isLoaded(OtherModIds.POLYMORPH)) ComposeRecipeChoices() else null
        }

    @Composable
    override fun Actions(context: StorageWorkbenchContext, scope: StorageWorkbenchScope) {
        val clear = remember(context) { context.remember("clear") { WorkbenchClearText() } }
        val recipeLabel =
            remember(context) { context.remember("recipe_label") { tr("ui.beyonddimensions.crafting.recipe") } }
        val choices by gameState(keys = arrayOf(context)) {
            recipeChoices(context)?.snapshot(context.menu).orEmpty()
        }
        if (choices.size > 1) {
            RecipeChooser(choices, recipeLabel) { id ->
                scope.gameThread.post { recipeChoices(context)?.select(context.menu, id) }
            }
            Spacer(Modifier.width(3.dp))
        }
        WorkbenchClearButtons(clear) { toStorage ->
            scope.gameThread.post { context.clearItems(toStorage) }
        }
    }

    @Composable
    override fun Content(context: StorageWorkbenchContext, scope: StorageWorkbenchScope) {
        val (grid, result) =
            remember(context) {
                val crafting = context.menu.crafting()
                (crafting.gridStart() until crafting.gridEnd()).toList() to crafting.resultSlot()
            }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BdSlotGrid(scope.slots, grid, 3)
            WorkbenchArrow()
            ResultSlot(scope, result)
        }
    }
}

@Composable
private fun RecipeChooser(choices: List<ComposeRecipeChoices.Choice>, label: String, onChoose: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    BdPopoverGuard(open)
    Box {
        OreButton(
            onClick = { open = !open },
            modifier = Modifier.height(LABEL_HEIGHT.dp),
            style = OreButtonStyle.Ghost,
            selected = open,
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
        ) {
            OreText(label, style = OreTheme.typography.label, maxLines = 1)
            OreBadge(choices.size.toString(), tone = OreTone.Primary)
            OreIcon(if (open) OreGlyph.ChevronUp else OreGlyph.ChevronDown, Modifier.size(8.dp))
        }
        OreMenu(
            expanded = open,
            onDismissRequest = { open = false },
            items =
                choices.map { choice ->
                    OreMenuItem(id = choice.id(), label = choice.label()) {
                        onChoose(choice.id())
                    }
                },
        )
    }
}

// —— 铁砧 ——

private class AnvilInput {
    var stack: ItemStack = ItemStack.EMPTY
    var serial = 0
}

internal object AnvilWorkbench : StorageWorkbench {
    private const val WIDTH = 132

    override fun title(context: StorageWorkbenchContext): Component = Component.translatable("block.minecraft.anvil")

    override fun size(context: StorageWorkbenchContext) =
        StorageWorkbenchSize(WIDTH, RESULT_BOX + 3 + ANVIL_FIELD_HEIGHT + 2 + CAPTION_HEIGHT)

    @Composable
    override fun Actions(context: StorageWorkbenchContext, scope: StorageWorkbenchScope) {
        val clear = remember(context) { context.remember("clear") { WorkbenchClearText() } }
        WorkbenchClearButtons(clear) { toStorage ->
            scope.gameThread.post { context.clearItems(toStorage) }
        }
    }

    @Composable
    override fun Content(context: StorageWorkbenchContext, scope: StorageWorkbenchScope) {
        val colors = OreTheme.colors
        val (inputSlot, additionSlot, resultSlot) =
            remember(context) {
                val anvil = checkNotNull(context.menu.widget(AnvilWidget::class.java))
                Triple(anvil.inputStart(), anvil.inputStart() + 1, anvil.resultSlot())
            }
        val inputName by gameState(keys = arrayOf(context)) {
            val anvil = checkNotNull(context.menu.widget(AnvilWidget::class.java))
            val input = context.remember("input") { AnvilInput() }
            val stack = context.menu.slots[inputSlot].item
            if (!ItemStack.isSameItemSameComponents(stack, input.stack)) {
                input.stack = stack.copy()
                input.serial++
            }
            input.serial to anvil.name()
        }
        val costState by gameState(keys = arrayOf(context)) {
            val anvil = checkNotNull(context.menu.widget(AnvilWidget::class.java))
            val result = context.menu.slots[resultSlot]
            val cost = anvil.cost()
            when {
                cost <= 0 -> null to true
                cost >= 40 && !context.player.abilities.instabuild ->
                    Component.translatable("container.repair.expensive").string to false
                !result.hasItem() -> null to true
                else -> Component.translatable("container.repair.cost", cost).string to result.mayPickup(context.player)
            }
        }
        var name by remember(inputName.first) { mutableStateOf(inputName.second) }
        Column(Modifier.width(WIDTH.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BdSlot(scope.slots, inputSlot)
                Spacer(Modifier.width(3.dp))
                OreIcon(OreGlyph.Plus, Modifier.size(8.dp), color = colors[OreColors.mutedText], shadowColor = Color.Transparent)
                Spacer(Modifier.width(3.dp))
                BdSlot(scope.slots, additionSlot)
                WorkbenchArrow()
                ResultSlot(scope, resultSlot)
            }
            Spacer(Modifier.height(3.dp))
            OreTextField(
                value = name,
                onValueChange = { text ->
                    if (text.length <= AnvilMenu.MAX_NAME_LENGTH) {
                        name = text
                        scope.gameThread.post {
                            val anvil = context.menu.widget(AnvilWidget::class.java) ?: return@post
                            anvil.rename(text)
                            context.request(AnvilWidget.RENAME, text)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(2.dp))
            OreText(
                costState.first.orEmpty(),
                color = if (costState.second) colors[OreColors.success] else colors[OreColors.danger],
                style = OreTheme.typography.caption,
                maxLines = 1,
            )
        }
    }
}

// —— 锻造台 ——

private val TEMPLATE_UNDERLAYS =
    listOf(
        ResourceLocation.withDefaultNamespace("item/empty_slot_smithing_template_armor_trim"),
        ResourceLocation.withDefaultNamespace("item/empty_slot_smithing_template_netherite_upgrade"),
    )

private const val UNDERLAY_TICKS = 30

private fun underlayIcon(sprite: ResourceLocation) =
    ItemIcon.drawn(
        "Smithing slot underlay $sprite",
        { graphics ->
            graphics.blit(0, 0, 0, 16, 16, Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(sprite))
        },
        NativeRefresh.STATIC,
    )

internal object SmithingWorkbench : StorageWorkbench {
    override fun title(context: StorageWorkbenchContext): Component =
        Component.translatable("block.minecraft.smithing_table")

    override fun size(context: StorageWorkbenchContext) =
        StorageWorkbenchSize(3 * SLOT_PITCH + ARROW + RESULT_BOX, RESULT_BOX)

    @Composable
    override fun Actions(context: StorageWorkbenchContext, scope: StorageWorkbenchScope) {
        val clear = remember(context) { context.remember("clear") { WorkbenchClearText() } }
        WorkbenchClearButtons(clear) { toStorage ->
            scope.gameThread.post { context.clearItems(toStorage) }
        }
    }

    @Composable
    override fun Content(context: StorageWorkbenchContext, scope: StorageWorkbenchScope) {
        val (inputs, resultSlot) =
            remember(context) {
                val smithing = checkNotNull(context.menu.widget(SmithingWidget::class.java))
                (smithing.inputStart() until smithing.resultSlot()).toList() to smithing.resultSlot()
            }
        val underlays by gameState(keys = arrayOf(context)) {
            val slots = context.menu.slots
            val template = slots[inputs.first()].item.item as? SmithingTemplateItem
            val sprites =
                listOf(
                    TEMPLATE_UNDERLAYS,
                    template?.baseSlotEmptyIcons.orEmpty(),
                    template?.additionalSlotEmptyIcons.orEmpty(),
                )
            val step = (context.player.level().gameTime / UNDERLAY_TICKS).toInt()
            val icons = context.remember("underlays") { HashMap<ResourceLocation, ItemIcon>() }
            inputs.mapIndexed { index, id ->
                val choices = sprites[index]
                if (choices.isEmpty() || slots[id].hasItem()) return@mapIndexed null
                val sprite = choices[Math.floorMod(step, choices.size)]
                icons.getOrPut(sprite) { underlayIcon(sprite) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OreSlotGroup {
                Row {
                    inputs.forEachIndexed { index, id ->
                        BdSlot(scope.slots, id, underlay = underlays[index])
                    }
                }
            }
            WorkbenchArrow()
            ResultSlot(scope, resultSlot)
        }
    }
}

// —— 切石机 ——

@Immutable
internal data class RecipeOption(val icon: ItemIcon, val name: String)

internal object StonecutterWorkbench : StorageWorkbench {
    private const val COLUMNS = 4
    private const val ROWS = 3

    override fun title(context: StorageWorkbenchContext): Component =
        Component.translatable("block.minecraft.stonecutter")

    override fun size(context: StorageWorkbenchContext) =
        StorageWorkbenchSize(
            SLOT_PITCH + 5 + COLUMNS * SLOT_PITCH + 2 + STONECUTTER_SCROLLBAR + ARROW + RESULT_BOX,
            ROWS * SLOT_PITCH,
        )

    @Composable
    override fun Actions(context: StorageWorkbenchContext, scope: StorageWorkbenchScope) {
        val clear = remember(context) { context.remember("clear") { WorkbenchClearText() } }
        WorkbenchClearButtons(clear) { toStorage ->
            scope.gameThread.post { context.clearItems(toStorage) }
        }
    }

    @Composable
    override fun Content(context: StorageWorkbenchContext, scope: StorageWorkbenchScope) {
        val (inputSlot, resultSlot) =
            remember(context) {
                val stonecutter = checkNotNull(context.menu.widget(StonecutterWidget::class.java))
                stonecutter.inputStart() to stonecutter.resultSlot()
            }
        val recipes by gameState(keys = arrayOf(context)) {
            val stonecutter = checkNotNull(context.menu.widget(StonecutterWidget::class.java))
            val registries = context.player.level().registryAccess()
            val options = context.remember("options") { HashMap<ResourceLocation, RecipeOption>() }
            stonecutter.recipes().map { recipe ->
                options.getOrPut(recipe.id()) {
                    val product = recipe.value().getResultItem(registries)
                    RecipeOption(ItemIcon.snapshot(product), product.hoverName.string)
                }
            }
        }
        val selected by gameState(keys = arrayOf(context)) {
            checkNotNull(context.menu.widget(StonecutterWidget::class.java)).selected()
        }
        val height = (ROWS * SLOT_PITCH).dp
        Row(verticalAlignment = Alignment.CenterVertically) {
            BdSlot(scope.slots, inputSlot)
            Spacer(Modifier.width(5.dp))
            val scroll = remember(recipes) { ScrollState(0) }
            OreSurface(
                Modifier.size((COLUMNS * SLOT_PITCH).dp, height).bdWheelStep(scroll, SLOT_PITCH.dp),
                style = OreSurfaceStyle.Recessed,
            ) {
                Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                    for (row in recipes.indices.chunked(COLUMNS)) {
                        Row {
                            for (index in row) {
                                RecipeCell(recipes[index], index == selected) {
                                    scope.gameThread.post {
                                        val stonecutter =
                                            context.menu.widget(StonecutterWidget::class.java) ?: return@post
                                        stonecutter.select(context.player, index)
                                        context.request(StonecutterWidget.SELECT, index)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.width(2.dp))
            OreScrollbar(scroll, Modifier.height(height), style = OreScrollbarStyle.Minimal)
            WorkbenchArrow()
            ResultSlot(scope, resultSlot)
        }
    }
}

@Composable
private fun RecipeCell(option: RecipeOption, selected: Boolean, onClick: () -> Unit) {
    val colors = OreTheme.colors
    val soundPlayer = LocalSoundPlayer.current
    val itemSound = OreTheme.sounds[OreSounds.item]
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    OreTooltip(option.name, mode = OreTooltipMode.Immediate) {
        Box(
            Modifier.size(SLOT_PITCH.dp)
                .then(
                    when {
                        selected -> Modifier.background(colors[OreColors.primaryContainer]).border(1.dp, colors[OreColors.indicator])
                        hovered -> Modifier.background(colors[OreColors.rowHover])
                        else -> Modifier
                    }
                )
                .clickable(interaction, indication = null, enabled = !selected, role = Role.Button) {
                    onClick()
                    soundPlayer.play(itemSound)
                },
            contentAlignment = Alignment.Center,
        ) {
            MinecraftItemIcon(option.icon, Modifier.size(16.dp))
        }
    }
}
