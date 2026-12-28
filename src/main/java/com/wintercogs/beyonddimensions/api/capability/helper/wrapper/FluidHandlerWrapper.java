package com.wintercogs.beyonddimensions.api.capability.helper.wrapper;

import com.wintercogs.beyonddimensions.api.storage.key.impl.FluidStackKey;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import org.jetbrains.annotations.NotNull;

public class FluidHandlerWrapper implements IStackHandlerWrapper<FluidStack>
{
    private final ResourceHandler<@NotNull FluidResource> fluidHandler;

    public FluidHandlerWrapper(Object fluidHandler)
    {
        this.fluidHandler = (ResourceHandler<FluidResource>) fluidHandler;
    }


    @Override
    public Identifier getTypeId()
    {
        return FluidStackKey.ID;
    }

    @Override
    public int getSlots()
    {
        return Math.max(0, fluidHandler.size());
    }

    @Override
    public FluidStack getStackInSlot(int slot)
    {
        if (slot < 0 || slot >= getSlots()) return FluidStack.EMPTY;

        FluidResource resource = fluidHandler.getResource(slot);
        int amount = fluidHandler.getAmountAsInt(slot);
        return resource.toStack(amount);
    }

    @Override
    public long getCapacity(int slot)
    {
        if (slot < 0 || slot >= getSlots()) return 0L;
        return Math.max(0L, fluidHandler.getCapacityAsLong(slot, fluidHandler.getResource(slot)));
    }

    @Override
    public boolean isStackValid(int slot, FluidStack stack)
    {
        if (slot < 0 || slot >= getSlots() || stack == null || stack.isEmpty()) return false;
        return fluidHandler.isValid(slot, FluidResource.of(stack));
    }

    @Override
    public long insert(int slot, FluidStack stack, TransactionContext transaction)
    {
        if (stack == null || stack.isEmpty()) return 0L;
        // 槽位可能刚刚消失：什么都没有放入，全部退回
        if (slot < 0 || slot >= getSlots()) return stack.getAmount();

        int request = Math.max(0, stack.getAmount());
        if (request == 0) return 0L;

        int inserted = fluidHandler.insert(slot, FluidResource.of(stack), request, transaction);
        return Math.max(0L, (long) request - inserted);
    }

    @Override
    public long insert(FluidStack stack, TransactionContext transaction)
    {
        if (stack == null || stack.isEmpty()) return 0L;

        int request = Math.max(0, stack.getAmount());
        if (request == 0) return 0L;

        int inserted = fluidHandler.insert(FluidResource.of(stack), request, transaction);
        return Math.max(0L, (long) request - inserted);
    }

    @Override
    public long extract(int slot, long amount, TransactionContext transaction)
    {
        if (slot < 0 || slot >= getSlots() || amount <= 0L) return 0L;

        FluidResource resource = fluidHandler.getResource(slot);
        if (resource.isEmpty()) return 0L;

        int request = (int) Math.min(amount, Integer.MAX_VALUE);
        int extracted = fluidHandler.extract(slot, resource, request, transaction);
        return Math.max(0L, extracted);
    }

    @Override
    public long extract(FluidStack stack, TransactionContext transaction)
    {
        if (stack == null || stack.isEmpty()) return 0L;

        int request = Math.max(0, stack.getAmount());
        if (request == 0) return 0L;

        int extracted = fluidHandler.extract(FluidResource.of(stack), request, transaction);
        return Math.max(0L, extracted);
    }
}
