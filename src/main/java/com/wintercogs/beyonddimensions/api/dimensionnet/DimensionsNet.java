package com.wintercogs.beyonddimensions.api.dimensionnet;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.wintercogs.beyonddimensions.BeyondDimensions;
import com.mojang.serialization.DataResult;
import com.wintercogs.beyonddimensions.api.dimensionnet.data.NetDataType;
import com.wintercogs.beyonddimensions.api.event.dimensionnet.DimensionsNetEvent;
import com.wintercogs.beyonddimensions.api.registry.BDRegistries;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.AbstractUnorderedStackHandler;
import com.wintercogs.beyonddimensions.api.storage.key.ErrorData;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EnergyStackKey;
import com.wintercogs.beyonddimensions.util.PlayerNameHelper;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.*;
import java.util.function.UnaryOperator;


/**
 * 此类即模组概念中的“维度网络”，并实际负责存储和持久化数据
 * <p>
 * 使用{@link DimensionsNet#createNewNetForPlayer(Player, long, int)}来创建一个持久化保存的维度网络
 * <p>
 */
public class DimensionsNet extends SavedData
{
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String ATTACHMENTS_TAG = "attachments";
    private static final String QUARANTINE_TAG = "attachments_quarantine";
    static final String NET_DATA_PREFIX = "bd_net_";
    public static final int NO_PRIMARY_NET_ID = -1;
    public static final int MAX_NETWORK_NAME_LENGTH = 48;
    private static final int DELETED_ID = -99;

    private static final String SAVE_KEY_ID = "id";
    private static final String SAVE_KEY_OWNER = "owner";
    private static final String SAVE_KEY_MANAGERS = "managers";
    private static final String SAVE_KEY_PLAYERS = "players";
    private static final String SAVE_KEY_UNIFIED_STORAGE = "unified_storage";
    private static final String SAVE_KEY_DELETED = "deleted";
    private static final String SAVE_KEY_CUSTOM_NAME = "custom_name";

    private static final Codec<DimensionsNet> CODEC = CompoundTag.CODEC.comapFlatMap(DimensionsNet::parse, DimensionsNet::toTag);

    /**
     * 作为网络的唯一标识符，id从0开始，小于0的id均可以认为是无效网络
     * <p>
     * 被删除的网络均使用-99作为特殊标记
     */
    private int id;

    /**
     * 玩家自定义网络名。空字符串表示未命名，展示时回退到本地化默认名。
     */
    private String customName = "";

    /**
     * deleted为真则表示网络被删除，被删除的网络仍可被{@link SavedData}的方法获得，但不应该被使用
     * <p>
     * 此数据会随着SavedData持久化保存
     */
    public boolean deleted = false;

    /**
     * 网络所有者
     */
    private UUID owner;

    /**
     * 网络管理员，包含所有者
     */
    private final Set<UUID> managers = new HashSet<>();

    /**
     * 网络成员，包含所有的管理员
     */
    private final Set<UUID> players = new HashSet<>();

    /**
     * 通用存储空间，存储任何实现了{@link IStackKey}的资源类型
     */
    private final @NotNull UnifiedStorage unifiedStorage;

    /**
     * 挂接的数据，见 {@link NetDataType}
     */
    private final Map<NetDataType<?>, Object> attachments = new LinkedHashMap<>();

    /**
     * 类型未注册（例如附属未安装）的挂接数据，原样保留并写回存档
     */
    private final Map<String, Tag> unknownAttachments = new LinkedHashMap<>();

    /**
     * 类型已注册但解析失败的挂接数据，原样隔离保存，不会被自动采用或覆盖
     */
    private final Map<String, Tag> quarantinedAttachments = new LinkedHashMap<>();

    /**
     * 每种挂接数据上一次成功写出的内容，编码失败时沿用，不写成空值
     */
    private final Map<NetDataType<?>, Tag> lastWrittenAttachments = new HashMap<>();

    /**
     * 当前服务器载入的网络，由 {@link #tickLoaded} 每刻运行任务，服务器停止时清空
     */
    private static final Set<DimensionsNet> LOADED = Collections.newSetFromMap(new IdentityHashMap<>());

    /**
     * 构造函数
     *
     * @param temporary 为真则说明是临时网络，通常用于客户端菜单的同步，作为资源容器使用；临时网络不运行每刻任务
     */
    public DimensionsNet(boolean temporary)
    {
        unifiedStorage = new UnifiedStorage(this, AbstractUnorderedStackHandler.UiTimestampPolicy.AUTO);
        if (!temporary)
            LOADED.add(this);
    }

    /**
     * 每刻为所有已载入的网络运行 {@link NetTickTasks} 注册的任务，由 BD 注册到事件总线
     */
    public static void tickLoaded(ServerTickEvent.Pre event)
    {
        // 任务可能载入别的网络，因此遍历副本；新载入的网络从下一刻开始运行
        for (DimensionsNet net : List.copyOf(LOADED))
        {
            if (!net.deleted)
                net.onServerTick(event);
        }
    }

    /**
     * 服务器停止时忘掉它的网络，由 BD 注册到事件总线
     */
    public static void forgetLoaded(ServerStoppedEvent event)
    {
        LOADED.clear();
    }

    // 基本函数

    /**
     * 用于构造SavedData的工厂方法，一般来说，你不需要调用这个方法
     */
    public static DimensionsNet create()
    {
        return new DimensionsNet(false);
    }

    private static SavedDataType<@NotNull DimensionsNet> savedDataType(String netName)
    {
        return new SavedDataType<>(BeyondDimensions.makeId(netName),
                DimensionsNet::create, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    }

    private static HolderLookup.Provider currentRegistryAccess()
    {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null)
        {
            throw new IllegalStateException("Cannot access registry provider when server is unavailable");
        }
        return server.registryAccess();
    }

    /**
     * 用于创建一个维度网络，仅在服务端调用
     *
     * @param player                传入的玩家会作为网络所有者
     * @param defaultSlotCapability 新网络单个槽位可存储的容量
     * @param defaultSlotMaxSize    新网络所拥有的槽位数量
     * @return 返回新创建的维度网络，但如果传入的player加入了一个网络，只会返回其当前所在的网络
     */
    public static @Nullable DimensionsNet createNewNetForPlayer(Player player, long defaultSlotCapability, int defaultSlotMaxSize)
    {
        DimensionsNet net = DimensionsNet.getPrimaryNetFromPlayer(player);
        if (net != null) return net;

        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null)
        {
            int allocatedNetId = NetRegistryIndex.get(server).allocateNetId(server);
            String netDataName = DimensionsNet.buildNetDataName(allocatedNetId);
            DimensionsNet newNet = server.getDataStorage().computeIfAbsent(savedDataType(netDataName));
            newNet.setId(allocatedNetId);
            NetRegistryIndex.get(server).registerNet(server, allocatedNetId);
            newNet.setOwner(player.getUUID(), false);
            newNet.setDirty();
            newNet.unifiedStorage.setSlotCapacity(defaultSlotCapability);
            newNet.unifiedStorage.setSlotMaxSize(defaultSlotMaxSize);
            NeoForge.EVENT_BUS.post(new DimensionsNetEvent.Created(newNet));

            return newNet;
        }
        return null;
    }

    /**
     * 构建最新的，可用的网络名称，仅在服务端调用。
     * <p>
     * 该方法会通过网络注册表分配一个全新的、单调递增的网络 ID，并基于它构建数据名。
     * 该操作不会自动把网络登记为有效网络。
     *
     * @param dataProvider 用于获取SavedData
     * @return 最新可用的网络名称，内容为字符串："bd_net_<数字id>"
     */
    public static String buildNewNetName(@NotNull MinecraftServer dataProvider)
    {
        return buildNetDataName(NetRegistryIndex.get(dataProvider).allocateNetId(dataProvider));
    }

    /**
     * 根据网络 ID 构建其固定的数据存档名。
     *
     * @param netId 网络 ID
     * @return 对应的 SavedData 名称
     */
    public static String buildNetDataName(int netId)
    {
        return NET_DATA_PREFIX + netId;
    }

    /**
     * 尝试从数字id获取一个维度网络，仅在服务端调用
     *
     * @param id 数字id
     * @return 返回找到的网络，如果数字id对应的网络不存在或者不合法(例如被删除)，则直接返回null
     */
    public static @Nullable DimensionsNet getNetFromId(int id)
    {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return null;
        return getNetFromId(server, id);
    }

    static @Nullable DimensionsNet getNetFromId(@NotNull MinecraftServer server, int id)
    {
        if (id < 0) return null;

        DimensionsNet net = server.getDataStorage().get(savedDataType(buildNetDataName(id)));
        if (net != null && !net.deleted)
        {
            return net;
        }
        return null;
    }

    /**
     * 尝试从玩家获取维度网络，仅在服务端调用
     *
     * @param player 玩家
     * @return 返回玩家所在的维度网络，如果不存在，则返回null
     */
    @Deprecated(forRemoval = true)
    public static @Nullable DimensionsNet getNetFromPlayer(Player player)
    {
        return getPrimaryNetFromPlayer(player);
    }

    /**
     * 尝试从玩家获取主维度网络，仅在服务端调用。
     * <p>
     * 只看主网络：玩家即使仍然属于其他网络，只要主网络被显式清空，
     * 这里依然会返回 {@code null}。
     *
     * @param player 玩家
     * @return 玩家当前的主网络；如果没有主网络，则返回 {@code null}
     */
    public static @Nullable DimensionsNet getPrimaryNetFromPlayer(Player player)
    {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return null;

        PlayerNetIndex index = PlayerNetIndex.get(server);
        int primaryNetId = index.getPrimaryNetId(player.getUUID());
        if (primaryNetId == PlayerNetIndex.NO_PRIMARY_NET)
        {
            return null;
        }

        return getNetFromId(server, primaryNetId);
    }

    /**
     * 获取玩家所属的全部有效网络，仅在服务端调用。
     * <p>
     * 该接口返回运行时维护的全部成员网络，并会自动过滤已删除或无效的网络。
     * 返回结果不受主网络是否为空影响。
     *
     * @param player 玩家
     * @return 玩家所属的全部有效网络；如果没有任何成员网络，则返回空列表
     */
    public static @NotNull List<DimensionsNet> getAllNetFromPlayer(Player player)
    {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null)
        {
            return List.of();
        }

        PlayerNetIndex index = PlayerNetIndex.get(server);
        List<Integer> netIds = index.getAllNetIds(player.getUUID());
        if (netIds.isEmpty())
        {
            return List.of();
        }

        List<DimensionsNet> nets = new ArrayList<>(netIds.size());
        for (int netId : netIds)
        {
            DimensionsNet net = getNetFromId(server, netId);
            if (net != null)
            {
                nets.add(net);
            }
        }
        return nets;
    }

    /**
     * 判断玩家是否属于任意维度网络，仅在服务端调用。
     * <p>
     * 该方法检查的是全部成员关系，而不是主网络状态。
     *
     * @param player 玩家
     * @return 玩家只要仍属于任意网络，就返回 {@code true}
     */
    public static boolean hasAnyNet(Player player)
    {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server != null && PlayerNetIndex.get(server).hasAnyMembership(player.getUUID());
    }

    /**
     * 判断玩家当前是否拥有主网络，仅在服务端调用。
     *
     * @param player 玩家
     * @return 玩家存在主网络时返回 {@code true}
     */
    public static boolean hasPrimaryNet(Player player)
    {
        return getPrimaryNetFromPlayer(player) != null;
    }

    /**
     * 设置玩家的主网络，仅在服务端调用。
     * <p>
     * 传入 {@code null} 时会把玩家切换到空主网络状态，但不会移除其已有的成员网络。
     * 传入非空网络时，要求玩家已经属于该网络。
     *
     * @param player 玩家
     * @param net    目标主网络；传入 {@code null} 表示清空主网络
     * @return 主网络状态实际发生变化时返回 {@code true}
     */
    public static boolean setPrimaryNetForPlayer(Player player, @Nullable DimensionsNet net)
    {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null)
        {
            return false;
        }

        PlayerNetIndex index = PlayerNetIndex.get(server);
        return net == null
                ? index.setPrimary(player.getUUID(), PlayerNetIndex.NO_PRIMARY_NET)
                : index.setPrimary(player.getUUID(), net.getId());
    }

    /**
     * 清空玩家的主网络，仅在服务端调用。
     * <p>
     * 该操作不会移除玩家已有的成员关系，因此玩家仍然可能通过
     * {@link #getAllNetFromPlayer(Player)} 查到其他网络。
     *
     * @param player 玩家
     */
    public static void clearPrimaryNetForPlayer(Player player)
    {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null)
        {
            return;
        }

        PlayerNetIndex.get(server).clearPrimary(player.getUUID());
    }

    // 把从旧存档转换来的内容作为网络放进世界存档；网络未被删除时返回 true
    static boolean restore(MinecraftServer server, int id, CompoundTag tag)
    {
        DimensionsNet net = fromTag(tag);
        server.getDataStorage().set(savedDataType(buildNetDataName(id)), net);
        return !net.deleted;
    }

    // tag 是否为 {@link #toTag} 写下的这个网络；已删除的网络不保留编号
    static boolean isSaveOf(int id, CompoundTag tag)
    {
        return (tag.getBooleanOr(SAVE_KEY_DELETED, false) || tag.getIntOr(SAVE_KEY_ID, DELETED_ID) == id)
                && hasStorage(tag);
    }

    private static boolean hasStorage(CompoundTag tag)
    {
        return tag.getCompoundOrEmpty(SAVE_KEY_UNIFIED_STORAGE).getList("stacks").isPresent();
    }

    // 存储的结构坏掉时不读取这个网络：当成空的读出来，下次保存就会把文件覆盖
    private static DataResult<DimensionsNet> parse(CompoundTag tag)
    {
        if (tag.contains(SAVE_KEY_UNIFIED_STORAGE) && !hasStorage(tag))
            return DataResult.error(() -> "Damaged storage of dimensional network #" + tag.getIntOr(SAVE_KEY_ID, DELETED_ID) + ", the file is left as it is");
        return DataResult.success(fromTag(tag));
    }

    private static DimensionsNet fromTag(CompoundTag tag)
    {
        DimensionsNet net = new DimensionsNet(false);

        net.id = tag.getIntOr(SAVE_KEY_ID, DELETED_ID);
        net.customName = sanitizeCustomName(tag.getStringOr(SAVE_KEY_CUSTOM_NAME, ""));
        String owner = tag.getStringOr(SAVE_KEY_OWNER, "");
        if (!owner.isEmpty())
        {
            try
            {
                net.owner = UUID.fromString(owner);
            }
            catch (IllegalArgumentException e)
            {
                // 所有者坏掉时照常读出网络里的资源
                LOGGER.warn("Dimensional network #{}: skipped an unparsable owner UUID: {}", net.id, owner);
            }
        }

        // 解析不了的资源封装成错误数据，汇总成一条带网络 id 的日志
        try (ErrorData.Report ignored = ErrorData.report("dimensional network #" + net.id))
        {
            net.unifiedStorage.deserializeNBT(currentRegistryAccess(), tag.getCompoundOrEmpty(SAVE_KEY_UNIFIED_STORAGE));
        }

        if (tag.contains("EnergyStorage"))
        {
            CompoundTag energyTag = tag.getCompoundOrEmpty("EnergyStorage");
            if (energyTag.contains("Energy"))
            {
                net.unifiedStorage.restore(EnergyStackKey.INSTANCE, energyTag.getLongOr("Energy", 0L));
            }
        }

        readMembers(tag, SAVE_KEY_MANAGERS, net.managers, net.id);
        readMembers(tag, SAVE_KEY_PLAYERS, net.players, net.id);
        net.readAttachments(tag, currentRegistryAccess());
        net.deleted = tag.getBooleanOr(SAVE_KEY_DELETED, false);

        return net;
    }

    private CompoundTag toTag()
    {
        CompoundTag tag = new CompoundTag();

        tag.putInt(SAVE_KEY_ID, this.id);
        if (!this.customName.isEmpty())
        {
            tag.putString(SAVE_KEY_CUSTOM_NAME, this.customName);
        }
        if (this.owner != null)
        {
            tag.putString(SAVE_KEY_OWNER, this.owner.toString());
        }

        ListTag managerListTag = new ListTag();
        for (UUID manager : managers)
        {
            managerListTag.add(StringTag.valueOf(manager.toString()));
        }
        tag.put(SAVE_KEY_MANAGERS, managerListTag);

        ListTag playerListTag = new ListTag();
        for (UUID player : players)
        {
            playerListTag.add(StringTag.valueOf(player.toString()));
        }
        tag.put(SAVE_KEY_PLAYERS, playerListTag);

        HolderLookup.Provider registryAccess = currentRegistryAccess();
        tag.put(SAVE_KEY_UNIFIED_STORAGE, unifiedStorage.serializeNBT(registryAccess));
        tag.putBoolean(SAVE_KEY_DELETED, this.deleted);

        writeAttachments(tag, registryAccess);

        return tag;
    }

    // 成员 UUID 逐个解析：坏掉的一条只跳过它本身
    private static void readMembers(CompoundTag tag, String key, Set<UUID> into, int netId)
    {
        for (Tag entry : tag.getListOrEmpty(key))
        {
            String member = entry.asString().orElse(null);
            try
            {
                into.add(UUID.fromString(Objects.requireNonNullElse(member, "")));
            }
            catch (IllegalArgumentException e)
            {
                LOGGER.warn("Dimensional network #{}: skipped an unparsable player UUID in {}: {}", netId, key, entry);
            }
        }
    }

    // ---- 挂接数据 ----

    /**
     * 这种挂接数据的值；网络还没有时以默认值建立
     */
    @SuppressWarnings("unchecked")
    public <T> T getOrCreateData(NetDataType<T> type)
    {
        Object value = attachments.get(type);
        if (value == null)
        {
            value = type.createDefault();
            attachments.put(type, value);
            markChanged(type);
        }
        return (T) value;
    }

    // 只在内存中的数据改动后不必保存网络
    private void markChanged(NetDataType<?> type)
    {
        if (type.isPersistent())
            setDirty();
    }

    /**
     * 这种挂接数据的值，网络没有时为空，不会新建
     */
    @SuppressWarnings("unchecked")
    public <T> Optional<T> getExistingData(NetDataType<T> type)
    {
        return Optional.ofNullable((T) attachments.get(type));
    }

    public boolean hasData(NetDataType<?> type)
    {
        return attachments.containsKey(type);
    }

    /**
     * 替换这种挂接数据的值并标记保存
     *
     * @return 原来的值，没有时为 null
     */
    @SuppressWarnings("unchecked")
    public <T> @Nullable T setData(NetDataType<T> type, T value)
    {
        Object previous = attachments.put(type, Objects.requireNonNull(value));
        markChanged(type);
        return (T) previous;
    }

    /**
     * 用 update 的结果替换这种挂接数据的值（没有时先取默认值）并标记保存
     *
     * @return 新的值
     */
    public <T> T updateData(NetDataType<T> type, UnaryOperator<T> update)
    {
        T next = Objects.requireNonNull(update.apply(getOrCreateData(type)));
        attachments.put(type, next);
        markChanged(type);
        return next;
    }

    /**
     * 移除这种挂接数据
     *
     * @return 移除的值，没有时为空
     */
    @SuppressWarnings("unchecked")
    public <T> Optional<T> removeData(NetDataType<T> type)
    {
        Object previous = attachments.remove(type);
        if (previous != null)
        {
            lastWrittenAttachments.remove(type);
            markChanged(type);
        }
        return Optional.ofNullable((T) previous);
    }

    private void writeAttachments(CompoundTag tag, HolderLookup.Provider registryAccess)
    {
        CompoundTag out = new CompoundTag();
        unknownAttachments.forEach(out::put);
        RegistryOps<Tag> ops = registryAccess.createSerializationContext(NbtOps.INSTANCE);
        for (Map.Entry<NetDataType<?>, Object> entry : attachments.entrySet())
        {
            NetDataType<?> type = entry.getKey();
            if (!type.isPersistent())
                continue;
            Identifier typeId = BDRegistries.NET_DATA_TYPES.getKey(type);
            if (typeId == null)
            {
                LOGGER.error("Dimensional network #{}: an attached data type is not registered in {} and cannot be saved", id, BDRegistries.NET_DATA_TYPE_KEY.identifier());
                continue;
            }
            Tag encoded = encodeAttachment(type, entry.getValue(), ops);
            if (encoded != null)
                lastWrittenAttachments.put(type, encoded);
            else
                encoded = lastWrittenAttachments.get(type);
            if (encoded != null)
                out.put(typeId.toString(), encoded);
        }
        if (!out.isEmpty())
            tag.put(ATTACHMENTS_TAG, out);
        if (!quarantinedAttachments.isEmpty())
        {
            CompoundTag quarantine = new CompoundTag();
            quarantinedAttachments.forEach(quarantine::put);
            tag.put(QUARANTINE_TAG, quarantine);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> @Nullable Tag encodeAttachment(NetDataType<T> type, Object value, RegistryOps<Tag> ops)
    {
        try
        {
            DataResult<Tag> result = type.codec().encodeStart(ops, (T) value);
            if (result.result().isPresent())
                return result.result().get();
            LOGGER.error("Dimensional network #{}: failed to encode attached data {}, keeping the last saved content: {}", id,
                    BDRegistries.NET_DATA_TYPES.getKey(type), result.error().map(DataResult.Error::message).orElse(""));
        }
        catch (Throwable e)
        {
            LOGGER.error("Dimensional network #{}: error while encoding attached data {}, keeping the last saved content", id, BDRegistries.NET_DATA_TYPES.getKey(type), e);
        }
        return null;
    }

    private void readAttachments(CompoundTag tag, HolderLookup.Provider registryAccess)
    {
        // 先读出已在隔离中的数据，新解析失败的另起键名，不会覆盖它们
        CompoundTag quarantine = tag.getCompoundOrEmpty(QUARANTINE_TAG);
        for (String key : quarantine.keySet())
            quarantinedAttachments.put(key, quarantine.get(key));
        if (!quarantine.isEmpty())
            LOGGER.warn("Dimensional network #{}: {} attached data entries are quarantined: {}", id, quarantine.size(), quarantine.keySet());

        RegistryOps<Tag> ops = registryAccess.createSerializationContext(NbtOps.INSTANCE);
        CompoundTag in = tag.getCompoundOrEmpty(ATTACHMENTS_TAG);
        for (String key : in.keySet())
        {
            Tag raw = in.get(key);
            Identifier typeId = Identifier.tryParse(key);
            NetDataType<?> type = typeId == null ? null : BDRegistries.NET_DATA_TYPES.getValue(typeId);
            if (type == null)
            {
                unknownAttachments.put(key, raw);
                continue;
            }
            // 这种数据现在只在内存中，存档里留下的旧内容不再读取
            if (!type.isPersistent())
                continue;
            String failure = decodeAttachment(type, raw, ops);
            if (failure != null)
            {
                quarantine(key, raw);
                LOGGER.error("Dimensional network #{}: attached data {} cannot be parsed and is kept in quarantine as is: {}", id, key, failure);
            }
        }
        if (!unknownAttachments.isEmpty())
            LOGGER.warn("Dimensional network #{}: {} attached data entries have unregistered types (is their mod missing?), kept as is: {}", id, unknownAttachments.size(), unknownAttachments.keySet());
    }

    // 解析成功时放入挂接数据并返回 null，失败时返回原因
    private <T> @Nullable String decodeAttachment(NetDataType<T> type, Tag raw, RegistryOps<Tag> ops)
    {
        try
        {
            DataResult<T> result = type.codec().parse(ops, raw);
            if (result.result().isPresent())
            {
                attachments.put(type, result.result().get());
                lastWrittenAttachments.put(type, raw);
                return null;
            }
            return result.error().map(DataResult.Error::message).orElse("unknown");
        }
        catch (Throwable e)
        {
            return e.toString();
        }
    }

    // 合并网络时并入对方的挂接数据，两边都有时按类型声明的方式合并
    private void absorbAttachments(DimensionsNet other)
    {
        for (Map.Entry<NetDataType<?>, Object> entry : other.attachments.entrySet())
            absorbAttachment(entry.getKey(), entry.getValue());
        other.unknownAttachments.forEach((key, raw) -> {
            if (unknownAttachments.putIfAbsent(key, raw) != null)
                quarantine(key + "@net" + other.id, raw);
        });
        other.quarantinedAttachments.forEach(this::quarantine);
    }

    // 放入隔离区；键名已被占用时加序号，不覆盖已有的数据
    private void quarantine(String key, Tag raw)
    {
        String free = key;
        for (int n = 2; quarantinedAttachments.containsKey(free); n++)
            free = key + "#" + n;
        quarantinedAttachments.put(free, raw);
    }

    @SuppressWarnings("unchecked")
    private <T> void absorbAttachment(NetDataType<T> type, Object absorbed)
    {
        T kept = (T) attachments.get(type);
        attachments.put(type, kept == null ? (T) absorbed : type.merge(kept, (T) absorbed));
    }


    // 功能函数

    /**
     * 获取网络id
     */
    public int getId()
    {
        return id;
    }

    /**
     * 获取用于展示的网络名。自定义名为空时，返回本地化默认名。
     */
    public Component getNetworkName()
    {
        return getNetworkName(this.id, this.customName);
    }

    /**
     * 供客户端快照等没有 DimensionsNet 实例的场景复用同一命名规则。
     */
    public static Component getNetworkName(int netId, @Nullable String customName)
    {
        String sanitizedName = sanitizeCustomName(customName);
        if (!sanitizedName.isEmpty())
        {
            return Component.literal(sanitizedName);
        }

        return Component.translatable("menu.text.beyonddimensions.net.default_name", netId);
    }

    public String getCustomName()
    {
        return customName;
    }

    public boolean hasCustomName()
    {
        return !customName.isEmpty();
    }

    public void setCustomName(@Nullable String customName)
    {
        String sanitizedName = sanitizeCustomName(customName);
        if (Objects.equals(this.customName, sanitizedName))
        {
            return;
        }

        this.customName = sanitizedName;
        setDirty();
    }

    /**
     * 设置网络id
     */
    public void setId(int Id)
    {
        this.id = Id;
        setDirty();
    }

    /**
     * 获取网络所有者的uuid
     */
    public UUID getOwner()
    {
        return owner;
    }

    /**
     * 设置新的网络所有者
     * <p>
     * 注意，这不会把原所有者从网络中删除，他会成为网络管理员
     */
    public void setOwner(UUID owner)
    {
        setOwner(owner, true);
    }

    private void setOwner(UUID owner, boolean dispatchEvent)
    {
        UUID beforeOwner = this.owner;

        this.owner = owner;
        addManager(owner, false);
        setDirty();

        if (dispatchEvent && beforeOwner != null && !beforeOwner.equals(owner))
        {
            NeoForge.EVENT_BUS.post(new DimensionsNetEvent.OwnerChanged(this, beforeOwner, owner));
        }
    }

    /**
     * 获取包含所有管理员uuid的集合
     */
    public Set<UUID> getManagers()
    {
        return managers;
    }

    /**
     * 添加一个网络管理员
     *
     * @param managerId 新增管理员的uuid
     */
    public void addManager(UUID managerId)
    {
        addManager(managerId, true);
    }

    private void addManager(UUID managerId, boolean dispatchEvent)
    {
        Objects.requireNonNull(managerId);
        boolean wasMember = players.contains(managerId);
        boolean managerAdded = managers.add(managerId);
        boolean playerAdded = addPlayer(managerId, false);

        if (!managerAdded && !playerAdded)
        {
            return;
        }

        if (managerAdded && !playerAdded)
        {
            setDirty();
        }

        if (dispatchEvent && managerAdded)
        {
            DimensionsNetEvent.MemberChangeState changeState = wasMember
                    ? DimensionsNetEvent.MemberChangeState.PROMOTED_TO_MANAGER
                    : DimensionsNetEvent.MemberChangeState.JOINED_AS_MANAGER;
            NeoForge.EVENT_BUS.post(new DimensionsNetEvent.MemberChanged(this, managerId, changeState));
        }
    }

    /**
     * 移除一个网络管理员，该管理员将会降级为成员
     * <p>
     * 不能直接移除当前所有者
     */
    public void removeManager(UUID managerId)
    {
        Objects.requireNonNull(managerId);
        if (managerId.equals(owner))
        {
            return;
        }
        if (managers.remove(managerId))
        {
            setDirty();
            NeoForge.EVENT_BUS.post(new DimensionsNetEvent.MemberChanged(
                    this,
                    managerId,
                    DimensionsNetEvent.MemberChangeState.DEMOTED_TO_MEMBER
            ));
        }
    }

    /**
     * 获取当前网络所有的玩家集合
     */
    public Set<UUID> getPlayers()
    {
        return players;
    }

    /**
     * 添加一个网络成员
     */
    public void addPlayer(UUID playerId)
    {
        addPlayer(playerId, true);
    }

    private boolean addPlayer(UUID playerId, boolean dispatchEvent)
    {
        Objects.requireNonNull(playerId);
        if (players.add(playerId))
        {
            syncPlayerMembership(playerId, true);
            setDirty();

            if (dispatchEvent)
            {
                DimensionsNetEvent.MemberChangeState changeState = managers.contains(playerId)
                        ? DimensionsNetEvent.MemberChangeState.JOINED_AS_MANAGER
                        : DimensionsNetEvent.MemberChangeState.JOINED_AS_MEMBER;
                NeoForge.EVENT_BUS.post(new DimensionsNetEvent.MemberChanged(this, playerId, changeState));
            }
            return true;
        }
        return false;
    }

    /**
     * 从网络踢出一个玩家，你不能直接移除当前所有者
     * <p>
     * 但是你可以直接移除任何其他成员
     */
    public void removePlayer(UUID playerId)
    {
        removePlayer(playerId, true);
    }

    /**
     * 让一个玩家主动离开网络，你不能让当前所有者直接离开。
     */
    public void leavePlayer(UUID playerId)
    {
        removePlayer(playerId, false);
    }

    private void removePlayer(UUID playerId, boolean kicked)
    {
        Objects.requireNonNull(playerId);
        if (playerId.equals(owner))
        {
            return;
        }
        if (players.remove(playerId))
        {
            boolean wasManager = managers.remove(playerId);
            syncPlayerRemoval(playerId);
            setDirty();

            DimensionsNetEvent.MemberChangeState changeState;
            if (kicked)
            {
                changeState = wasManager
                        ? DimensionsNetEvent.MemberChangeState.KICKED_AS_MANAGER
                        : DimensionsNetEvent.MemberChangeState.KICKED_AS_MEMBER;
            }
            else
            {
                changeState = wasManager
                        ? DimensionsNetEvent.MemberChangeState.LEFT_AS_MANAGER
                        : DimensionsNetEvent.MemberChangeState.LEFT_AS_MEMBER;
            }
            NeoForge.EVENT_BUS.post(new DimensionsNetEvent.MemberChanged(this, playerId, changeState));
        }
    }

    /**
     * 传入的玩家是否为所有者
     *
     * @param player 玩家
     * @return 是所有者则返回真
     */
    public boolean isOwner(Player player)
    {
        return player.getUUID().equals(getOwner());
    }

    /**
     * 传入的玩家uuid是否为所有者
     *
     * @param playerId 玩家的uuid
     * @return 是所有者则返回真
     */
    public boolean isOwner(UUID playerId)
    {
        return playerId.equals(getOwner());
    }

    /**
     * 传入的玩家是否为管理员
     */
    public boolean isManager(Player player)
    {
        return managers.contains(player.getUUID());
    }

    /**
     * 传入的玩家uuid是否为管理员
     */
    public boolean isManager(UUID playerId)
    {
        return managers.contains(playerId);
    }

    /**
     * 合并另一个网络，其所有资源，玩家均被合并，但其绑定的方块会自动解绑（通过标记另一个网络为被删除实现）
     * <p>
     * 仅在服务端使用
     *
     * @param otherNet 被合并的网络
     */
    public void mergeOtherNet(DimensionsNet otherNet)
    {
        // 合并玩家和管理员
        for (Map.Entry<UUID, PlayerPermissionInfo> entry : otherNet.getPlayerPermissionInfoMap(ServerLifecycleHooks.getCurrentServer()).entrySet())
        {
            if (entry.getValue().level() == NetPermissionlevel.Owner || entry.getValue().level() == NetPermissionlevel.Manager)
                addManager(entry.getKey());
            else if (entry.getValue().level() == NetPermissionlevel.Member)
                addPlayer(entry.getKey());
        }
        // 合并统一存储：原样并入，不受容量与种类上限约束
        for (KeyAmount stack : otherNet.getUnifiedStorage().getStorage())
        {
            unifiedStorage.restore(stack.key(), stack.amount());
        }
        unifiedStorage.onChange();
        absorbAttachments(otherNet);
        setDirty();

        // 销毁另一个网络
        otherNet.destroySelf();
    }

    /**
     * 销毁当前网络
     */
    public void destroySelf()
    {
        if (this.deleted)
        {
            return;
        }

        int previousNetId = this.id;
        DimensionsNetEvent.Destroyed destroyedEvent = new DimensionsNetEvent.Destroyed(
                previousNetId,
                this.customName,
                List.copyOf(this.unifiedStorage.getStorage()),
                this.owner,
                Set.copyOf(this.managers),
                Set.copyOf(this.players),
                Map.copyOf(this.attachments)
        );

        List<UUID> playerIds = new ArrayList<>(this.players);
        for (UUID playerId : playerIds)
        {
            syncPlayerRemoval(playerId, previousNetId);
        }

        // 这里有一些问题。即我们实际上无法删除已经存在的SaveData。
        // 所以我们要做的是巧妙地将此SaveData有关数据指向移除。
        // 然后将所有对应的存储容量设置为0
        this.owner = null;
        this.managers.clear();
        this.players.clear();
        this.id = DELETED_ID; // 用-99作为被删除的特殊标记
        this.unifiedStorage.clearStorage();
        // 容量与种类上限清零：还持有这份存储的界面与设备再存入时会被原样退回
        this.unifiedStorage.setSlotCapacity(0);
        this.unifiedStorage.setSlotMaxSize(0);
        this.attachments.clear();
        this.unknownAttachments.clear();
        this.quarantinedAttachments.clear();
        this.lastWrittenAttachments.clear();
        this.deleted = true;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null)
        {
            NetRegistryIndex.get(server).unregisterNet(server, previousNetId);
        }
        setDirty();
        NeoForge.EVENT_BUS.post(destroyedEvent);
    }


    /**
     * 获取一份当前网络所有玩家的UUID以及其对应的最高权限等级的映射
     */
    public HashMap<UUID, PlayerPermissionInfo> getPlayerPermissionInfoMap(@NotNull MinecraftServer dataProvider)
    {

        HashMap<UUID, PlayerPermissionInfo> infoMap = new HashMap<>();
        for (UUID playerId : players)
        {
            if (isOwner(playerId))
            {
                infoMap.put(playerId, new PlayerPermissionInfo(PlayerNameHelper.getPlayerNameByUUID(playerId, dataProvider), NetPermissionlevel.Owner));
            }
            else if (isManager(playerId))
            {
                infoMap.put(playerId, new PlayerPermissionInfo(PlayerNameHelper.getPlayerNameByUUID(playerId, dataProvider), NetPermissionlevel.Manager));
            }
            else
            {
                infoMap.put(playerId, new PlayerPermissionInfo(PlayerNameHelper.getPlayerNameByUUID(playerId, dataProvider), NetPermissionlevel.Member));
            }
        }
        return infoMap;
    }

    /**
     * 获取当前网络所携带的统一存储空间，统一存储空间是网络存储资源的地方
     *
     * @return 当前网络的统一存储空间
     */
    public @NotNull UnifiedStorage getUnifiedStorage()
    {
        return this.unifiedStorage;
    }

    /**
     * 运行 {@link NetTickTasks} 注册的任务。由 {@link #tickLoaded} 统一调用
     */
    public void onServerTick(ServerTickEvent.Pre event)
    {
        NetTickTasks.run(this);
    }

    private void syncPlayerMembership(UUID playerId, boolean switchPrimary)
    {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || id < 0)
        {
            return;
        }

        PlayerNetIndex.get(server).addMembership(playerId, id, switchPrimary);
    }

    private void syncPlayerRemoval(UUID playerId)
    {
        syncPlayerRemoval(playerId, this.id);
    }

    private static void syncPlayerRemoval(UUID playerId, int netId)
    {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || netId < 0)
        {
            return;
        }

        PlayerNetIndex.get(server).removeMembership(playerId, netId);
    }

    private static String sanitizeCustomName(@Nullable String customName)
    {
        if (customName == null)
        {
            return "";
        }

        String trimmedName = customName.trim();
        if (trimmedName.isEmpty())
        {
            return "";
        }

        StringBuilder builder = new StringBuilder(Math.min(trimmedName.length(), MAX_NETWORK_NAME_LENGTH));
        int appendedCodePoints = 0;
        for (int offset = 0; offset < trimmedName.length() && appendedCodePoints < MAX_NETWORK_NAME_LENGTH; )
        {
            int codePoint = trimmedName.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (Character.isISOControl(codePoint))
            {
                continue;
            }

            builder.appendCodePoint(codePoint);
            appendedCodePoints++;
        }
        return builder.toString().trim();
    }
}
