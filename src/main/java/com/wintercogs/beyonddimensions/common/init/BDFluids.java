package com.wintercogs.beyonddimensions.common.init;

import com.wintercogs.beyonddimensions.api.ids.BDConstants;
import com.wintercogs.beyonddimensions.common.fluid.XpFluid;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Supplier;

public class BDFluids
{
    public static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, BDConstants.MODID);

    public static final List<FluidEntry> ALL = new ArrayList<>();

    public static final FluidEntry XP_FLUID = registerFluid(
            "xp_fluid",
            10,
            0xFFFFFFFF, // tint是乘法，传入白色，保持原有纹理
            XpFluid::new
    );

    static
    {
        // 26.4 之前流动状态是单独注册的流体，旧存档里的它读成现在的经验流体
        FLUIDS.addAlias(id("flowing_xp_fluid"), id("xp_fluid"));
    }

    // 可传入具体的流体类构造器
    public static FluidEntry registerFluid(
            String name,
            int lightLevel,
            int argbTint,
            BiFunction<Fluid.Properties, Supplier<LiquidBlock>, ? extends BaseFlowingFluid> constructor
    )
    {
        // 1) 方块与流体互相引用，方块在流体之后才能取到，流体里只存它的提供者
        AtomicReference<Supplier<LiquidBlock>> blockRef = new AtomicReference<>();

        // 2) 流体
        DeferredHolder<Fluid, BaseFlowingFluid> source = FLUIDS.register(name, () -> constructor.apply(
                Fluid.Properties.of()
                        .descriptionId("fluid_type." + BDConstants.MODID + "." + name)
                        .bucketItem(ResourceKey.create(Registries.ITEM, id(name + "_bucket")))
                        .lightEmission(lightLevel)
                        // 26.4 的默认值会免除全部摔落伤害、不减速飞行生物、不允许寻路，这里按 1.21.1 的流体设置
                        .fallDistanceMultiplier(0.5F)
                        .drag(0.8F)
                        .pathfindable(),
                () -> blockRef.get().get()));

        // 3) 方块 + 桶
        DeferredHolder<Block, LiquidBlock> block =
                BDBlocks.BLOCKS.register(name, id ->
                        new LiquidBlock(source.get(),
                                BlockBehaviour.Properties.ofFullCopy(Blocks.WATER)
                                        .lightLevel(s -> lightLevel)
                                        .setId(ResourceKey.create(Registries.BLOCK, id))));
        blockRef.set(block);

        DeferredHolder<Item, Item> bucket =
                BDItems.ITEMS.register(name + "_bucket", id ->
                        new BucketItem(source.get(),
                                new Item.Properties()
                                        .craftRemainder(Items.BUCKET)
                                        .stacksTo(1)
                                        .setId(ResourceKey.create(Registries.ITEM, id))));

        FluidEntry entry = new FluidEntry(name, source, block, bucket, argbTint);
        ALL.add(entry);
        return entry;
    }

    private static Identifier id(String path)
    {
        return Identifier.fromNamespaceAndPath(BDConstants.MODID, path);
    }

    public static void register(IEventBus modBus)
    {
        FLUIDS.register(modBus);
    }

    public record FluidEntry(
            String name,
            DeferredHolder<Fluid, BaseFlowingFluid> source,
            DeferredHolder<Block, LiquidBlock> block,
            DeferredHolder<Item, Item> bucket,
            int argbTint
    )
    {
    }
}
