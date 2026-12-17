package com.wintercogs.beyonddimensions.integration;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.toml.TomlParser;
import com.wintercogs.beyonddimensions.api.ids.BDConstants;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * 联动兼容模块的启动期开关快照。
 * <p>
 * 仅依赖 FMLPaths 与 NightConfig，可在 Mixin 插件与 {@code @Mod} 构造期安全读取，
 * 并在整个游戏进程生命周期内冻结快照，确保配置改动统一在下次重启游戏时生效。
 * 移植到 1.20.1 Forge 时，只需将 {@code FMLPaths} / {@code FMLLoader} 导入换为
 * {@code net.minecraftforge.fml.loading.*} 即可复用全部逻辑。
 * </p>
 */
public final class IntegrationSwitches
{
    private static final Logger LOGGER = LoggerFactory.getLogger(IntegrationSwitches.class);

    public static final String CONFIG_FILE_NAME = BDConstants.MODID + "-startup.toml";
    public static final String SECTION_INTEGRATIONS = "integrations";
    public static final String KEY_ENABLE_ALL = "enable_all";
    public static final String KEY_DISABLED_MODULES = "disabled_modules";
    public static final String SECTION_MODULES = "modules";

    private static volatile Snapshot cachedSnapshot;

    private IntegrationSwitches()
    {
    }

    public static boolean isAllEnabled()
    {
        return snapshot().enableAll();
    }

    public static boolean isEnabled(String modId)
    {
        if (modId == null || modId.isBlank())
        {
            return false;
        }
        Snapshot current = snapshot();
        if (!current.enableAll())
        {
            return false;
        }
        return !current.disabledModules().contains(normalize(modId));
    }

    public static boolean isEnabled(String modId, Collection<String> requiredModules)
    {
        if (!isEnabled(modId))
        {
            return false;
        }
        if (requiredModules != null)
        {
            for (String required : requiredModules)
            {
                if (!isEnabled(required))
                {
                    return false;
                }
            }
        }
        return true;
    }

    public static Set<String> disabledModules()
    {
        return snapshot().disabledModules();
    }

    public static void logStartupSummary()
    {
        Snapshot current = snapshot();
        if (!current.enableAll())
        {
            LOGGER.info("BeyondDimensions integration modules are all disabled via {}", CONFIG_FILE_NAME);
        }
        else if (!current.disabledModules().isEmpty())
        {
            LOGGER.info("BeyondDimensions disabled integration modules via {}: {}",
                    CONFIG_FILE_NAME, current.disabledModules());
        }
    }

    private static Snapshot snapshot()
    {
        Snapshot current = cachedSnapshot;
        if (current != null)
        {
            return current;
        }
        synchronized (IntegrationSwitches.class)
        {
            current = cachedSnapshot;
            if (current != null)
            {
                return current;
            }
            current = loadFromDisk();
            cachedSnapshot = current;
            return current;
        }
    }

    private static Snapshot loadFromDisk()
    {
        if (isDataGen())
        {
            return Snapshot.ALL_ENABLED;
        }

        Path configPath;
        try
        {
            configPath = FMLPaths.CONFIGDIR.get().resolve(CONFIG_FILE_NAME);
        }
        catch (Throwable t)
        {
            LOGGER.warn("Unable to resolve config directory for {}, defaulting all integrations to enabled", CONFIG_FILE_NAME, t);
            return Snapshot.ALL_ENABLED;
        }

        if (!Files.isRegularFile(configPath))
        {
            return Snapshot.ALL_ENABLED;
        }

        try
        {
            String content = Files.readString(configPath, StandardCharsets.UTF_8);
            if (!content.isEmpty() && content.charAt(0) == '\uFEFF')
            {
                content = content.substring(1);
            }
            CommentedConfig parsed = new TomlParser().parse(new StringReader(content));
            return parseSnapshot(parsed);
        }
        catch (Throwable t)
        {
            LOGGER.warn("Failed to parse {}, defaulting all integrations to enabled", configPath, t);
            return Snapshot.ALL_ENABLED;
        }
    }

    private static Snapshot parseSnapshot(Config root)
    {
        boolean enableAll = true;
        Object rawEnableAll = root.get(List.of(SECTION_INTEGRATIONS, KEY_ENABLE_ALL));
        if (rawEnableAll instanceof Boolean value)
        {
            enableAll = value;
        }

        Set<String> disabled = new LinkedHashSet<>();

        Object rawDisabledList = root.get(List.of(SECTION_INTEGRATIONS, KEY_DISABLED_MODULES));
        if (rawDisabledList instanceof List<?> list)
        {
            for (Object entry : list)
            {
                if (entry instanceof String s)
                {
                    String normalized = normalize(s);
                    if (normalized.isEmpty())
                    {
                        continue;
                    }
                    if ("*".equals(normalized))
                    {
                        enableAll = false;
                    }
                    else
                    {
                        disabled.add(normalized);
                    }
                }
            }
        }

        Object rawModulesTable = root.get(List.of(SECTION_INTEGRATIONS, SECTION_MODULES));
        if (rawModulesTable instanceof Config modulesTable)
        {
            for (Config.Entry entry : modulesTable.entrySet())
            {
                if (entry.getValue() instanceof Boolean enabled && !enabled)
                {
                    String normalized = normalize(entry.getKey());
                    if (!normalized.isEmpty())
                    {
                        disabled.add(normalized);
                    }
                }
            }
        }

        return new Snapshot(enableAll, Set.copyOf(disabled));
    }

    private static boolean isDataGen()
    {
        try
        {
            String handler = FMLLoader.launcherHandlerName();
            return handler != null && handler.toLowerCase(Locale.ROOT).contains("data");
        }
        catch (Throwable ignored)
        {
            return false;
        }
    }

    private static String normalize(String modId)
    {
        return modId.trim().toLowerCase(Locale.ROOT);
    }

    private record Snapshot(boolean enableAll, Set<String> disabledModules)
    {
        private static final Snapshot ALL_ENABLED = new Snapshot(true, Set.of());
    }
}
