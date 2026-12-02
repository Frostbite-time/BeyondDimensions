package com.wintercogs.beyonddimensions.api.capability.helper.ordered;

import com.wintercogs.beyonddimensions.api.storage.handler.impl.ordered.StackHandler;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.ordered.StackHandler.SlotBucket;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.FluidStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.util.BDMath;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.jetbrains.annotations.NotNull;

public class FluidStackTypedHandler implements IFluidHandler
{
    private static final ResourceLocation FLUID_TYPE = FluidStackKey.ID;

    private final StackHandler handlerStorage;

    public FluidStackTypedHandler(StackHandler handlerStorage)
    {
        this.handlerStorage = handlerStorage;
    }

    private int resolveFluidSlot(int visibleSlot)
    {
        if (visibleSlot < 0) return -1;
        return handlerStorage.getBucket(FLUID_TYPE)
                .filter(bucket -> visibleSlot < bucket.size())
                .map(bucket -> bucket.get(visibleSlot))
                .orElse(-1);
    }

    @Override
    public int getTanks()
    {
        return handlerStorage.getBucket(FLUID_TYPE).map(SlotBucket::size).orElse(0)
                + handlerStorage.getBucket(EmptyStackKey.INSTANCE).map(SlotBucket::size).orElse(0);
    }

    @Override
    public @NotNull FluidStack getFluidInTank(int slot)
    {
        int actualIndex = resolveFluidSlot(slot);
        if (actualIndex < 0) return FluidStack.EMPTY;

        IStackKey<?> key = handlerStorage.getKeyBySlot(actualIndex);
        if (key == EmptyStackKey.INSTANCE) return FluidStack.EMPTY;

        int shown = BDMath.clampLongToInt(handlerStorage.getAmountBySlot(actualIndex));
        if (shown <= 0) return FluidStack.EMPTY;

        Object cached = handlerStorage.getOutStackByKey(key);
        if (!(cached instanceof FluidStack fluid) || fluid.isEmpty()) return FluidStack.EMPTY;

        fluid.setAmount(shown);
        return fluid;
    }

    @Override
    public int getTankCapacity(int tank)
    {
        return 64000;
    }

    @Override
    public boolean isFluidValid(int tank, @NotNull FluidStack fluidStack)
    {
        return true;
    }

    @Override
    public int fill(FluidStack fluidStack, @NotNull FluidAction action)
    {
        if (fluidStack.isEmpty()) return 0;
        int requested = fluidStack.getAmount();
        try (Tx tx = Tx.openOrNested())
        {
            int filled = BDMath.clampLongToInt(requested - handlerStorage.insert(new FluidStackKey(fluidStack), requested, tx).amount());
            if (!action.simulate()) tx.commit();
            return filled;
        }
    }

    @Override
    public @NotNull FluidStack drain(FluidStack fluidStack, FluidAction action)
    {
        if (fluidStack.isEmpty()) return FluidStack.EMPTY;
        KeyAmount taken;
        try (Tx tx = Tx.openOrNested())
        {
            taken = handlerStorage.extract(new FluidStackKey(fluidStack), fluidStack.getAmount(), false, tx);
            if (!action.simulate()) tx.commit();
        }
        if (taken.isEmpty()) return FluidStack.EMPTY;
        Object out = taken.toStack();
        return (out instanceof FluidStack fs) ? fs : FluidStack.EMPTY;
    }

    @Override
    public @NotNull FluidStack drain(int amount, FluidAction action)
    {
        if (amount <= 0) return FluidStack.EMPTY;

        int firstSlot = handlerStorage.getBucket(FLUID_TYPE)
                .filter(bucket -> bucket.size() > 0)
                .map(bucket -> bucket.get(0))
                .orElse(-1);
        if (firstSlot < 0) return FluidStack.EMPTY;

        IStackKey<?> key = handlerStorage.getKeyBySlot(firstSlot);
        if (key == EmptyStackKey.INSTANCE) return FluidStack.EMPTY;

        KeyAmount taken;
        try (Tx tx = Tx.openOrNested())
        {
            taken = handlerStorage.extract(key, amount, false, tx);
            if (!action.simulate()) tx.commit();
        }
        if (taken.isEmpty()) return FluidStack.EMPTY;
        Object out = taken.toStack();
        return (out instanceof FluidStack fs) ? fs : FluidStack.EMPTY;
    }
}
