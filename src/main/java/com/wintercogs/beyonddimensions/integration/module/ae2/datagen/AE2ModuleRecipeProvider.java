package com.wintercogs.beyonddimensions.integration.module.ae2.datagen;

import appeng.core.definitions.AEBlocks;
import com.wintercogs.beyonddimensions.common.init.BDItems;
import com.wintercogs.beyonddimensions.datagen.util.BDRecipeProvider;
import com.wintercogs.beyonddimensions.integration.OtherModIds;
import com.wintercogs.beyonddimensions.integration.module.ae2.init.AE2ModuleItems;
import net.minecraft.advancements.Advancement;
import net.minecraft.data.recipes.RecipeCategory;
import net.minecraft.data.recipes.RecipeOutput;
import net.minecraft.data.recipes.ShapedRecipeBuilder;
import net.minecraft.data.worldgen.BootstrapContext;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;

import static net.neoforged.neoforge.common.conditions.NeoForgeConditions.itemRegistered;
import static net.neoforged.neoforge.common.conditions.NeoForgeConditions.modLoaded;

public class AE2ModuleRecipeProvider extends BDRecipeProvider
{
    public AE2ModuleRecipeProvider(BootstrapContext<Recipe<?>> recipeOutput, BootstrapContext<Advancement> advancementOutput)
    {
        super(recipeOutput, advancementOutput);
    }

    @Override
    protected void buildRecipes()
    {
        // 联动开关关闭时物品没有注册，配方必须跳过，否则整个世界无法载入
        RecipeOutput compatOutput = this.output.withConditions(
                modLoaded(OtherModIds.AE2),
                itemRegistered(AE2ModuleItems.NET_AE_STORAGE_CELL.getId())
        );

        ShapedRecipeBuilder.shaped(this.items, RecipeCategory.MISC, AE2ModuleItems.NET_AE_STORAGE_CELL)
                .pattern("ABA")
                .pattern("BDB")
                .pattern("CCC")
                .define('A', AEBlocks.QUARTZ_GLASS)
                .define('B', Items.DIAMOND)
                .define('C', BDItems.SPACE_TIME_BAR)
                .define('D', BDItems.SPACE_TIME_STABLE_FRAME)
                .unlockedBy("unlock_net_ae_storage_cell", has(BDItems.SPACE_TIME_BAR.get()))
                .save(compatOutput);
    }
}
