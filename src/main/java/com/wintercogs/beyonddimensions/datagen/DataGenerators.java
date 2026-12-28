package com.wintercogs.beyonddimensions.datagen;

import com.mojang.logging.LogUtils;
import com.wintercogs.beyonddimensions.api.ids.BDConstants;
import com.wintercogs.beyonddimensions.integration.IntegrationManager;
import net.minecraft.data.loot.LootTableProvider;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.data.event.GatherDataEvent;
import net.neoforged.neoforge.data.event.GatherDataRegistryEntriesEvent;
import org.slf4j.Logger;

@EventBusSubscriber(modid = BDConstants.MODID)
public class DataGenerators
{
    public static final Logger LOGGER = LogUtils.getLogger();

    /**
     * 数据包注册表的条目：方块战利品表与配方（含配方解锁进度）
     */
    @SubscribeEvent
    public static void gatherRegistryEntries(GatherDataRegistryEntriesEvent event)
    {
        event.lootTable(new LootTableProvider.SubProviderEntry(ModBlockLootTableProvider::new, LootContextParamSets.BLOCK))
                .recipe(ModRecipeProvider::new);

        IntegrationManager.onRegistryEntriesDatagen(event);
    }

    @SubscribeEvent
    public static void gatherData(GatherDataEvent.Client event)
    {
        LOGGER.info("Data generation started");

        // 生成物品和方块模型
        event.addProvider(ModModelProvider::new);

        // 生成方块、物品、流体标签
        event.addProvider(ModBlockTagProvider::new);
        event.addProvider(ModItemTagProvider::new);
        event.addProvider(ModFluidTagsProvider::new);

        IntegrationManager.onDatagen(event);
    }
}
