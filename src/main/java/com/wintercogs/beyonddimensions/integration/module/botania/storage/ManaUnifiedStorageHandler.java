package com.wintercogs.beyonddimensions.integration.module.botania.storage;

import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.api.util.CapCtx;
import com.wintercogs.beyonddimensions.util.BDMath;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.UnknownNullability;
import vazkii.botania.api.internal.ManaBurst;
import vazkii.botania.api.mana.ManaCollector;
import vazkii.botania.api.mana.ManaPool;
import vazkii.botania.api.mana.spark.ManaSparkAttachable;

// 默认实现作为魔力收集器-可以从产能花收集魔力
public class ManaUnifiedStorageHandler implements ManaCollector, ManaPool, ManaSparkAttachable
{
    private final UnifiedStorage storage;
    private final Level level;
    private final BlockPos pos;

    public ManaUnifiedStorageHandler(UnifiedStorage storage, CapCtx ctx)
    {
        this.storage = storage;
        this.level = ctx.level();
        this.pos = ctx.pos();
    }

    public UnifiedStorage getStorage()
    {
        return storage;
    }

    @Override
    public @UnknownNullability Level getManaReceiverLevel()
    {
        return level;
    }

    @Override
    public @NotNull BlockPos getManaReceiverPos()
    {
        return pos;
    }

    public long getActualCurrentMana()
    {
        return storage.getStackByKey(ManaStackKey.INSTANCE).amount();
    }

    public long getActualMaxMana()
    {
        return storage.getSlotCapacity(0);
    }

    @Override
    public int getCurrentMana()
    {
        return BDMath.clampLongToInt(getActualCurrentMana());
    }

    @Override
    public boolean isFull()
    {
        // 尽可能轻量的方式来检查
        long currentMana = getActualCurrentMana();
        if (currentMana >= storage.getSlotCapacity()) return true;
        return currentMana == 0L && !storage.hasStack(ManaStackKey.INSTANCE) && storage.isFullSlotsSize();
    }

    @Override
    public void receiveMana(int mana)
    {
        if (mana > 0)
            Tx.commitVoid(tx -> storage.insert(ManaStackKey.INSTANCE, mana, tx));
        else if (mana < 0)
            Tx.commitVoid(tx -> storage.extract(ManaStackKey.INSTANCE, -mana, false, tx));
    }

    @Override
    public boolean canReceiveManaFromBursts()
    {
        return true;
    }

    @Override
    public void onClientDisplayTick()
    {
        // 不改变渲染
    }

    @Override
    public float getManaYieldMultiplier(@NotNull ManaBurst burst)
    {
        return 1f; // 始终完整接收所有脉冲
    }

    @Override
    public boolean isOutputtingPower()
    {
        return true;
    }

    @Override
    public int getMaxMana()
    {
        return BDMath.clampLongToInt(storage.getSlotCapacity(0));
    }

    @Override
    public boolean canAttachSpark(@NotNull ItemStack stack)
    {
        return true;
    }

    @Override
    public int getAvailableSpaceForMana()
    {
        return getMaxMana() - getCurrentMana();
    }

    @Override
    public boolean areIncomingTransfersDone()
    {
        return isFull();
    }
}
