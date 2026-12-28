package com.wintercogs.beyonddimensions.datagen.util;

import com.mojang.math.OctahedralGroup;
import com.mojang.math.Quadrant;
import com.wintercogs.beyonddimensions.api.ids.BDConstants;
import com.wintercogs.beyonddimensions.common.block.orientation.FacingRule;
import com.wintercogs.beyonddimensions.common.block.orientation.Orientation;
import com.wintercogs.beyonddimensions.common.init.BDFluids;
import net.minecraft.client.data.models.BlockModelGenerators;
import net.minecraft.client.data.models.ItemModelGenerators;
import net.minecraft.client.data.models.ModelProvider;
import net.minecraft.client.data.models.blockstates.BlockModelDefinitionGenerator;
import net.minecraft.client.data.models.blockstates.MultiVariantGenerator;
import net.minecraft.client.data.models.model.ModelTemplates;
import net.minecraft.client.data.models.model.TextureMapping;
import net.minecraft.client.data.models.model.TextureSlot;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelDispatcher;
import net.minecraft.client.renderer.block.dispatch.SingleVariant;
import net.minecraft.client.renderer.block.dispatch.Variant;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.Direction;
import net.minecraft.data.PackOutput;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.neoforge.client.model.item.DynamicFluidContainerModel;
import net.neoforged.neoforge.registries.DeferredBlock;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

public abstract class BDModelProvider extends ModelProvider
{
    public BDModelProvider(PackOutput output)
    {
        super(output);
    }

    @Override
    public abstract @NotNull String getName();

    /**
     * 本模组方块模型的 id：name 是 models/block 下的路径
     */
    protected static Identifier blockModel(String name)
    {
        return Identifier.fromNamespaceAndPath(BDConstants.MODID, "block/" + name);
    }

    /**
     * 生成单个流体桶模型：
     * {
     * "parent": "neoforge:item/bucket",
     * "loader": "neoforge:fluid_container",
     * "fluid": "<modid>:<fluidName>"
     * }
     */
    protected void fluidBucketModel(ItemModelGenerators itemModels, BDFluids.FluidEntry e)
    {
        itemModels.itemModelOutput.accept(
                e.bucket().get(),
                new DynamicFluidContainerModel.Unbaked(
                        new DynamicFluidContainerModel.Textures(
                                Optional.of(new Material(Identifier.withDefaultNamespace("item/bucket"))),
                                Optional.of(new Material(Identifier.withDefaultNamespace("item/bucket"))),
                                Optional.of(new Material(Identifier.fromNamespaceAndPath("neoforge", "item/mask/bucket_fluid"))),
                                Optional.of(new Material(Identifier.fromNamespaceAndPath("neoforge", "item/mask/bucket_fluid_cover")))
                        ),
                        e.source().get(),
                        false, // flip_gas
                        true,  // cover_is_mask
                        true  // apply_fluid_luminosity
                )
        );
    }

    /**
     * 流体方块的模型只提供粒子贴图，与原版的水、岩浆相同
     */
    protected void fluidBlock(BlockModelGenerators blockModels, BDFluids.FluidEntry e)
    {
        Identifier model = ModelTemplates.PARTICLE_ONLY.create(blockModel(e.name()),
                new TextureMapping().put(TextureSlot.PARTICLE, new Material(blockModel(e.name() + "_still"))), blockModels.modelOutput);
        blockModels.blockStateOutput.accept(MultiVariantGenerator.dispatch(e.block().get(), BlockModelGenerators.plainVariant(model)));
    }

    /**
     * 六面完整方块，见 {@link SixFacedBlock}；设置完调用 build
     */
    protected SixFacedBlock sixFaced(BlockModelGenerators blockModels, DeferredBlock<?> block)
    {
        return new SixFacedBlock(blockModels, block.get());
    }

    /**
     * 模型自己写在 models/block/&lt;方块 id&gt;.json 里、所有状态都用它的方块，连同物品
     */
    protected void customModelBlockWithItem(BlockModelGenerators blockModels, DeferredBlock<?> block)
    {
        Identifier model = blockModel(block.getId().getPath());
        blockModels.blockStateOutput.accept(MultiVariantGenerator.dispatch(block.get(), BlockModelGenerators.plainVariant(model)));
        blockModels.registerSimpleItemModel(block.get(), model);
    }

    /**
     * 每个方块状态用 model 给出的模型，并按方块的朝向转动；模型要做成正面朝北、顶面朝上
     */
    protected static void orientedBlock(BlockModelGenerators blockModels, Block block, Function<BlockState, Identifier> model)
    {
        Map<String, BlockStateModel.Unbaked> variants = new LinkedHashMap<>();
        for (BlockState state : block.getStateDefinition().getPossibleStates())
            variants.put(variantKey(state), new SingleVariant.Unbaked(new Variant(model.apply(state), pose(FacingRule.orientation(state)))));
        blockModels.blockStateOutput.accept(new BlockModelDefinitionGenerator()
        {
            @Override
            public @NotNull Block block()
            {
                return block;
            }

            @Override
            public @NotNull BlockStateModelDispatcher create()
            {
                return new BlockStateModelDispatcher(Optional.of(new BlockStateModelDispatcher.SimpleModelSelectors(variants)), Optional.empty());
            }
        });
    }

    private static String variantKey(BlockState state)
    {
        return state.getProperties().stream().map(property -> property.getName() + "=" + valueName(state, property)).collect(Collectors.joining(","));
    }

    private static <T extends Comparable<T>> String valueName(BlockState state, Property<T> property)
    {
        return property.getName(state.getValue(property));
    }

    /**
     * 方块状态里模型绕 x、y、z 轴各转多少度；能只绕 x、y 轴转出来时不用 z 轴
     */
    private static Variant.SimpleModelState pose(Orientation orientation)
    {
        for (Quadrant z : Quadrant.values())
            for (Quadrant x : Quadrant.values())
                for (Quadrant y : Quadrant.values())
                {
                    OctahedralGroup rotation = Quadrant.fromXYZAngles(x, y, z);
                    if (rotation.rotate(Direction.NORTH) == orientation.front() && rotation.rotate(Direction.UP) == orientation.top())
                        return new Variant.SimpleModelState(x, y, z, false);
                }
        throw new IllegalStateException("No block model rotation turns north and up into " + orientation);
    }
}
