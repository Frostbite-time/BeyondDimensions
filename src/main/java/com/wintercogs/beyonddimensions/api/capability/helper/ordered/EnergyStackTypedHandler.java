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
        return Tx.runInt(simulate, tx -> (int) handlerStorage.insertAmount(EnergyStackKey.INSTANCE, count, tx));
    }

    @Override
    public int extractEnergy(int count, boolean simulate)
    {
        if (count <= 0) return 0;
        return Tx.runInt(simulate, tx -> (int) handlerStorage.extract(EnergyStackKey.INSTANCE, count, false, tx).amount());
    }

    @Override
    public int getEnergyStored()
    {
        SlotBucket bucket = handlerStorage.getBucketRaw(EnergyStackKey.ID);
        if (bucket == null) return 0;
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
    }

    @Override
    public int getMaxEnergyStored()
    {
        long sumSlot = 0L;
        long cap = Math.min(EnergyStackKey.INSTANCE.getVanillaMaxStackSize(), handlerStorage.getSlotCapacity(0));

        SlotBucket energyBucket = handlerStorage.getBucketRaw(EnergyStackKey.ID);
        if (energyBucket != null)
        {
            sumSlot += energyBucket.size();
        }

        SlotBucket emptyBucket = handlerStorage.getBucketRaw(EmptyStackKey.INSTANCE);
        if (emptyBucket != null)
        {
            sumSlot += emptyBucket.size();
        }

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
