package com.wintercogs.beyonddimensions.client.init;

import com.wintercogs.beyonddimensions.BeyondDimensions;
import com.wintercogs.beyonddimensions.api.ids.BDConstants;
import com.wintercogs.beyonddimensions.common.init.BDFluids;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.resources.model.sprite.Material;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterFluidModelsEvent;

/**
 * 流体的贴图与颜色，只在客户端加载
 */
@EventBusSubscriber(modid = BDConstants.MODID, value = Dist.CLIENT)
public final class BDFluidModels
{
    private BDFluidModels()
    {
    }

    @SubscribeEvent
    static void onRegisterFluidModels(RegisterFluidModelsEvent event)
    {
        for (var fluid : BDFluids.ALL)
        {
            int tint = fluid.argbTint();
            event.register(fluid.source(), new FluidModel.Unbaked(
                    new Material(BeyondDimensions.makeId("block/" + fluid.name() + "_still")),
                    new Material(BeyondDimensions.makeId("block/" + fluid.name() + "_flow")),
                    null,
                    state -> tint
            ));
        }
    }
}
