package com.wintercogs.beyonddimensions.api.dimensionnet;

import com.mojang.serialization.Codec;
import com.wintercogs.beyonddimensions.BeyondDimensions;
import com.wintercogs.beyonddimensions.api.ids.BDConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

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
        index.initialized = tag.getBooleanOr(INITIALIZED, false);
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
