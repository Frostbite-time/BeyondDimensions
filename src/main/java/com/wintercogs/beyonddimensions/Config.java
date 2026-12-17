package com.wintercogs.beyonddimensions;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.io.ParsingMode;
import com.electronwill.nightconfig.toml.TomlFormat;
import com.electronwill.nightconfig.toml.TomlParser;
import com.electronwill.nightconfig.toml.TomlWriter;
import com.wintercogs.beyonddimensions.common.menu.widget.StorageSort;
import com.wintercogs.beyonddimensions.config.ClientConfigRuntime;
import com.wintercogs.beyonddimensions.config.ServerConfigRuntime;
import com.wintercogs.beyonddimensions.integration.IntegrationSwitches;
import com.wintercogs.beyonddimensions.integration.OtherModIds;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 启动配置存放联动模块加载开关（需重启游戏生效）；客户端配置存放玩家的界面偏好与状态；
 * 服务端配置存放玩法规则，由加载器在玩家进入服务器时同步给客户端；通用配置暂时没有内容。
 */
public class Config
{

    public final Config.StartUpConfig startUpConfig = new Config.StartUpConfig();
    public final Config.ClientConfig clientConfig = new Config.ClientConfig();
    public final Config.CommonConfig commonConfig = new Config.CommonConfig();
    public final Config.ServerConfig serverConfig = new Config.ServerConfig();

    public static Config INSTANCE;

    private Config(ModLoadingContext container, IEventBus modEventBus)
    {
        // Forge 1.20.1 没有 ModConfig.Type.STARTUP，启动开关由 beyonddimensions-startup.toml 独立托管；
        // 不占用 ModConfig.Type.COMMON，以便 CommonConfig 原生注册且在注册期发生冲突崩溃前即完成落盘与补键
        syncStartUpConfigFile();
        container.registerConfig(ModConfig.Type.CLIENT, clientConfig.spec);
        container.registerConfig(ModConfig.Type.COMMON, commonConfig.spec);
        container.registerConfig(ModConfig.Type.SERVER, serverConfig.spec);
        // 服务端配置同步到客户端时触发的是 Reloading
        modEventBus.addListener((ModConfigEvent.Loading evt) -> onLoaded(evt.getConfig()));
        modEventBus.addListener((ModConfigEvent.Reloading evt) -> onLoaded(evt.getConfig()));
    }

    private void syncStartUpConfigFile()
    {
        try
        {
            String handler = FMLLoader.launcherHandlerName();
            if (handler != null && handler.toLowerCase(Locale.ROOT).contains("data"))
            {
                return;
            }
            Path configPath = FMLPaths.CONFIGDIR.get().resolve(IntegrationSwitches.CONFIG_FILE_NAME);
            boolean existed = Files.isRegularFile(configPath);
            CommentedConfig configData = TomlFormat.instance().createConfig(LinkedHashMap::new);
            boolean parseFailed = false;
            if (existed)
            {
                String raw = Files.readString(configPath, StandardCharsets.UTF_8);
                if (!raw.isEmpty() && raw.charAt(0) == '\uFEFF')
                {
                    raw = raw.substring(1);
                }
                try
                {
                    new TomlParser().parse(new StringReader(raw), configData, ParsingMode.REPLACE);
                }
                catch (Throwable parseError)
                {
                    parseFailed = true;
                    configData = TomlFormat.instance().createConfig(LinkedHashMap::new);
                    BeyondDimensions.LOGGER.warn(
                            "Failed to parse {}, keeping existing file untouched and falling back to defaults in memory",
                            configPath, parseError);
                }
            }

            boolean needsWrite = !existed || (!parseFailed && !startUpConfig.spec.isCorrect(configData));
            if (needsWrite || parseFailed)
            {
                startUpConfig.spec.correct(configData);
            }
            if (needsWrite)
            {
                Path parent = configPath.getParent();
                if (parent != null)
                {
                    Files.createDirectories(parent);
                }
                Files.writeString(configPath, new TomlWriter().writeToString(configData), StandardCharsets.UTF_8);
            }
            startUpConfig.spec.setConfig(configData);
        }
        catch (Throwable t)
        {
            BeyondDimensions.LOGGER.warn("Failed to sync {}", IntegrationSwitches.CONFIG_FILE_NAME, t);
        }
    }

    private void onLoaded(ModConfig config)
    {
        if (config.getSpec() == clientConfig.spec)
        {
            clientConfig.onLoaded();
        }
        if (config.getSpec() == commonConfig.spec)
        {
            commonConfig.onLoaded();
        }
        if (config.getSpec() == serverConfig.spec)
        {
            serverConfig.onLoaded();
        }
    }

    public static void register(ModLoadingContext container, IEventBus modEventBus)
    {
        INSTANCE = new Config(container, modEventBus);
    }

    public static class StartUpConfig
    {
        public final ForgeConfigSpec spec;

        public final ForgeConfigSpec.BooleanValue INTEGRATIONS_ENABLE_ALL;
        public final ForgeConfigSpec.ConfigValue<List<? extends String>> INTEGRATIONS_DISABLED_MODULES;
        public final Map<String, ForgeConfigSpec.BooleanValue> INTEGRATION_MODULES;

        public StartUpConfig()
        {
            ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

            builder.comment(
                    "联动兼容模块加载开关（改动后需重启游戏生效）。",
                    "注意：关闭注册了方块、物品或存储类型的联动模块时，联机需双端保持一致，且已有存档中的对应内容将不会被加载。"
            ).push(IntegrationSwitches.SECTION_INTEGRATIONS);

            INTEGRATIONS_ENABLE_ALL = builder
                    .comment("总开关：设为 false 后，下次启动游戏将关闭所有联动兼容模块（含配方查看器、饰品栏等工具联动）。")
                    .worldRestart()
                    .define(IntegrationSwitches.KEY_ENABLE_ALL, true);

            INTEGRATIONS_DISABLED_MODULES = builder
                    .comment("额外按 modid 禁用的联动模块列表（可用于关闭第三方附属注册的兼容模块）；填入 \"*\" 等价于关闭全部联动。")
                    .worldRestart()
                    .defineListAllowEmpty(
                            IntegrationSwitches.KEY_DISABLED_MODULES,
                            List.of(),
                            StartUpConfig::isValidModId
                    );

            builder.comment("各内置联动模块的独立开关；设为 false 可单独关闭对应模块（依赖它的桥接模块会自动联动关闭）。")
                    .push(IntegrationSwitches.SECTION_MODULES);
            Map<String, ForgeConfigSpec.BooleanValue> moduleSwitches = new LinkedHashMap<>();
            for (String modId : OtherModIds.ALL_MODULES)
            {
                moduleSwitches.put(modId, builder
                        .worldRestart()
                        .define(modId, true));
            }
            INTEGRATION_MODULES = Collections.unmodifiableMap(moduleSwitches);
            builder.pop();

            builder.pop();

            this.spec = builder.build();
        }

        private static boolean isValidModId(Object value)
        {
            return value instanceof String id && !id.isBlank();
        }
    }

    public static class ClientConfig
    {
        public final ForgeConfigSpec spec;

        public final ForgeConfigSpec.BooleanValue DISABLE_MULTI_NETWORK_SWITCHING;
        public final ForgeConfigSpec.BooleanValue SCREEN_TRANSITIONS;

        public final ForgeConfigSpec.EnumValue<StorageSort> STORAGE_SORT;
        public final ForgeConfigSpec.BooleanValue STORAGE_USE_SECONDARY_SORT;
        public final ForgeConfigSpec.EnumValue<StorageSort> STORAGE_SECONDARY_SORT;
        public final ForgeConfigSpec.BooleanValue STORAGE_REVERSE;
        public final ForgeConfigSpec.IntValue STORAGE_ROWS;
        public final ForgeConfigSpec.IntValue STORAGE_COLUMNS;
        public final ForgeConfigSpec.IntValue STORAGE_UI_SCALE;
        public final ForgeConfigSpec.IntValue STORAGE_AUTO_MIN_ROWS;
        public final ForgeConfigSpec.BooleanValue STORAGE_KEEP_SEARCH;
        public final ForgeConfigSpec.ConfigValue<String> STORAGE_SEARCH;
        public final ForgeConfigSpec.BooleanValue STORAGE_RIGHT_CLICK_MENU;
        public final ForgeConfigSpec.BooleanValue STORAGE_DROP_KEY;
        public final ForgeConfigSpec.ConfigValue<String> STORAGE_WORKBENCH;
        public final ForgeConfigSpec.BooleanValue STORAGE_WORKBENCH_SHOWN;

        public final ForgeConfigSpec.BooleanValue CRAFTING_RETURN_TO_STORAGE;
        public final ForgeConfigSpec.BooleanValue CRAFTING_KEEP_GRID;

        public final ForgeConfigSpec.BooleanValue RECIPE_VIEWER_SYNC_SEARCH;
        public final ForgeConfigSpec.BooleanValue RECIPE_VIEWER_EMI_NETWORK_CONTENTS;

        public ClientConfig()
        {
            ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

            DISABLE_MULTI_NETWORK_SWITCHING = builder
                    .comment("是否禁用多网络切换功能")
                    .define("disable_multi_network_switching", false);

            builder.comment("BD 界面外观").push("appearance");
            SCREEN_TRANSITIONS = builder
                    .comment("播放 BD 窗口的进场和退场动画；下次打开界面时生效")
                    .define("screen_transitions", true);
            builder.pop();

            builder.comment("存储界面；在界面中改动时会写回这里").push("storage");
            STORAGE_SORT = builder
                    .comment("主排序方式")
                    .defineEnum("sort", StorageSort.NAME);
            STORAGE_USE_SECONDARY_SORT = builder
                    .comment("是否使用次排序")
                    .define("use_secondary_sort", true);
            STORAGE_SECONDARY_SORT = builder
                    .comment("次排序方式，主排序相同时再按它排列")
                    .defineEnum("secondary_sort", StorageSort.INSERTED_TIME);
            STORAGE_REVERSE = builder
                    .comment("是否倒序排列")
                    .define("reverse", false);
            STORAGE_ROWS = builder
                    .comment("首选的行数，界面会按屏幕高度自动收窄")
                    .defineInRange("rows", 5, 2, 99);
            STORAGE_COLUMNS = builder
                    .comment("首选的列数，界面会按屏幕宽度自动收窄")
                    .defineInRange("columns", 9, 9, 99);
            STORAGE_UI_SCALE = builder
                    .comment("存储界面的独立整数缩放倍率：0 为自动，-1 为跟随游戏，正整数为固定倍率（仅影响存储界面）")
                    .defineInRange("ui_scale", 0, -1, 16);
            STORAGE_AUTO_MIN_ROWS = builder
                    .comment("自动缩放模式下在最差情况下尽量保证显示的最少行数（最低为 2；倍率始终为不低于 1x 的整数倍）")
                    .defineInRange("auto_min_rows", 3, 2, 99);
            STORAGE_KEEP_SEARCH = builder
                    .comment("关闭界面后是否保留搜索框内容")
                    .define("keep_search", false);
            STORAGE_SEARCH = builder
                    .comment("保留下来的搜索框内容")
                    .define("search", "");
            STORAGE_RIGHT_CLICK_MENU = builder
                    .comment("空手右键存储里的资源时是否打开菜单（取出指定数量、加入分类）；关闭此项则像原版一样取出一半")
                    .define("right_click_menu", false);
            STORAGE_DROP_KEY = builder
                    .comment("是否允许以丢弃键从存储格丢出物品；使用原版的整组修饰键时丢一组")
                    .define("drop_key", true);
            STORAGE_WORKBENCH = builder
                    .comment("工作区显示的工作台，在界面中用工作区左上角的下拉框选择")
                    .define("workbench", "beyonddimensions:crafting");
            STORAGE_WORKBENCH_SHOWN = builder
                    .comment("是否展开工作区")
                    .define("workbench_shown", true);
            builder.pop();

            builder.comment("合成区").push("crafting");
            CRAFTING_RETURN_TO_STORAGE = builder
                    .comment("关闭界面或清空合成格时，物品优先退回存储；关闭此项则优先退回背包")
                    .define("return_to_storage", false);
            CRAFTING_KEEP_GRID = builder
                    .comment("关闭界面后是否保留合成格里的物品；合成格按玩家保存在服务器上")
                    .define("keep_grid", false);
            builder.pop();

            builder.comment("配方查看器（JEI / EMI）").push("recipe_viewer");
            RECIPE_VIEWER_SYNC_SEARCH = builder
                    .comment("是否与 JEI 或 EMI 的搜索框同步")
                    .define("sync_search", true);
            RECIPE_VIEWER_EMI_NETWORK_CONTENTS = builder
                    .comment("是否允许 EMI 读取维度网络里的全部物品")
                    .define("emi_network_contents", false);
            builder.pop();

            this.spec = builder.build();
        }

        public void onLoaded()
        {
            ClientConfigRuntime.disableMultiNetworkSwitching = DISABLE_MULTI_NETWORK_SWITCHING.get();
            ClientConfigRuntime.screenTransitions = SCREEN_TRANSITIONS.get();

            ClientConfigRuntime.storageSort = STORAGE_SORT.get();
            ClientConfigRuntime.storageUseSecondarySort = STORAGE_USE_SECONDARY_SORT.get();
            ClientConfigRuntime.storageSecondarySort = STORAGE_SECONDARY_SORT.get();
            ClientConfigRuntime.storageReverse = STORAGE_REVERSE.get();
            ClientConfigRuntime.storageRows = STORAGE_ROWS.get();
            ClientConfigRuntime.storageColumns = STORAGE_COLUMNS.get();
            ClientConfigRuntime.storageUiScale = STORAGE_UI_SCALE.get();
            ClientConfigRuntime.storageAutoMinRows = STORAGE_AUTO_MIN_ROWS.get();
            ClientConfigRuntime.storageKeepSearch = STORAGE_KEEP_SEARCH.get();
            ClientConfigRuntime.storageSearch = STORAGE_SEARCH.get();
            ClientConfigRuntime.storageRightClickMenu = STORAGE_RIGHT_CLICK_MENU.get();
            ClientConfigRuntime.storageDropKey = STORAGE_DROP_KEY.get();
            ClientConfigRuntime.storageWorkbench = STORAGE_WORKBENCH.get();
            ClientConfigRuntime.storageWorkbenchShown = STORAGE_WORKBENCH_SHOWN.get();

            ClientConfigRuntime.craftingReturnToStorage = CRAFTING_RETURN_TO_STORAGE.get();
            ClientConfigRuntime.craftingKeepGrid = CRAFTING_KEEP_GRID.get();

            ClientConfigRuntime.recipeViewerSyncSearch = RECIPE_VIEWER_SYNC_SEARCH.get();
            ClientConfigRuntime.recipeViewerEmiNetworkContents = RECIPE_VIEWER_EMI_NETWORK_CONTENTS.get();
        }
    }

    public static class CommonConfig
    {
        public final ForgeConfigSpec spec;

        public CommonConfig()
        {
            ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

            this.spec = builder.build();
        }

        public void onLoaded()
        {
        }
    }

    public static class ServerConfig
    {
        public final ForgeConfigSpec spec;

        public final ForgeConfigSpec.BooleanValue INTERFACE_RECEIVE;
        public final ForgeConfigSpec.BooleanValue INTERFACE_OUTPUT;
        public final ForgeConfigSpec.BooleanValue INTERFACE_PUSH_OUT;
        public final ForgeConfigSpec.IntValue INTERFACE_CAPACITY;
        public final ForgeConfigSpec.ConfigValue<List<? extends String>> INTERFACE_BLOCKED_INPUT_TYPES;

        public final ForgeConfigSpec.LongValue FRAGMENT_TRANSFER_TIME;
        public final ForgeConfigSpec.IntValue CRYSTAL_GENERATE_TIME;

        public ServerConfig()
        {
            ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

            builder.comment("网络接口").push("interface");
            INTERFACE_RECEIVE = builder
                    .comment("是否允许网络接口将资源送入网络")
                    .define("receive", true);
            INTERFACE_OUTPUT = builder
                    .comment("是否允许网络接口从网络提取标记的资源")
                    .define("output", true);
            INTERFACE_PUSH_OUT = builder
                    .comment("是否允许网络接口将内容物弹出到附近容器")
                    .define("push_out", true);
            INTERFACE_CAPACITY = builder
                    .comment("网络接口有多少个槽位实际可用？")
                    .comment("改动只对之后放置或重新载入的接口生效；在线的玩家要重新进入服务器才会拿到新值。")
                    .comment("注意：仅在确定需要时使用，后续版本更新会将其移除并添加其他替代方案，会保证存档兼容。")
                    .defineInRange("capacity", 27, 1, 27);
            INTERFACE_BLOCKED_INPUT_TYPES = builder
                    .comment("禁止网络接口向维度网络输入的资源大类 ID；空列表表示不限制。")
                    .comment("常见资源大类 ID：")
                    .comment("物品：beyonddimensions:stack_type/item")
                    .comment("流体：beyonddimensions:stack_type/fluid")
                    .comment("能量：beyonddimensions:stack_type/energy")
                    .comment("示例：同时禁止流体和能量输入，可填写 [\"beyonddimensions:stack_type/fluid\", \"beyonddimensions:stack_type/energy\"]。")
                    .comment("查找其他资源大类 ID：在对应的 IStackKey 实现中查看 getTypeId() 的返回值，或查找其静态 ID 常量。")
                    .defineListAllowEmpty(
                            "blocked_input_types",
                            List.of(),
                            ServerConfig::isValidResourceLocation
                    );
            builder.pop();

            builder.comment("时空材料").push("space_time");
            FRAGMENT_TRANSFER_TIME = builder
                    .comment("碎片转化间隔")
                    .defineInRange("fragment_transfer_time", 3600L, 1L, Long.MAX_VALUE);
            CRYSTAL_GENERATE_TIME = builder
                    .comment("结晶生成间隔（0代表不生成）")
                    .defineInRange("crystal_generate_time", 600, 0, Integer.MAX_VALUE);
            builder.pop();

            this.spec = builder.build();
        }

        public void onLoaded()
        {
            ServerConfigRuntime.interfaceReceive = INTERFACE_RECEIVE.get();
            ServerConfigRuntime.interfaceOutput = INTERFACE_OUTPUT.get();
            ServerConfigRuntime.interfacePushOut = INTERFACE_PUSH_OUT.get();
            ServerConfigRuntime.interfaceCapacity = INTERFACE_CAPACITY.get();
            ServerConfigRuntime.setInterfaceBlockedInputStackTypes(INTERFACE_BLOCKED_INPUT_TYPES.get());

            ServerConfigRuntime.fragmentTransferTime = FRAGMENT_TRANSFER_TIME.get();
            ServerConfigRuntime.crystalGenerateTime = CRYSTAL_GENERATE_TIME.get();
        }

        private static boolean isValidResourceLocation(Object value)
        {
            return value instanceof String id && ResourceLocation.tryParse(id) != null;
        }
    }
}
