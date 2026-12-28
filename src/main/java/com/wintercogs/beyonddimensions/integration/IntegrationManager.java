package com.wintercogs.beyonddimensions.integration;

import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.data.event.DatapackRegistryGatherer;
import net.neoforged.neoforge.data.event.GatherDataEvent;

import java.util.ArrayList;
import java.util.List;

public final class IntegrationManager
{
    private static final List<IIntegrationModule> ACTIVE_COMMON_MODULES = new ArrayList<>();
    private static final List<IIntegrationClientModule> ACTIVE_CLIENT_MODULES = new ArrayList<>();

    private static boolean commonBootstrapped = false;
    private static boolean clientBootstrapped = false;

    private IntegrationManager()
    {
    }

    public static void bootstrapCommon(IEventBus modBus, IEventBus gameBus)
    {
        if (commonBootstrapped)
        {
            return;
        }
        commonBootstrapped = true;

        IntegrationSwitches.logStartupSummary();

        ACTIVE_COMMON_MODULES.clear();
        for (ModuleSpec spec : ModuleRegistry.commonModules())
        {
            if (!isSpecEnabled(spec))
            {
                continue;
            }

            IIntegrationModule module = OptionalClassLoader.instantiate(spec.implClassName(), IIntegrationModule.class);
            if (module == null)
            {
                continue;
            }

            ACTIVE_COMMON_MODULES.add(module);
            module.onBootstrap(modBus, gameBus);
        }

        modBus.addListener(IntegrationManager::onCommonSetup);
    }

    public static void bootstrapClient(IEventBus modBus, IEventBus gameBus)
    {
        if (clientBootstrapped)
        {
            return;
        }
        clientBootstrapped = true;

        ACTIVE_CLIENT_MODULES.clear();
        for (ModuleSpec spec : ModuleRegistry.clientModules())
        {
            if (!isSpecEnabled(spec))
            {
                continue;
            }

            IIntegrationClientModule module = OptionalClassLoader.instantiate(spec.implClassName(), IIntegrationClientModule.class);
            if (module == null)
            {
                continue;
            }

            ACTIVE_CLIENT_MODULES.add(module);
            module.onBootstrapClient(modBus, gameBus);
        }

        modBus.addListener(IntegrationManager::onClientSetup);
    }

    private static boolean isSpecEnabled(ModuleSpec spec)
    {
        if (!ModPresence.isLoaded(spec.modId()))
        {
            return false;
        }
        for (String required : spec.requires())
        {
            if (!ModPresence.isLoaded(required))
            {
                return false;
            }
        }
        return true;
    }

    private static void onCommonSetup(FMLCommonSetupEvent event)
    {
        for (IIntegrationModule module : ACTIVE_COMMON_MODULES)
        {
            module.onCommonSetup(event);
        }
    }

    private static void onClientSetup(FMLClientSetupEvent event)
    {
        for (IIntegrationClientModule module : ACTIVE_CLIENT_MODULES)
        {
            module.onClientSetup(event);
        }
    }

    public static void onItemCreativeTabCollect(CreativeModeTab.ItemDisplayParameters displayParameters, CreativeModeTab.Output output)
    {
        for (IIntegrationModule module : ACTIVE_COMMON_MODULES)
        {
            module.onItemCreativeTabCollect(displayParameters, output);
        }
    }

    public static void onBlockCreativeTabCollect(CreativeModeTab.ItemDisplayParameters displayParameters, CreativeModeTab.Output output)
    {
        for (IIntegrationModule module : ACTIVE_COMMON_MODULES)
        {
            module.onBlockCreativeTabCollect(displayParameters, output);
        }
    }

    public static void onDatagen(GatherDataEvent.Client event)
    {
        for (IIntegrationModule module : ACTIVE_COMMON_MODULES)
        {
            module.onDatagen(event);
        }
    }

    public static void onRegistryEntriesDatagen(DatapackRegistryGatherer gatherer)
    {
        for (IIntegrationModule module : ACTIVE_COMMON_MODULES)
        {
            module.onRegistryEntriesDatagen(gatherer);
        }
    }

    public static void onBlockTagDatagen(HolderLookup.Provider provider, IIntegrationModule.BlockTagAppender appender)
    {
        for (IIntegrationModule module : ACTIVE_COMMON_MODULES)
        {
            module.onBlockTagDatagen(provider, appender);
        }
    }

    public static void onItemTagDatagen(HolderLookup.Provider provider, IIntegrationModule.ItemTagAppender appender)
    {
        for (IIntegrationModule module : ACTIVE_COMMON_MODULES)
        {
            module.onItemTagDatagen(provider, appender);
        }
    }

    public static void onFluidTagDatagen(HolderLookup.Provider provider, IIntegrationModule.FluidTagAppender appender)
    {
        for (IIntegrationModule module : ACTIVE_COMMON_MODULES)
        {
            module.onFluidTagDatagen(provider, appender);
        }
    }
}
