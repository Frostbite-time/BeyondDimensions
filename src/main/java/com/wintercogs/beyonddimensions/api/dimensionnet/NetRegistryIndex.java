package com.wintercogs.beyonddimensions.api.dimensionnet;

import com.mojang.serialization.Codec;
import com.wintercogs.beyonddimensions.BeyondDimensions;
import com.wintercogs.beyonddimensions.api.ids.BDConstants;
import com.wintercogs.beyonddimensions.util.SaveOrigin;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@EventBusSubscriber(modid = BDConstants.MODID)
final class NetRegistryIndex extends SavedData
{
    /**
     * 固定的网络注册表存档名。
     */
    static final String DATA_NAME = "bd_net_registry_index";

    private static final String ACTIVE_NET_IDS = "active_net_ids";
    private static final String NEXT_NET_ID = "next_net_id";
    private static final String INITIALIZED = "initialized";
    private static final String ORIGIN = "origin";
    private static final Pattern LEGACY_NET_FILE_PATTERN = Pattern.compile(Pattern.quote(DimensionsNet.NET_DATA_PREFIX) + "(\\d+)\\.dat");
    private static final Codec<NetRegistryIndex> CODEC = CompoundTag.CODEC.xmap(NetRegistryIndex::fromTag, NetRegistryIndex::toTag);
    private static final SavedDataType<NetRegistryIndex> SAVED_DATA_TYPE = new SavedDataType<>(
            BeyondDimensions.makeId(DATA_NAME),
            NetRegistryIndex::new,
            CODEC,
            DataFixTypes.SAVED_DATA_COMMAND_STORAGE
    );

    /**
     * 当前仍然有效的网络 ID 集合。
     */
    private final TreeSet<Integer> activeNetIds = new TreeSet<>();

    /**
     * 当前候选的下一个网络 ID。
     */
    private int nextNetId;

    /**
     * 标记网络注册表是否已经完成初始化或旧存档迁移。
     */
    private boolean initialized;

    /**
     * 读到的注册表缺少字段，需要重新扫描网络文件；不写入存档。
     */
    private boolean incomplete;

    /**
     * 世界与 1.21.1 的关系，决定没有记录版本的数据如何读取。
     */
    private SaveOrigin origin = SaveOrigin.CURRENT;

    /**
     * 获取网络注册表数据，不存在时自动创建。
     *
     * @param server 当前服务端
     * @return 当前世界的网络注册表数据
     */
    static NetRegistryIndex get(MinecraftServer server)
    {
        return server.getDataStorage().computeIfAbsent(SAVED_DATA_TYPE);
    }

    /**
     * 从磁盘读取网络注册表。
     *
     * @param tag 存档 NBT
     * @return 反序列化后的网络注册表
     */
    private static NetRegistryIndex fromTag(CompoundTag tag)
    {
        NetRegistryIndex index = new NetRegistryIndex();
        ListTag activeNetIds = tag.getListOrEmpty(ACTIVE_NET_IDS);
        activeNetIds.forEach(element -> element.asInt().ifPresent(netId -> index.observeExistingNet(netId, true)));
        index.nextNetId = Math.max(index.nextNetId, tag.getIntOr(NEXT_NET_ID, 0));
        index.origin = SaveOrigin.CODEC.byName(tag.getStringOr(ORIGIN, ""), SaveOrigin.CURRENT);
        // 不知道导入是否完成时当作已完成：重复导入会让已经取走的资源回来
        index.initialized = tag.getBooleanOr(INITIALIZED, index.origin == SaveOrigin.IMPORTED);
        index.incomplete = !tag.contains(NEXT_NET_ID) || !tag.contains(INITIALIZED);
        return index;
    }

    /**
     * 把网络注册表写回磁盘。
     *
     * @return 写入后的 NBT
     */
    private CompoundTag toTag()
    {
        CompoundTag tag = new CompoundTag();
        ListTag activeNetIdTags = new ListTag();
        for (int netId : activeNetIds)
        {
            activeNetIdTags.add(IntTag.valueOf(netId));
        }
        tag.put(ACTIVE_NET_IDS, activeNetIdTags);
        tag.putInt(NEXT_NET_ID, nextNetId);
        tag.putBoolean(INITIALIZED, initialized);
        tag.putString(ORIGIN, origin.getSerializedName());
        return tag;
    }

    /**
     * 确保网络注册表已完成初始化。
     * <p>
     * 对旧存档会通过扫描 `world/data` 目录下的网络数据文件完成一次迁移；
     * 初始化完成后，后续运行不再依赖范围扫描。
     *
     * @param server 当前服务端
     */
    void ensureInitialized(MinecraftServer server)
    {
        if (initialized && !incomplete)
        {
            return;
        }

        boolean changed = migrateLegacyData(server);
        importFrom1211(server);
        changed |= !initialized || incomplete;
        initialized = true;
        incomplete = false;
        if (changed)
        {
            setDirty();
        }
    }

    /**
     * 分配一个新的网络 ID。
     * <p>
     * 该操作只负责提供一个当前可用的候选 ID，不会自动推进下一个 ID，
     * 也不会自动把它加入有效网络集合；只有当该 ID 被显式注册成功后，
     * 下一个候选 ID 才会增长。
     * 调用方需要在网络真正创建成功后显式调用 {@link #registerNet(MinecraftServer, int)}。
     *
     * @param server 当前服务端
     * @return 新分配的网络 ID
     */
    int allocateNetId(MinecraftServer server)
    {
        ensureInitialized(server);
        // 注册表与磁盘不一致时，也不能把新网络建在已有的文件上
        while (Files.exists(netFile(server, nextNetId)))
        {
            nextNetId++;
            setDirty();
        }
        return allocateNetId();
    }

    /**
     * 登记一个有效网络。
     *
     * @param server 当前服务端
     * @param netId  网络 ID
     */
    void registerNet(MinecraftServer server, int netId)
    {
        ensureInitialized(server);
        if (registerNet(netId))
        {
            setDirty();
        }
    }

    /**
     * 注销一个有效网络。
     *
     * @param server 当前服务端
     * @param netId  网络 ID
     */
    void unregisterNet(MinecraftServer server, int netId)
    {
        ensureInitialized(server);
        if (activeNetIds.remove(netId))
        {
            setDirty();
        }
    }

    /**
     * 获取全部有效网络 ID。
     *
     * @param server 当前服务端
     * @return 从小到大排序的有效网络 ID 列表
     */
    List<Integer> getActiveNetIds(MinecraftServer server)
    {
        ensureInitialized(server);
        return new ArrayList<>(activeNetIds);
    }

    /**
     * 判断某个网络是否已登记为有效网络。
     *
     * @param server 当前服务端
     * @param netId  网络 ID
     * @return 网络仍处于有效集合时返回 {@code true}
     */
    boolean isKnownNet(MinecraftServer server, int netId)
    {
        ensureInitialized(server);
        return activeNetIds.contains(netId);
    }

    /**
     * 从旧版网络存档文件迁移出网络注册表信息。
     *
     * @param server 当前服务端
     * @return 迁移过程中有状态变更时返回 {@code true}
     */
    private boolean migrateLegacyData(MinecraftServer server)
    {
        boolean changed = false;
        Set<Integer> discoveredNetIds = new LinkedHashSet<>();
        Path dataPath = dataPath(server);
        if (!Files.isDirectory(dataPath))
        {
            return false;
        }

        try (var paths = Files.list(dataPath))
        {
            for (Path path : (Iterable<Path>) paths::iterator)
            {
                Matcher matcher = LEGACY_NET_FILE_PATTERN.matcher(path.getFileName().toString());
                if (!matcher.matches() || !Files.isRegularFile(path))
                {
                    continue;
                }

                discoveredNetIds.add(Integer.parseInt(matcher.group(1)));
            }
        }
        catch (IOException exception)
        {
            throw new IllegalStateException("Failed to initialize net registry index", exception);
        }

        for (int netId : discoveredNetIds)
        {
            DimensionsNet net = DimensionsNet.getNetFromId(server, netId);
            changed |= observeExistingNet(netId, net != null);
        }

        return changed;
    }

    private void importFrom1211(MinecraftServer server)
    {
        if (origin != SaveOrigin.IMPORTED || !LegacyNetImport.hasOldData(server))
        {
            return;
        }
        observeExistingNet(LegacyNetImport.nextNetId(server) - 1, false);
        // 上次导入中途退出时可能只存下一部分网络，这里补上其余的；已完成的导入不再重复
        if (!initialized)
            LegacyNetImport.run(server, netId -> observeExistingNet(netId, true), netId -> observeExistingNet(netId, false));
    }

    static Path dataPath(MinecraftServer server)
    {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(BDConstants.MODID);
    }

    /**
     * 某个网络的存档文件。
     */
    static Path netFile(MinecraftServer server, int netId)
    {
        return dataPath(server).resolve(DimensionsNet.buildNetDataName(netId) + ".dat");
    }

    /**
     * 读取区块与玩家之前确定世界的来历。
     *
     * @param event 服务端即将启动事件
     */
    @SubscribeEvent
    private static void onServerAboutToStart(ServerAboutToStartEvent event)
    {
        MinecraftServer server = event.getServer();
        NetRegistryIndex index = NetRegistryIndex.get(server);
        if (index.origin == SaveOrigin.CURRENT && LegacyNetImport.hasOldData(server))
        {
            // 导入开始前会先记下来历。没有这条记录却已有 26.x 的网络时，它们与旧网络的编号可能重复
            index.origin = index.initialized || hasNetFiles(server) ? SaveOrigin.MIXED : SaveOrigin.IMPORTED;
            index.setDirty();
            if (index.origin == SaveOrigin.IMPORTED)
                index.saveImportStart(server);
        }
        SaveOrigin.setWorld(index.origin);
        if (index.origin == SaveOrigin.MIXED)
        {
            BeyondDimensions.LOGGER.warn("This world already had dimensional networks from a 26.x version when 26.4 first found those from Minecraft 1.21.1, so the old dimensional networks are not imported. Items bound before 26.4 are unbound because their network numbers may have been reused. To keep the old networks, open a backup made on 1.21.1");
        }
    }

    private static boolean hasNetFiles(MinecraftServer server)
    {
        Path dataPath = dataPath(server);
        if (!Files.isDirectory(dataPath))
        {
            return false;
        }
        try (var paths = Files.list(dataPath))
        {
            return paths.anyMatch(path -> LEGACY_NET_FILE_PATTERN.matcher(path.getFileName().toString()).matches());
        }
        catch (IOException exception)
        {
            throw new IllegalStateException("Failed to list the saved dimensional networks", exception);
        }
    }

    // 先把来历写进磁盘再导入：中途停止后，下次启动凭它认出已写下的网络来自导入
    private void saveImportStart(MinecraftServer server)
    {
        server.getDataStorage().saveAndJoin();
        Path file = dataPath(server).resolve(DATA_NAME + ".dat");
        try
        {
            if (fromTag(NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompoundOrEmpty("data")).origin == origin)
            {
                return;
            }
        }
        catch (IOException exception)
        {
            BeyondDimensions.LOGGER.error("Could not read {}", file, exception);
        }
        throw new IllegalStateException("Could not save " + file + " before importing the dimensional networks from Minecraft 1.21.1. Check the free space and the permissions of this folder, then start the world again");
    }

    /**
     * 关服后忘掉这个世界的来历，同一进程里随后加入的服务器与它无关。
     *
     * @param event 服务端停止事件
     */
    @SubscribeEvent
    private static void onServerStopped(ServerStoppedEvent event)
    {
        SaveOrigin.setWorld(SaveOrigin.CURRENT);
    }

    /**
     * 服务端启动后初始化网络注册表。
     * <p>
     * 旧存档会在这里完成一次网络注册表迁移，以便后续逻辑不再依赖范围扫描。
     *
     * @param event 服务端启动事件
     */
    @SubscribeEvent
    private static void onServerStarted(ServerStartedEvent event)
    {
        NetRegistryIndex.get(event.getServer()).ensureInitialized(event.getServer());
    }

    /**
     * 记录一个已经存在的网络 ID。
     * <p>
     * 该方法会在需要时推进候选 ID，避免与历史网络 ID 冲突。
     *
     * @param netId         已存在的网络 ID
     * @param activeNetwork 为真时把该网络视为当前有效网络
     * @return 注册表状态发生变化时返回 {@code true}
     */
    private boolean observeExistingNet(int netId, boolean activeNetwork)
    {
        if (netId < 0)
        {
            return false;
        }

        boolean changed = false;
        if (activeNetwork)
        {
            changed = activeNetIds.add(netId);
        }
        if (nextNetId <= netId)
        {
            nextNetId = netId + 1;
            changed = true;
        }
        return changed;
    }

    /**
     * 把一个网络标记为当前有效网络。
     * <p>
     * 当登记的网络恰好等于当前候选 ID 时，候选 ID 会推进到下一个值。
     *
     * @param netId 网络 ID
     * @return 注册表状态发生变化时返回 {@code true}
     */
    private boolean registerNet(int netId)
    {
        if (netId < 0)
        {
            return false;
        }

        boolean changed = activeNetIds.add(netId);
        if (netId == nextNetId)
        {
            nextNetId++;
            changed = true;
        }
        return changed;
    }

    private int allocateNetId()
    {
        return nextNetId;
    }
}
