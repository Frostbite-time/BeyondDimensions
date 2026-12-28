package com.wintercogs.beyonddimensions.api.capability.helper.ordered;

import com.wintercogs.beyonddimensions.api.storage.handler.impl.StackHandler;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EnergyStackKey;
import com.wintercogs.beyonddimensions.util.BDMath;
import net.neoforged.neoforge.transfer.TransferPreconditions;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import org.jetbrains.annotations.NotNull;

/**
 * 将 {@link StackHandler} 中的能量暴露为 {@link EnergyHandler}，支持事务回滚
 */
public class EnergyStackTypedHandler implements EnergyHandler
{
    private final StackHandler handlerStorage;

    public EnergyStackTypedHandler(StackHandler handlerStorage)
    {
        this.handlerStorage = handlerStorage;
    }

    @Override
    public long getAmountAsLong()
    {
        return handlerStorage.getBucket(EnergyStackKey.ID)
                .map(bucket -> {
                    long sum = 0L;
                    int n = bucket.size();
                    for (int i = 0; i < n; i++)
                    {
                        int slot = bucket.get(i);
                        long amt = handlerStorage.getStackBySlot(slot).amount();
                        if (amt <= 0L) continue;

                        long remain = Long.MAX_VALUE - sum;
                        if (amt >= remain)
                        {
                            return Long.MAX_VALUE;
                        }
                        sum += amt;
                    }
                    return sum;
                })
                .orElse(0L);
    }

    @Override
    public long getCapacityAsLong()
    {
        long sum = 0L;
        long perSlotByType = EnergyStackKey.INSTANCE.getVanillaMaxStackSize();

        var energyBucketOpt = handlerStorage.getBucket(EnergyStackKey.ID);
        if (energyBucketOpt.isPresent())
        {
            var bucket = energyBucketOpt.get();
            for (int i = 0; i < bucket.size(); i++)
            {
                int slot = bucket.get(i);
                long cap = Math.max(0L, Math.min(perSlotByType, handlerStorage.getSlotCapacity(slot)));
                long remain = Long.MAX_VALUE - sum;
                if (cap >= remain) return Long.MAX_VALUE;
                sum += cap;
            }
        }

        var emptyBucketOpt = handlerStorage.getBucket(EmptyStackKey.INSTANCE);
        if (emptyBucketOpt.isPresent())
        {
            var bucket = emptyBucketOpt.get();
            for (int i = 0; i < bucket.size(); i++)
            {
                int slot = bucket.get(i);
                long cap = Math.max(0L, Math.min(perSlotByType, handlerStorage.getSlotCapacity(slot)));
                long remain = Long.MAX_VALUE - sum;
                if (cap >= remain) return Long.MAX_VALUE;
                sum += cap;
            }
        }

        return sum;
    }

    /**
     * 先并入已有的能量，再使用空槽位；只记录实际改变的槽位
     */
    @Override
    public int insert(int amount, @NotNull TransactionContext transaction)
    {
        TransferPreconditions.checkNonNegative(amount);

        int inserted = insertInto(amount, false, transaction);
        return inserted + insertInto(amount - inserted, true, transaction);
    }

    private int insertInto(int amount, boolean emptySlots, TransactionContext transaction)
    {
        int left = amount;
        for (int slot = 0; slot < handlerStorage.getSlots() && left > 0; slot++)
        {
            KeyAmount content = handlerStorage.getStackBySlot(slot);
            if (emptySlots ? !content.isEmpty() : !(content.key() instanceof EnergyStackKey)) continue;
            if (handlerStorage.insert(slot, EnergyStackKey.INSTANCE, left, true).amount() >= left) continue;

            handlerStorage.recordSlot(slot, transaction);
            left = BDMath.clampLongToInt(handlerStorage.insert(slot, EnergyStackKey.INSTANCE, left, false).amount());
        }
        return amount - left;
    }

    @Override
    public int extract(int amount, @NotNull TransactionContext transaction)
    {
        TransferPreconditions.checkNonNegative(amount);

        int left = amount;
        for (int slot = 0; slot < handlerStorage.getSlots() && left > 0; slot++)
        {
            KeyAmount content = handlerStorage.getStackBySlot(slot);
            if (content.isEmpty() || !(content.key() instanceof EnergyStackKey)) continue;
            if (handlerStorage.extract(slot, left, true).amount() <= 0L) continue;

            handlerStorage.recordSlot(slot, transaction);
            left -= BDMath.clampLongToInt(handlerStorage.extract(slot, left, false).amount());
        }
        return amount - left;
    }
}
