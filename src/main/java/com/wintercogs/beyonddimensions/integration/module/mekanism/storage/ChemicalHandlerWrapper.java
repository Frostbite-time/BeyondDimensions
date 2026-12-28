package com.wintercogs.beyonddimensions.integration.module.mekanism.storage;

import com.wintercogs.beyonddimensions.api.capability.helper.wrapper.IStackHandlerWrapper;
import mekanism.api.chemical.ChemicalResource;
import mekanism.api.chemical.ChemicalStack;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import org.jetbrains.annotations.NotNull;

public class ChemicalHandlerWrapper implements IStackHandlerWrapper<ChemicalStack>
{
    private final ResourceHandler<@NotNull ChemicalResource> chemicalHandler;

    public ChemicalHandlerWrapper(Object chemicalHandler)
    {
        this.chemicalHandler = (ResourceHandler<ChemicalResource>) chemicalHandler;
    }


    @Override
    public Identifier getTypeId()
    {
        return ChemicalStackKey.ID;
    }

    @Override
    public int getSlots()
    {
        return Math.max(0, chemicalHandler.size());
    }

    @Override
    public ChemicalStack getStackInSlot(int slot)
    {
        if (slot < 0 || slot >= getSlots()) return ChemicalStack.EMPTY;

        ChemicalResource resource = chemicalHandler.getResource(slot);
        int amount = chemicalHandler.getAmountAsInt(slot);
        return resource.toStack(amount);
    }

    @Override
    public long getCapacity(int slot)
    {
        if (slot < 0 || slot >= getSlots()) return 0L;
        return Math.max(0L, chemicalHandler.getCapacityAsLong(slot, chemicalHandler.getResource(slot)));
    }

    @Override
    public boolean isStackValid(int slot, ChemicalStack stack)
    {
        if (slot < 0 || slot >= getSlots() || stack == null || stack.isEmpty()) return false;
        return chemicalHandler.isValid(slot, ChemicalResource.of(stack));
    }

    @Override
    public long insert(int slot, ChemicalStack stack, TransactionContext transaction)
    {
        if (stack == null || stack.isEmpty()) return 0L;
        // 槽位可能刚刚消失：什么都没有放入，全部退回
        if (slot < 0 || slot >= getSlots()) return stack.amount();

        int request = Math.max(0, stack.amount());
        if (request == 0) return 0L;

        int inserted = chemicalHandler.insert(slot, ChemicalResource.of(stack), request, transaction);
        return Math.max(0L, (long) request - inserted);
    }

    @Override
    public long insert(ChemicalStack stack, TransactionContext transaction)
    {
        if (stack == null || stack.isEmpty()) return 0L;

        int request = Math.max(0, stack.amount());
        if (request == 0) return 0L;

        int inserted = chemicalHandler.insert(ChemicalResource.of(stack), request, transaction);
        return Math.max(0L, (long) request - inserted);
    }

    @Override
    public long extract(int slot, long amount, TransactionContext transaction)
    {
        if (slot < 0 || slot >= getSlots() || amount <= 0L) return 0L;

        ChemicalResource resource = chemicalHandler.getResource(slot);
        if (resource.isEmpty()) return 0L;

        int request = (int) Math.min(amount, Integer.MAX_VALUE);
        int extracted = chemicalHandler.extract(slot, resource, request, transaction);
        return Math.max(0L, extracted);
    }

    @Override
    public long extract(ChemicalStack stack, TransactionContext transaction)
    {
        if (stack == null || stack.isEmpty()) return 0L;

        int request = Math.max(0, stack.amount());
        if (request == 0) return 0L;

        int extracted = chemicalHandler.extract(ChemicalResource.of(stack), request, transaction);
        return Math.max(0L, extracted);
    }
}
