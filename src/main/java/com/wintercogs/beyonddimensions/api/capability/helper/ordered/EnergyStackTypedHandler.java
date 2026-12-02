package com.wintercogs.beyonddimensions.api.capability.helper.ordered;

import com.wintercogs.beyonddimensions.api.storage.handler.impl.ordered.StackHandler;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.ordered.StackHandler.SlotBucket;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EnergyStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.util.BDMath;
import net.neoforged.neoforge.energy.IEnergyStorage;

public class EnergyStackTypedHandler implements IEnergyStorage
{
    private final StackHandler handlerStorage;

    public EnergyStackTypedHandler(StackHandler handlerStorage)
    {
        this.handlerStorage = handlerStorage;
    }

    @Override
    public int receiveEnergy(int count, boolean simulate)
    {
        if (count <= 0) return 0;
        try (Tx tx = Tx.openOrNested())
        {
            int inserted = (int) (count - handlerStorage.insert(EnergyStackKey.INSTANCE, count, tx).amount());
            if (!simulate) tx.commit();
            return inserted;
        }
    }

    @Override
    public int extractEnergy(int count, boolean simulate)
    {
        if (count <= 0) return 0;
        try (Tx tx = Tx.openOrNested())
        {
            int extracted = (int) handlerStorage.extract(EnergyStackKey.INSTANCE, count, false, tx).amount();
            if (!simulate) tx.commit();
            return extracted;
        }
    }

    @Override
    public int getEnergyStored()
    {
        return handlerStorage.getBucket(EnergyStackKey.ID).map(bucket -> {
            long sum = 0L;
            final int n = bucket.size();
            for (int i = 0; i < n; i++)
            {
                long amt = handlerStorage.getAmountBySlot(bucket.get(i));
                if (amt <= 0) continue;

                long remain = (long) Integer.MAX_VALUE - sum;
                if (amt >= remain)
                {
                    return Integer.MAX_VALUE;
                }
                sum += amt;
            }
            return (int) sum;
        }).orElse(0);
    }

    @Override
    public int getMaxEnergyStored()
    {
        long cap = Math.min(EnergyStackKey.INSTANCE.getVanillaMaxStackSize(), handlerStorage.getSlotCapacity(0));
        long sumSlot = (long) handlerStorage.getBucket(EnergyStackKey.ID).map(SlotBucket::size).orElse(0)
                + handlerStorage.getBucket(EmptyStackKey.INSTANCE).map(SlotBucket::size).orElse(0);
        return BDMath.clampLongToInt(sumSlot * cap);
    }

    @Override
    public boolean canExtract()
    {
        return true;
    }

    @Override
    public boolean canReceive()
    {
        return true;
    }
}
