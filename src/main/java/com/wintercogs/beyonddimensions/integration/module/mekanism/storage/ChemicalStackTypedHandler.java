package com.wintercogs.beyonddimensions.integration.module.mekanism.storage;

import com.wintercogs.beyonddimensions.api.capability.helper.ordered.ResourceStackTypedHandler;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.StackHandler;
import mekanism.api.chemical.ChemicalResource;
import mekanism.api.chemical.ChemicalStack;

/**
 * {@link StackHandler} 的化学品视图，规则见 {@link ResourceStackTypedHandler}
 */
public class ChemicalStackTypedHandler extends ResourceStackTypedHandler<ChemicalResource>
{
    public ChemicalStackTypedHandler(StackHandler handlerStorage)
    {
        super(handlerStorage, ChemicalStackKey.ID, ChemicalResource.EMPTY, 64000L);
    }

    @Override
    protected ChemicalStackKey toKey(ChemicalResource resource)
    {
        return new ChemicalStackKey(resource.toStack(1));
    }

    @Override
    protected ChemicalResource toResource(Object stack)
    {
        return stack instanceof ChemicalStack chemical && !chemical.isEmpty() ? ChemicalResource.of(chemical) : ChemicalResource.EMPTY;
    }

    @Override
    protected boolean matches(Object stack, ChemicalResource resource)
    {
        return stack instanceof ChemicalStack chemical && !chemical.isEmpty() && resource.matches(chemical);
    }

    @Override
    protected long maxStackSize(ChemicalResource resource)
    {
        return toKey(resource).getVanillaMaxStackSize();
    }
}
