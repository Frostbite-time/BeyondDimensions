package com.wintercogs.beyonddimensions.util;

import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.ICapabilityInvalidationListener;

/**
 * 相邻方块放置、移除、加载或主动作废能力时通知方块实体重新取能力。
 * 世界只弱引用监听器，方块实体要自己持有它
 */
public final class NeighborCapabilityListener implements ICapabilityInvalidationListener
{
    private final BlockEntity owner;
    private final Runnable changed;

    private NeighborCapabilityListener(BlockEntity owner, Runnable changed)
    {
        this.owner = owner;
        this.changed = changed;
    }

    public static NeighborCapabilityListener register(ServerLevel level, BlockEntity owner, Runnable changed)
    {
        NeighborCapabilityListener listener = new NeighborCapabilityListener(owner, changed);
        for (Direction direction : Direction.values())
            level.registerCapabilityListener(owner.getBlockPos().relative(direction), listener);
        return listener;
    }

    @Override
    public boolean onInvalidate()
    {
        if (owner.isRemoved())
            return false;
        changed.run();
        return true;
    }
}
