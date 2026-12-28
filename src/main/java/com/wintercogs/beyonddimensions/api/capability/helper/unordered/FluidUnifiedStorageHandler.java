package com.wintercogs.beyonddimensions.api.capability.helper.unordered;

import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.key.impl.FluidStackKey;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.transfer.fluid.FluidResource;

/**
 * {@link UnifiedStorage} 的流体视图，规则见 {@link ResourceUnifiedStorageHandler}
 */
public class FluidUnifiedStorageHandler extends ResourceUnifiedStorageHandler<FluidResource>
{
    public FluidUnifiedStorageHandler(UnifiedStorage storage)
    {
        super(storage, FluidStackKey.ID, FluidResource.EMPTY);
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
}
