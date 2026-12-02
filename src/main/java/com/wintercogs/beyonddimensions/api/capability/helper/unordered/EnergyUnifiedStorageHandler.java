package com.wintercogs.beyonddimensions.api.capability.helper.unordered;

import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EnergyStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.util.BDMath;
import net.neoforged.neoforge.energy.IEnergyStorage;

public class EnergyUnifiedStorageHandler implements IEnergyStorage
{
    private final UnifiedStorage storage;
    private final boolean receives;
    private final boolean extracts;

    public EnergyUnifiedStorageHandler(UnifiedStorage storage)
    {
        this(storage, true, true);
    }

    /**
     * @param receives 能否向网络存入能量
     * @param extracts 能否从网络取出能量
     */
    public EnergyUnifiedStorageHandler(UnifiedStorage storage, boolean receives, boolean extracts)
    {
        this.storage = storage;
        this.receives = receives;
        this.extracts = extracts;
    }

    @Override
    public int receiveEnergy(int count, boolean simulate)
    {
        if (!receives || count <= 0)
            return 0;
        try (Tx tx = Tx.openOrNested())
        {
            int inserted = (int) (count - storage.insert(EnergyStackKey.INSTANCE, count, tx).amount());
            if (!simulate) tx.commit();
            return inserted;
        }
    }

    @Override
    public int extractEnergy(int count, boolean simulate)
    {
        if (!extracts || count <= 0)
            return 0;
        try (Tx tx = Tx.openOrNested())
        {
            int extracted = (int) storage.extract(EnergyStackKey.INSTANCE, count, false, tx).amount();
            if (!simulate) tx.commit();
            return extracted;
        }
    }

    @Override
    public int getEnergyStored()
    {
        return BDMath.clampLongToInt(storage.getAmountByKey(EnergyStackKey.INSTANCE));
    }

    @Override
    public int getMaxEnergyStored()
    {
        return BDMath.clampLongToInt(storage.getSlotCapacity(0));
    }

    @Override
    public boolean canExtract()
    {
        return extracts;
    }

    @Override
    public boolean canReceive()
    {
        return receives;
    }
}
