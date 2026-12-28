package com.wintercogs.beyonddimensions.datagen;

import com.wintercogs.beyonddimensions.common.init.BDBlocks;
import com.wintercogs.beyonddimensions.integration.IIntegrationModule;
import com.wintercogs.beyonddimensions.integration.IntegrationManager;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.PackOutput;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.common.data.BlockTagsProvider;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.CompletableFuture;

public class ModBlockTagProvider extends BlockTagsProvider
{

    public ModBlockTagProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> lookupProvider)
    {
        super(output, lookupProvider);
    }

    @Override
    public @NotNull String getName()
    {
        return "BeyondDimensions BlockTag Provider";
    }

    @Override
    protected void addTags(HolderLookup.@NotNull Provider provider)
    {
        // 标记以下方块使用镐子挖掘更快
        tag(BlockTags.MINEABLE_WITH_PICKAXE)
                .add(BDBlocks.NET_CONTROL.key())
                .add(BDBlocks.NET_INTERFACE.key())
                .add(BDBlocks.NET_PATHWAY.key())
                .add(BDBlocks.NET_ENERGY_PATHWAY.key())
                .add(BDBlocks.NET_TERMINAL_BLOCK.key())
                .add(BDBlocks.NET_PUMP_BLOCK.key())
                .add(BDBlocks.NET_HOPPER_BLOCK.key())
                .add(BDBlocks.NET_FURNACE_BLOCK.key())
                .add(BDBlocks.NET_BLAST_FURNACE_BLOCK.key())
                .add(BDBlocks.NET_SMOKER_BLOCK.key())
                .add(BDBlocks.NET_STOCK_EMITTER.key())
                .add(BDBlocks.DIMENSIONAL_CONNECT_BLOCK.key());

        // 26.4 起方块是否挡住雨水、使人窒息、能否传送到上面等都看标签，不再由碰撞箱推算。
        // 网络漏斗与网络终端在 1.21.1 上也不算实心方块
        tag(BlockTags.BLOCKS_MOTION_NO_LEAVES)
                .add(BDBlocks.NET_CONTROL.key())
                .add(BDBlocks.NET_INTERFACE.key())
                .add(BDBlocks.NET_PATHWAY.key())
                .add(BDBlocks.NET_ENERGY_PATHWAY.key())
                .add(BDBlocks.NET_PUMP_BLOCK.key())
                .add(BDBlocks.NET_FURNACE_BLOCK.key())
                .add(BDBlocks.NET_BLAST_FURNACE_BLOCK.key())
                .add(BDBlocks.NET_SMOKER_BLOCK.key())
                .add(BDBlocks.NET_STOCK_EMITTER.key())
                .add(BDBlocks.DIMENSIONAL_CONNECT_BLOCK.key());

        IntegrationManager.onBlockTagDatagen(provider, new IIntegrationModule.BlockTagAppender()
        {
            @Override
            public void add(TagKey<Block> tag, ResourceKey<Block>... blocks)
            {
                ModBlockTagProvider.this.tag(tag).add(blocks);
            }

            @Override
            public void addTag(TagKey<Block> tag, TagKey<Block> nestedTag)
            {
                ModBlockTagProvider.this.tag(tag).addTag(nestedTag);
            }

            @Override
            public void addOptional(TagKey<Block> tag, ResourceKey<Block> block)
            {
                ModBlockTagProvider.this.tag(tag).addOptional(block);
            }

            @Override
            public void addOptionalTag(TagKey<Block> tag, TagKey<Block> nestedTag)
            {
                ModBlockTagProvider.this.tag(tag).addOptionalTag(nestedTag);
            }
        });
    }
}
