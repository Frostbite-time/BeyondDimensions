package com.wintercogs.beyonddimensions.api.dimensionnet;

import com.mojang.serialization.Codec;
import com.wintercogs.beyonddimensions.BeyondDimensions;
import com.wintercogs.beyonddimensions.api.ids.BDConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.*;

@EventBusSubscriber(modid = BDConstants.MODID)
final class PlayerNetIndex extends SavedData
{
    /**
     * 固定的玩家主网络索引存档名。
     */
    static final String DATA_NAME = "bd_player_net_index";

    /**
     * 表示玩家当前没有主网络的特殊值。
     */
    static final int NO_PRIMARY_NET = -1;

    private static final String PRIMARY_NET_ENTRIES = "primary_net_entries";
    private static final String PLAYER_ID = "player_id";
    private static final String PRIMARY_NET_ID = "primary_net_id";
    private static final Codec<PlayerNetIndex> CODEC = CompoundTag.CODEC.xmap(PlayerNetIndex::fromTag, PlayerNetIndex::toTag);
    private static final SavedDataType<PlayerNetIndex> SAVED_DATA_TYPE = new SavedDataType<>(
            BeyondDimensions.makeId(DATA_NAME),
            PlayerNetIndex::new,
            CODEC,
            DataFixTypes.SAVED_DATA_COMMAND_STORAGE
    );

    /**
     * 玩家 UUID -> 主网络 ID。
     * <p>
     * 该映射会持久化保存；值为 {@link #NO_PRIMARY_NET} 时表示空主网络状态。
     */
    private final Map<UUID, Integer> primaryNetIds = new HashMap<>();

    /**
     * 玩家 UUID -> 全部成员网络 ID 组。
     * <p>
     * 该映射仅在运行时维护，不写入存档。
     */
    private final Map<UUID, LinkedHashSet<Integer>> allNetIds = new HashMap<>();

    /**
     * 获取玩家网络索引数据，不存在时自动创建。
     *
     * @param server 当前服务端
     * @return 服务端对应的玩家网络索引数据
     */
    static PlayerNetIndex get(MinecraftServer server)
    {
        return server.getDataStorage().computeIfAbsent(SAVED_DATA_TYPE);
    }

    /**
     * 获取已经加载的玩家网络索引数据，但不会自动创建。
     *
     * @param server 当前服务端
     * @return 已存在的玩家网络索引；若尚未加载则返回 {@code null}
     */
    static PlayerNetIndex getIfPresent(MinecraftServer server)
    {
        return server.getDataStorage().get(SAVED_DATA_TYPE);
    }

    /**
     * 从磁盘读取玩家主网络映射。
     * <p>
     * 这里只恢复持久化的主网络信息；运行时成员网络组会在服务端启动后重建。
     *
     * @param tag 存档 NBT
     * @return 反序列化后的索引数据
     */
    private static PlayerNetIndex fromTag(CompoundTag tag)
    {
        PlayerNetIndex index = new PlayerNetIndex();
        ListTag entryList = tag.getListOrEmpty(PRIMARY_NET_ENTRIES);
        entryList.forEach(element -> element.asCompound().ifPresent(entry -> {
            String playerId = entry.getStringOr(PLAYER_ID, "");
            if (playerId.isEmpty() || !entry.contains(PRIMARY_NET_ID))
            {
                return;
            }
            try
            {
                index.primaryNetIds.put(UUID.fromString(playerId), entry.getIntOr(PRIMARY_NET_ID, NO_PRIMARY_NET));
            }
            catch (IllegalArgumentException e)
            {
                // 坏掉的一条只跳过它本身
                BeyondDimensions.LOGGER.warn("Skipped a primary network entry with an unparsable player UUID: {}", playerId);
            }
        }));
        return index;
    }

    /**
     * 把玩家主网络映射序列化到磁盘。
     * <p>
     * 运行时成员网络组不会写入存档。
     *
     * @return 写入后的 NBT
     */
    private CompoundTag toTag()
    {
        CompoundTag tag = new CompoundTag();
        ListTag entryList = new ListTag();
        for (Map.Entry<UUID, Integer> entry : copyPrimaryNetIds().entrySet())
        {
            CompoundTag data = new CompoundTag();
            data.putString(PLAYER_ID, entry.getKey().toString());
            data.putInt(PRIMARY_NET_ID, entry.getValue());
            entryList.add(data);
        }
        tag.put(PRIMARY_NET_ENTRIES, entryList);
        return tag;
    }

    /**
     * 清空运行时成员网络组。
     * <p>
     * 该操作不会清除已经持久化的主网络映射。
     */
    void clearRuntime()
    {
        allNetIds.clear();
    }

    /**
     * 通过扫描现有维度网络重建运行时成员网络组。
     * <p>
     * 重建完成后会校验持久化主网络：若主网络失效，则自动回退到序号最小的有效网络。
     *
     * @param server 当前服务端
     */
    void rebuildFromServer(MinecraftServer server)
    {
        clearRuntime();
        for (int netId : NetRegistryIndex.get(server).getActiveNetIds(server))
        {
            DimensionsNet net = DimensionsNet.getNetFromId(server, netId);
            if (net == null)
            {
                continue;
            }
            for (UUID playerId : net.getPlayers())
            {
                addMembership(playerId, net.getId(), false);
            }
        }
        if (reconcilePrimaryMappings())
        {
            setDirty();
        }
    }

    /**
     * 向运行时成员网络组中加入一条玩家成员关系。
     *
     * @param playerId      玩家 UUID
     * @param netId         网络 ID
     * @param switchPrimary 为真时，加入后自动切换主网络
     */
    void addMembership(UUID playerId, int netId, boolean switchPrimary)
    {
        if (netId < 0)
        {
            return;
        }

        LinkedHashSet<Integer> memberships = allNetIds.computeIfAbsent(playerId, ignored -> new LinkedHashSet<>());
        if (memberships.add(netId))
        {
            if (switchPrimary)
            {
                primaryNetIds.put(playerId, netId);
            }
            setDirty();
        }
    }

    /**
     * 恢复旧存档中玩家的主网络，已有记录时保留现有的。
     *
     * @param playerId 玩家 UUID
     * @param netId    网络 ID
     */
    void importPrimary(UUID playerId, int netId)
    {
        if (primaryNetIds.putIfAbsent(playerId, netId) == null)
        {
            setDirty();
        }
    }

    /**
     * 从运行时成员网络组中移除一条玩家成员关系。
     * <p>
     * 如果移除的是当前主网络，会自动回退到序号最小的剩余网络。
     *
     * @param playerId 玩家 UUID
     * @param netId    网络 ID
     */
    void removeMembership(UUID playerId, int netId)
    {
        LinkedHashSet<Integer> memberships = allNetIds.get(playerId);
        if (memberships == null || !memberships.remove(netId))
        {
            return;
        }

        if (memberships.isEmpty())
        {
            allNetIds.remove(playerId);
            primaryNetIds.remove(playerId);
            setDirty();
            return;
        }

        Integer primaryNetId = primaryNetIds.get(playerId);
        if (primaryNetId != null && primaryNetId == netId)
        {
            primaryNetIds.put(playerId, getSmallestNetId(memberships));
        }
        setDirty();
    }

    /**
     * 将玩家切换到空主网络状态。
     * <p>
     * 该操作不会移除玩家仍然拥有的其他成员网络。
     *
     * @param playerId 玩家 UUID
     */
    void clearPrimary(UUID playerId)
    {
        LinkedHashSet<Integer> memberships = allNetIds.get(playerId);
        if (memberships == null || memberships.isEmpty())
        {
            if (primaryNetIds.remove(playerId) != null)
            {
                setDirty();
            }
            return;
        }

        Integer previous = primaryNetIds.put(playerId, NO_PRIMARY_NET);
        if (previous == null || previous != NO_PRIMARY_NET)
        {
            setDirty();
        }
    }

    /**
     * 设置玩家主网络。
     *
     * @param playerId 玩家 UUID
     * @param netId    目标主网络 ID；传入 {@link #NO_PRIMARY_NET} 表示清空主网络
     * @return 主网络状态实际发生变化时返回 {@code true}
     */
    boolean setPrimary(UUID playerId, int netId)
    {
        boolean changed;
        if (netId == NO_PRIMARY_NET)
        {
            LinkedHashSet<Integer> memberships = allNetIds.get(playerId);
            if (memberships == null || memberships.isEmpty())
            {
                changed = primaryNetIds.remove(playerId) != null;
            }
            else
            {
                Integer previous = primaryNetIds.put(playerId, NO_PRIMARY_NET);
                changed = previous == null || previous != NO_PRIMARY_NET;
            }
        }
        else
        {
            LinkedHashSet<Integer> memberships = allNetIds.get(playerId);
            if (memberships == null || !memberships.contains(netId))
            {
                return false;
            }

            Integer previous = primaryNetIds.put(playerId, netId);
            changed = previous == null || previous != netId;
        }

        if (changed)
        {
            setDirty();
        }
        return changed;
    }

    /**
     * 获取玩家主网络 ID。
     *
     * @param playerId 玩家 UUID
     * @return 主网络 ID；若没有主网络则返回 {@link #NO_PRIMARY_NET}
     */
    int getPrimaryNetId(UUID playerId)
    {
        return primaryNetIds.getOrDefault(playerId, NO_PRIMARY_NET);
    }

    /**
     * 判断玩家是否仍然属于任意网络。
     *
     * @param playerId 玩家 UUID
     * @return 玩家拥有至少一条成员关系时返回 {@code true}
     */
    boolean hasAnyMembership(UUID playerId)
    {
        LinkedHashSet<Integer> memberships = allNetIds.get(playerId);
        return memberships != null && !memberships.isEmpty();
    }

    /**
     * 获取玩家当前所属的全部网络 ID。
     *
     * @param playerId 玩家 UUID
     * @return 运行时维护的全部网络 ID 列表
     */
    List<Integer> getAllNetIds(UUID playerId)
    {
        LinkedHashSet<Integer> memberships = allNetIds.get(playerId);
        return memberships == null || memberships.isEmpty() ? List.of() : new ArrayList<>(memberships);
    }

    /**
     * 复制一份当前已持久化的主网络映射。
     *
     * @return 玩家 UUID 到主网络 ID 的映射副本
     */
    Map<UUID, Integer> copyPrimaryNetIds()
    {
        return new HashMap<>(primaryNetIds);
    }

    /**
     * 校验并修正主网络映射。
     * <p>
     * 当主网络缺失或已经不再属于玩家时，会自动回退到序号最小的有效网络。
     *
     * @return 修正过程中有实际变更时返回 {@code true}
     */
    boolean reconcilePrimaryMappings()
    {
        boolean changed = false;
        Set<UUID> playerIds = new HashSet<>(allNetIds.keySet());
        playerIds.addAll(primaryNetIds.keySet());

        for (UUID playerId : playerIds)
        {
            LinkedHashSet<Integer> memberships = allNetIds.get(playerId);
            if (memberships == null || memberships.isEmpty())
            {
                changed |= primaryNetIds.remove(playerId) != null;
                continue;
            }

            if (!primaryNetIds.containsKey(playerId))
            {
                primaryNetIds.put(playerId, getSmallestNetId(memberships));
                changed = true;
                continue;
            }

            int primaryNetId = primaryNetIds.get(playerId);
            if (primaryNetId == NO_PRIMARY_NET)
            {
                continue;
            }

            if (!memberships.contains(primaryNetId))
            {
                primaryNetIds.put(playerId, getSmallestNetId(memberships));
                changed = true;
            }
        }
        return changed;
    }

    /**
     * 获取一组网络 ID 中最小的那个，作为主网络回退目标。
     *
     * @param memberships 候选网络 ID 集合
     * @return 最小的网络 ID
     */
    private static int getSmallestNetId(LinkedHashSet<Integer> memberships)
    {
        int smallest = Integer.MAX_VALUE;
        for (int membership : memberships)
        {
            smallest = Math.min(smallest, membership);
        }
        return smallest;
    }

    /**
     * 服务端启动后重建运行时索引。
     * <p>
     * 注：服务器关闭时无需显式清空，因为我们只会在服务器启动后才使用内容。而每次启动都会自动重建。
     *
     * @param event 服务端启动事件
     */
    @SubscribeEvent
    private static void onServerStarted(ServerStartedEvent event)
    {
        PlayerNetIndex.get(event.getServer()).rebuildFromServer(event.getServer());
    }
}
