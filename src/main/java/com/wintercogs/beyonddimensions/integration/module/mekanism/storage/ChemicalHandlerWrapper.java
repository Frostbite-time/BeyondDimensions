package com.wintercogs.beyonddimensions.integration.module.mekanism.storage;

import com.wintercogs.beyonddimensions.api.capability.helper.wrapper.IStackHandlerWrapper;
import mekanism.api.Action;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import net.minecraft.resources.ResourceLocation;

public class ChemicalHandlerWrapper implements IStackHandlerWrapper<ChemicalStack>
{
    private final IChemicalHandler chemicalHandler;

    public ChemicalHandlerWrapper(Object chemicalHandler)
    {
        this.chemicalHandler = (IChemicalHandler) chemicalHandler;
    }

    @Override
    public ResourceLocation getTypeId()
    {
        return ChemicalStackKey.ID;
    }

    @Override
    public int getSlots()
    {
        return chemicalHandler.getChemicalTanks();
    }

    @Override
    public ChemicalStack getStackInSlot(int slot)
    {
        return chemicalHandler.getChemicalInTank(slot);
    }

    @Override
    public long getCapacity(int slot)
    {
        return chemicalHandler.getChemicalTankCapacity(slot);
    }

    @Override
    public boolean isStackValid(int slot, ChemicalStack stack)
    {
        return chemicalHandler.isValid(slot, stack);
    }

    @Override
    public long insert(int slot, ChemicalStack stack, boolean sim)
    {
        if (stack.isEmpty()) return 0L;
        Action action = sim ? Action.SIMULATE : Action.EXECUTE;
        return stack.getAmount() - chemicalHandler.insertChemical(slot, stack, action).getAmount();
    }

    @Override
    public long insert(ChemicalStack stack, boolean sim)
    {
        if (stack.isEmpty()) return 0L;
        Action action = sim ? Action.SIMULATE : Action.EXECUTE;
        return stack.getAmount() - chemicalHandler.insertChemical(stack, action).getAmount();
    }

    @Override
    public long extract(int slot, long amount, boolean sim)
    {
        if (sim)
            return chemicalHandler.extractChemical(slot, amount, Action.SIMULATE).getAmount();
        else
            return chemicalHandler.extractChemical(slot, amount, Action.EXECUTE).getAmount();
    }

    @Override
    public long extract(ChemicalStack stack, boolean sim)
    {
        if (sim)
            return chemicalHandler.extractChemical(stack, Action.SIMULATE).getAmount();
        else
            return chemicalHandler.extractChemical(stack, Action.EXECUTE).getAmount();
    }
}
