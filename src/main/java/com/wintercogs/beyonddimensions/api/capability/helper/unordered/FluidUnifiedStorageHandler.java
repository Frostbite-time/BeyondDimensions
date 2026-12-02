package com.wintercogs.beyonddimensions.api.capability.helper.unordered;

import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered.AbstractUnorderedStackHandler.TypeBucket;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.FluidStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.util.BDMath;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.jetbrains.annotations.NotNull;

public class FluidUnifiedStorageHandler implements IFluidHandler
{
    private final UnifiedStorage storage;

    public FluidUnifiedStorageHandler(UnifiedStorage storage)
    {
        this.storage = storage;
    }

    @Override
    public int getTanks()
    {
        int size = storage.getBucket(FluidStackKey.ID).map(TypeBucket::size).orElse(0);
        return storage.isFullSlotsSize() ? size : size + 1;
    }

    @Override
    public @NotNull FluidStack getFluidInTank(int slot)
    {
        if (slot < 0) return FluidStack.EMPTY;
        return storage.getBucket(FluidStackKey.ID)
                .filter(bucket -> slot < bucket.size())
                .map(bucket -> {
                    if (bucket.getOutStack(slot) instanceof FluidStack fluidStack)
                    {
                        if (!fluidStack.isEmpty())
                        {
                            fluidStack.setAmount(BDMath.clampLongToInt(bucket.getAmount(slot)));
                        }
                        return fluidStack;
                    }
                    return FluidStack.EMPTY;
                })
                .orElse(FluidStack.EMPTY);
    }

    @Override
    public int getTankCapacity(int tank)
    {
        return BDMath.clampLongToInt(storage.getSlotCapacity(0));
    }

    @Override
    public boolean isFluidValid(int slot, @NotNull FluidStack fluidStack)
    {
        return true;
    }

    @Override
    public int fill(FluidStack fluidStack, @NotNull FluidAction fluidAction)
    {
        if (fluidStack.isEmpty())
            return 0;
        int allAmount = fluidStack.getAmount();
        try (Tx tx = Tx.openOrNested())
        {
            int inserted = (int) (allAmount - storage.insert(new FluidStackKey(fluidStack), allAmount, tx).amount());
            if (!fluidAction.simulate()) tx.commit();
            return inserted;
        }
    }

    @Override
    public @NotNull FluidStack drain(@NotNull FluidStack fluidStack, FluidAction fluidAction)
    {
        if (fluidStack.isEmpty()) return FluidStack.EMPTY;
        KeyAmount extracted;
        try (Tx tx = Tx.openOrNested())
        {
            extracted = storage.extract(new FluidStackKey(fluidStack), fluidStack.getAmount(), false, tx);
            if (!fluidAction.simulate()) tx.commit();
        }
        if (extracted.isEmpty()) return FluidStack.EMPTY;
        Object out = extracted.toStack();
        return (out instanceof FluidStack result) ? result : FluidStack.EMPTY;
    }

    @Override
    public @NotNull FluidStack drain(int count, FluidAction fluidAction)
    {
        if (count <= 0) return FluidStack.EMPTY;
        return storage.getBucket(FluidStackKey.ID)
                .filter(bucket -> bucket.size() > 0)
                .map(bucket -> bucket.get(0))
                .map(key -> {
                    KeyAmount extracted;
                    try (Tx tx = Tx.openOrNested())
                    {
                        extracted = storage.extract(key, count, false, tx);
                        if (!fluidAction.simulate()) tx.commit();
                    }
                    if (extracted.isEmpty()) return FluidStack.EMPTY;
                    return extracted.toStack() instanceof FluidStack result ? result : FluidStack.EMPTY;
                })
                .orElse(FluidStack.EMPTY);
    }
}
