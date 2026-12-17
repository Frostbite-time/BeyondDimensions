package com.wintercogs.beyonddimensions.datagen.util;

import net.minecraft.core.HolderLookup;
import net.minecraft.data.PackOutput;
import net.minecraft.data.recipes.RecipeProvider;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.common.conditions.IConditionBuilder;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.CompletableFuture;

public abstract class BDRecipeProvider extends RecipeProvider implements IConditionBuilder
{
    public BDRecipeProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> registries)
    {
        super(output, registries);
    }

    protected ICondition itemExists(ResourceLocation id)
    {
        return itemExists(id.getNamespace(), id.getPath());
    }

    @Override
    public abstract @NotNull String getName();
}
