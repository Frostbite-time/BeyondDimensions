package com.wintercogs.beyonddimensions.common.fluid;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.LiquidBlock;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;

import java.util.function.Supplier;

/**
 * 经验流体。源与流动从 26.4 起是同一种流体的不同状态
 */
public class XpFluid extends BaseFlowingFluid
{
    public XpFluid(Properties properties, Supplier<? extends LiquidBlock> block)
    {
        super(properties, block);
    }

    // 与水的推力相同
    @Override
    public double getFlowScale(Level level)
    {
        return 0.014D;
    }

    @Override
    protected int getDropOff(LevelReader level)
    {
        return 2;
    }
}
