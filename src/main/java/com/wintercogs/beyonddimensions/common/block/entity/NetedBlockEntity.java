package com.wintercogs.beyonddimensions.common.block.entity;

import com.wintercogs.beyonddimensions.BeyondDimensions;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.event.dimensionnet.NetedBlockEvent;
import com.wintercogs.beyonddimensions.common.block.NetedBlock;
import com.wintercogs.beyonddimensions.common.block.orientation.FacingRule;
import com.wintercogs.beyonddimensions.util.BDSaveData;
import com.wintercogs.beyonddimensions.util.SaveOrigin;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

public abstract class NetedBlockEntity extends BlockEntity
{
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String NET_ID = "net_id";
    private static final String LEGACY_NET_ID = "netId";

    // 存储接口所对应的维度网络id，用于和维度网络交互
    private int netId = -1;// 初始化为-1，任何小于0（不包括0）的id表示未绑定网络
    private DimensionsNet net = null; //缓存net
    private List<Runnable> onNetChangeRunnables = new ArrayList<>();

    public NetedBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState)
    {
        super(type, pos, blockState);
    }

    public int getNetId()
    {
        return netId;
    }

    public void setNetId(int id)
    {
        if (this.netId == id)
            return;

        int previousNetId = this.netId;
        this.netId = id;

        // 标识符变化时更新缓存
        if (level != null)
        {
            refreshNetCache();
            invalidateCapabilities(); // 相邻方块缓存的能力还指向原来的网络
            setChanged();
            syncToClient();

            if (level instanceof ServerLevel serverLevel && getBlockState().getBlock() instanceof NetedBlock block)
            {
                if (previousNetId >= 0)
                {
                    NeoForge.EVENT_BUS.post(new NetedBlockEvent.Unbound(
                            previousNetId, serverLevel, worldPosition, getBlockState(), block, this
                    ));
                }
                if (id >= 0)
                {
                    NeoForge.EVENT_BUS.post(new NetedBlockEvent.Bound(
                            id, serverLevel, worldPosition, getBlockState(), block, this
                    ));
                }
            }
        }
    }

    public void clearNetId()
    {
        setNetId(-1);
    }

    // 方块被移除时解绑，发出 NetedBlockEvent.Unbound；此后方块实体就不在世界里了
    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state)
    {
        super.preRemoveSideEffects(pos, state);
        if (level instanceof ServerLevel && netId >= 0)
            clearNetId();
    }

    public void setNetIdFromPlayer(ServerPlayer player)
    {
        DimensionsNet net = DimensionsNet.getPrimaryNetFromPlayer(player);
        if (net != null)
        {
            setNetId(net.getId());
        }
    }

    public void setNetIdFromPlayerOrClean(ServerPlayer player)
    {
        DimensionsNet net = DimensionsNet.getPrimaryNetFromPlayer(player);
        if (net != null)
        {
            setNetId(net.getId());
        }
        else
        {
            clearNetId();
        }
    }

    public DimensionsNet getNet()
    {
        if (netId >= 0) // netId作为方块网络的第一标识符高于缓存
        {
            if (net == null || net.deleted)
            {
                // 当缓存无效时尝试更正
                refreshNetCache();
            }
            return net; // 返回最终缓存
        }
        else
        {
            return null;
        }
    }

    // 更新网络缓存
    protected void refreshNetCache()
    {
        if (getLevel() instanceof ServerLevel)
        {
            DimensionsNet netCache = DimensionsNet.getNetFromId(netId);
            if (netCache != null && !netCache.deleted)
            {
                net = netCache;
            }
            else
            {
                net = null;
            }
        }
    }

    // 朝向变化后各面的能力不同，任何改动方块状态的方式都会经过这里；熔炉点火之类的变化不影响能力
    @Override
    @SuppressWarnings("deprecation")
    public void setBlockState(@NotNull BlockState state)
    {
        boolean turned = !FacingRule.orientation(state).equals(FacingRule.orientation(getBlockState()));
        super.setBlockState(state);
        if (turned)
            invalidateCapabilities();
    }

    public void addNetChangeTask(Runnable runnable)
    {
        onNetChangeRunnables.add(runnable);
    }

    public void onNetChange()
    {
        for (Runnable runnable : onNetChangeRunnables)
            runnable.run();
    }

    @Override
    public void setChanged()
    {
        super.setChanged();
        onNetChange();
    }

    @Override
    protected void loadAdditional(@NotNull ValueInput input)
    {
        super.loadAdditional(input);
        readNetId(input);
        invalidateCapabilities(); // 命令、结构和带数据的方块物品会直接改动世界里的方块实体
    }

    @Override
    protected void saveAdditional(@NotNull ValueOutput output)
    {
        super.saveAdditional(output);
        output.putInt(NET_ID, this.netId);
    }

    @Override
    public void onLoad()
    {
        // 完成读取后刷新一次缓存
        super.onLoad();
        refreshNetCache();
    }

    /**
     * 区块包与方块更新包带给客户端的数据，只含 {@link #saveClientData} 写出的字段：
     * 整份存档可能大到让区块包超过协议上限
     */
    @Override
    public final @NotNull CompoundTag getUpdateTag(@NotNull HolderGetter.Provider registries)
    {
        try (ProblemReporter.ScopedCollector reporter = new ProblemReporter.ScopedCollector(this.problemPath(), LOGGER))
        {
            TagValueOutput output = TagValueOutput.createWithContext(reporter, registries);
            saveClientData(output);
            return output.buildResult();
        }
    }

    @Override
    public final @Nullable Packet<ClientGamePacketListener> getUpdatePacket()
    {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /**
     * 在客户端执行：随区块包收到 {@link #getUpdateTag} 的数据
     */
    @Override
    public final void handleUpdateTag(@NotNull ValueInput input)
    {
        loadClientData(input);
    }

    /**
     * 在客户端执行：收到方块更新包
     */
    @Override
    public final void onDataPacket(@NotNull Connection connection, @NotNull ValueInput input)
    {
        loadClientData(input);
    }

    /**
     * 在服务端写出客户端需要读取的字段，区块包与方块更新包共用；子类追加时先调用 super
     */
    protected void saveClientData(ValueOutput output)
    {
        output.putInt(NET_ID, netId);
    }

    /**
     * 在客户端读入 {@link #saveClientData} 写出的字段。收到的不是完整存档，字段可能缺失；子类追加时先调用 super
     */
    protected void loadClientData(ValueInput input)
    {
        readNetId(input);
    }

    // 没有这个字段时保持原值；旧存档的键名是 netId
    private void readNetId(ValueInput input)
    {
        // 先用其他 26.x 打开过的 1.21.1 存档没有导入旧网络，旧编号可能已经属于别人的网络，旧机器改为未绑定
        if (BDSaveData.isMachineFrom1211(input) && SaveOrigin.ofWorld() != SaveOrigin.IMPORTED)
        {
            this.netId = -1;
            BeyondDimensions.LOGGER.warn("Unbound {} at {}: it was placed on Minecraft 1.21.1, whose networks were not imported into this world", getType().builtInRegistryHolder().key().identifier(), worldPosition);
            return;
        }
        int previousNetId = this.netId;
        this.netId = input.getIntOr(NET_ID, input.getIntOr(LEGACY_NET_ID, previousNetId));
        if (this.netId != previousNetId)
            this.net = null; // 缓存的还是原来的网络
    }

    /**
     * 在服务端调用：{@link #saveClientData} 写出的数据改变后，把它发给附近的玩家
     */
    protected final void syncToClient()
    {
        if (level != null && !level.isClientSide())
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    protected HolderLookup.Provider lookupProvider()
    {
        if (this.level != null)
        {
            return this.level.registryAccess();
        }

        if (ServerLifecycleHooks.getCurrentServer() != null)
        {
            return ServerLifecycleHooks.getCurrentServer().registryAccess();
        }

        throw new IllegalStateException("No registry lookup provider available for block entity serialization");
    }
}
