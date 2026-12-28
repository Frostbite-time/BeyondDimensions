package com.wintercogs.beyonddimensions.datagen.util;

import com.wintercogs.beyonddimensions.common.block.orientation.FacingRule;
import com.wintercogs.beyonddimensions.common.machine.RelativeSide;
import net.minecraft.client.data.models.BlockModelGenerators;
import net.minecraft.client.data.models.model.ModelTemplates;
import net.minecraft.client.data.models.model.TextureMapping;
import net.minecraft.client.data.models.model.TextureSlot;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

import static com.wintercogs.beyonddimensions.api.machine.MachineSetting.lowercase;

/**
 * 六面完整方块的模型、方块状态与物品模型，每个面一张贴图，资源包可以分别替换：
 * <pre>
 * textures/block/&lt;方块 id&gt;/&lt;面&gt;.png          外观不随状态变化
 * textures/block/&lt;方块 id&gt;/&lt;外观&gt;/&lt;面&gt;.png    外观随状态变化时每种外观一套，例如 on 与 off
 * </pre>
 * 面名是 front、back、left、right、top、bottom，相对方块的朝向而言（见 {@link RelativeSide}），没有朝向的方块正面朝北。
 * 模型按正面朝北、顶面朝上生成，方块状态再按方块的朝向转动，所以方块换了 {@link FacingRule} 也不用改这里
 * <pre>{@code
 * sixFaced(blockModels, BDBlocks.NET_INTERFACE).build();
 * sixFaced(blockModels, BDBlocks.NET_FURNACE_BLOCK).appearance(state -> state.getValue(BaseNetFurnaceBlock.LIT) ? "on" : "off").build();
 * }</pre>
 */
public final class SixFacedBlock
{
    private final BlockModelGenerators blockModels;
    private final Block block;
    private final String id;
    private final Map<RelativeSide, Identifier> shared = new EnumMap<>(RelativeSide.class);
    private Function<BlockState, String> appearance = state -> "";
    private RelativeSide particle = RelativeSide.FRONT;

    SixFacedBlock(BlockModelGenerators blockModels, Block block)
    {
        this.blockModels = blockModels;
        this.block = block;
        this.id = BuiltInRegistries.BLOCK.getKey(block).getPath();
    }

    /**
     * 外观随方块状态变化：name 给出状态对应的外观名，每个外观一套贴图与一个模型
     */
    public SixFacedBlock appearance(Function<BlockState, String> name)
    {
        this.appearance = name;
        return this;
    }

    /**
     * 这一面在所有外观下都用 texture，例如与别的方块共用一张贴图
     */
    public SixFacedBlock face(RelativeSide side, Identifier texture)
    {
        shared.put(side, texture);
        return this;
    }

    /**
     * 破坏粒子用哪一面的贴图，默认是正面
     */
    public SixFacedBlock particle(RelativeSide side)
    {
        this.particle = side;
        return this;
    }

    public void build()
    {
        Map<String, Identifier> models = new HashMap<>();
        BDModelProvider.orientedBlock(blockModels, block, state -> models.computeIfAbsent(appearance.apply(state), this::model));
        blockModels.registerSimpleItemModel(block, models.get(appearance.apply(block.defaultBlockState())));
    }

    private String folder(String look)
    {
        return look.isEmpty() ? id : id + "/" + look;
    }

    private Material texture(String look, RelativeSide side)
    {
        return new Material(shared.getOrDefault(side, BDModelProvider.blockModel(folder(look) + "/" + lowercase(side))));
    }

    private Identifier model(String look)
    {
        TextureMapping textures = new TextureMapping()
                .put(TextureSlot.DOWN, texture(look, RelativeSide.BOTTOM))
                .put(TextureSlot.UP, texture(look, RelativeSide.TOP))
                .put(TextureSlot.NORTH, texture(look, RelativeSide.FRONT))
                .put(TextureSlot.SOUTH, texture(look, RelativeSide.BACK))
                .put(TextureSlot.EAST, texture(look, RelativeSide.LEFT))
                .put(TextureSlot.WEST, texture(look, RelativeSide.RIGHT))
                .put(TextureSlot.PARTICLE, texture(look, particle));
        return ModelTemplates.CUBE.create(BDModelProvider.blockModel(folder(look)), textures, blockModels.modelOutput);
    }
}
