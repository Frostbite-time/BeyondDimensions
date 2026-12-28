package com.wintercogs.beyonddimensions.util;

import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.key.impl.FluidStackKey;
import com.wintercogs.beyonddimensions.common.init.BDFluids;
import com.wintercogs.beyonddimensions.common.item.XpExchangeItem;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 网络漏斗与网络磁铁从世界里收取经验与流体
 */
public final class WorldPickup
{
    private WorldPickup()
    {
    }

    /**
     * 把经验球换成经验流体存进网络。原版把同值的经验球合并成一个实体，用 count 记录个数，网络放不下的留在实体里
     */
    public static void storeOrb(UnifiedStorage storage, ExperienceOrb orb)
    {
        if (orb.isRemoved() || orb.getValue() <= 0 || orb.count <= 0)
            return;
        FluidStackKey xp = new FluidStackKey(new FluidStack(BDFluids.XP_FLUID.source(), 1));
        long perOrb = (long) orb.getValue() * XpExchangeItem.getConversionRate();
        long all = perOrb * orb.count;
        long fits = (all - storage.insert(xp, all, true).amount()) / perOrb;
        // 规则可能只按固定的份数接收，取整之后要再确认一次
        if (fits <= 0L || !storage.insert(xp, fits * perOrb, true).isEmpty())
            return;
        orb.count -= (int) fits;
        if (orb.count <= 0)
            orb.discard();
        storage.insert(xp, fits * perOrb, false);
    }

    /**
     * 取走这一格的流体，返回是否取走了；有的方块拒绝被桶装走，例如含水的屏障
     */
    public static boolean takeFluid(Level level, BlockPos pos)
    {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof BucketPickup pickup && !(state.getBlock() instanceof LiquidBlock))
            return !pickup.pickupBlock(null, level, pos, state).isEmpty();
        return level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL_IMMEDIATE);
    }
}
