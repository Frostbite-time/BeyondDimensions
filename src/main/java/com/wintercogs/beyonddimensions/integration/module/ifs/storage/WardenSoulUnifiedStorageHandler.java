package com.wintercogs.beyonddimensions.integration.module.ifs.storage;

import com.buuz135.industrialforegoingsouls.capabilities.ISoulHandler;
import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.util.BDMath;

public class WardenSoulUnifiedStorageHandler implements ISoulHandler
{

    private UnifiedStorage storage;

    public WardenSoulUnifiedStorageHandler(UnifiedStorage storage)
    {
        this.storage = storage;
    }


    @Override
    public int getSoulTanks()
    {
        return storage.getBucket(WardenSoulStackKey.ID)
                .map(list -> storage.isFullSlotsSize() ? list.size() : list.size() + 1)
                .orElse(storage.isFullSlotsSize() ? 0 : 1);
    }

    @Override
    public int getSoulInTank(int slot)
    {
        return storage.getBucket(WardenSoulStackKey.ID)
                .filter(slots -> slot >= 0 && slot < slots.size())
                .map(slots -> slots.get(slot))
                .map(key -> {
                    KeyAmount keyAmount = storage.getStackByKey(key);
                    return BDMath.clampLongToInt(keyAmount.amount());
                })
                .orElse(0);
    }

    @Override
    public int getTankCapacity(int slot)
    {
        return BDMath.clampLongToInt(storage.getSlotCapacity(0));
    }

    // 以下输入一个int进行交互，返回值不会大于int，因此强制转换是安全的
    // 返回插入量
    @Override
    public int fill(int amount, Action action)
    {
        if (amount <= 0) return 0;
        return Tx.runInt(action.simulate(), tx -> (int) (amount - storage.insert(WardenSoulStackKey.INSTANCE, amount, tx).amount()));
    }

    // 返回提取量
    @Override
    public int drain(int amount, Action action)
    {
        return Tx.runInt(action.simulate(), tx -> (int) storage.extract(WardenSoulStackKey.INSTANCE, amount, false, tx).amount());
    }
}
