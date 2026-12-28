package com.wintercogs.beyonddimensions.common.init;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.material.Fluid;

public class BDTags
{
    public static final TagKey<Fluid> C_EXPERIENCE =
            TagKey.create(Registries.FLUID, Identifier.fromNamespaceAndPath("c", "experience"));
}
