package com.wintercogs.beyonddimensions.common.block.entity;

import com.wintercogs.beyonddimensions.api.machine.MachineType;
import com.wintercogs.beyonddimensions.common.init.BDBlockEntities;
import com.wintercogs.beyonddimensions.common.init.BDMachineTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

public class NetFurnaceBlockEntity extends BaseNetFurnaceBlockEntity<SmeltingRecipe>
{
    public NetFurnaceBlockEntity(BlockPos pos, BlockState blockState)
    {
        super(BDBlockEntities.NET_FURNACE_BLOCK_ENTITY.get(), pos, blockState, RecipeType.SMELTING, Component.translatable("menu.title.beyonddimensions.furnace_menu"));
    }

    @Override
    protected Block vanillaCounterpart()
    {
        return Blocks.FURNACE;
    }

    @Override
    public MachineType machineType()
    {
        return BDMachineTypes.NET_FURNACE.get();
    }
}
