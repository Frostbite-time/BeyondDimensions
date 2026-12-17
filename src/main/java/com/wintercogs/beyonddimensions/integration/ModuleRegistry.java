package com.wintercogs.beyonddimensions.integration;

import com.wintercogs.beyonddimensions.BeyondDimensions;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.ModFileScanData;
import org.jetbrains.annotations.Nullable;

import java.lang.annotation.ElementType;
import java.util.*;

public final class ModuleRegistry
{
    private static volatile List<ModuleSpec> commonModules;
    private static volatile List<ModuleSpec> clientModules;

    private ModuleRegistry()
    {
    }

    public static List<ModuleSpec> commonModules()
    {
        ensureScanned();
        return commonModules;
    }

    public static List<ModuleSpec> clientModules()
    {
        ensureScanned();
        return clientModules;
    }

    private static void ensureScanned()
    {
        if (commonModules != null && clientModules != null)
        {
            return;
        }

        synchronized (ModuleRegistry.class)
        {
            if (commonModules != null && clientModules != null)
            {
                return;
            }

            List<ModuleSpec> discoveredCommonModules = new ArrayList<>();
            List<ModuleSpec> discoveredClientModules = new ArrayList<>();

            for (ModFileScanData scanData : ModList.get().getAllScanData())
            {
                scanData.getAnnotatedBy(BDIntegrationModule.class, ElementType.TYPE)
                        .map(ModuleRegistry::parseModuleSpec)
                        .filter(Objects::nonNull)
                        .forEach(discoveredCommonModules::add);

                scanData.getAnnotatedBy(BDIntegrationClientModule.class, ElementType.TYPE)
                        .map(ModuleRegistry::parseModuleSpec)
                        .filter(Objects::nonNull)
                        .forEach(discoveredClientModules::add);
            }

            commonModules = deduplicateByClassName(discoveredCommonModules);
            clientModules = deduplicateByClassName(discoveredClientModules);

            BeyondDimensions.LOGGER.info("Discovered {} common integration modules and {} client integration modules",
                    commonModules.size(), clientModules.size());
        }
    }


    private static @Nullable ModuleSpec parseModuleSpec(ModFileScanData.AnnotationData annotationData)
    {
        Object modIdData = annotationData.annotationData().get("modId");
        if (!(modIdData instanceof String modId) || modId.isBlank())
        {
            BeyondDimensions.LOGGER.warn("Ignoring integration module {} because modId is missing", annotationData.clazz().getClassName());
            return null;
        }

        List<String> requires = parseRequires(annotationData.annotationData().get("requires"));
        return new ModuleSpec(modId, requires, annotationData.clazz().getClassName());
    }

    private static List<String> parseRequires(@Nullable Object rawRequires)
    {
        if (rawRequires == null)
        {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        if (rawRequires instanceof List<?> list)
        {
            for (Object item : list)
            {
                if (item instanceof String s && !s.isBlank())
                {
                    result.add(s);
                }
            }
        }
        else if (rawRequires instanceof String[] array)
        {
            for (String s : array)
            {
                if (s != null && !s.isBlank())
                {
                    result.add(s);
                }
            }
        }
        return List.copyOf(result);
    }

    private static List<ModuleSpec> deduplicateByClassName(List<ModuleSpec> modules)
    {
        Map<String, ModuleSpec> dedup = new LinkedHashMap<>();
        for (ModuleSpec module : modules)
        {
            dedup.putIfAbsent(module.implClassName(), module);
        }
        return List.copyOf(dedup.values());
    }
}
