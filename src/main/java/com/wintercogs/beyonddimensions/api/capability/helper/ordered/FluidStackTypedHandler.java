package com.wintercogs.beyonddimensions.api.capability.helper.ordered;

import com.wintercogs.beyonddimensions.api.storage.handler.impl.StackHandler;
import com.wintercogs.beyonddimensions.api.storage.key.impl.FluidStackKey;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.transfer.fluid.FluidResource;

/**
 * {@link StackHandler} 的流体视图，规则见 {@link ResourceStackTypedHandler}
 */
public class FluidStackTypedHandler extends ResourceStackTypedHandler<FluidResource>
{
    public FluidStackTypedHandler(StackHandler handlerStorage)
    {
        super(handlerStorage, FluidStackKey.ID, FluidResource.EMPTY, 64000L);
    }

    @Override
    protected FluidStackKey toKey(FluidResource resource)
    {
        return new FluidStackKey(resource.toStack(1));
    }

    @Override
    protected FluidResource toResource(Object stack)
    {
        return stack instanceof FluidStack fluid && !fluid.isEmpty() ? FluidResource.of(fluid) : FluidResource.EMPTY;
    }

    @Override
    protected boolean matches(Object stack, FluidResource resource)
    {
        return stack instanceof FluidStack fluid && !fluid.isEmpty() && resource.matches(fluid);
    }

    @Override
    protected long maxStackSize(FluidResource resource)
    {
        return toKey(resource).getVanillaMaxStackSize();
    }
}
