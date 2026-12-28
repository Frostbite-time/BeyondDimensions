package com.wintercogs.beyonddimensions.common.block.entity;

import com.wintercogs.beyonddimensions.api.machine.Machine;
import com.wintercogs.beyonddimensions.api.machine.MachineSetting;
import com.wintercogs.beyonddimensions.api.machine.MachineSettings;
import com.wintercogs.beyonddimensions.api.machine.MachineType;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.common.init.BDMachineSettings;
import com.wintercogs.beyonddimensions.common.item.MatterCompressionBall;
import com.wintercogs.beyonddimensions.common.machine.BaseMachine;
import com.wintercogs.beyonddimensions.common.machine.setting.RedStoneControlMode;
import com.wintercogs.beyonddimensions.util.BDSaveData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.NotNull;

/**
 * 方块机器：步进时间与红石控制，设置按机器类型统一保存（{@link Machine}），配置卡与设置页都经它读写
 */
public abstract class BaseMachineBlockEntity extends NetedBlockEntity implements BaseMachine, Machine
{
    public BaseMachineBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState)
    {
        super(type, pos, blockState);
    }

    private MachineSettings settings = MachineSettings.EMPTY;
    public int stepTick = 0;

    public static void tick(Level level, BlockPos pos, BlockState state, BaseMachineBlockEntity blockEntity)
    {
        if (level.isClientSide())
            return;

        blockEntity.working();
    }

    @Override
    public MachineSettings settings()
    {
        return settings;
    }

    @Override
    public void setSettings(MachineSettings settings)
    {
        if (this.settings.equals(settings))
            return;
        this.settings = settings;
        onSettingsChanged();
    }

    /**
     * 搬运时两边都收不下的资源装进物质球掉在方块处，不能丢掉
     */
    protected final void dropLeftover(IStackKey<?> key, long amount)
    {
        if (!(level instanceof ServerLevel serverLevel) || amount <= 0L)
            return;
        // 不用 Block.popResource：它在关闭方块掉落的游戏规则时什么都不掉
        ItemEntity dropped = new ItemEntity(serverLevel, worldPosition.getX() + 0.5, worldPosition.getY() + 1.0, worldPosition.getZ() + 0.5, MatterCompressionBall.holding(key, amount));
        dropped.setDefaultPickUpDelay();
        serverLevel.addFreshEntity(dropped);
    }

    /**
     * 设置改变之后标记保存；子类可以追加，例如刷新能力
     */
    protected void onSettingsChanged()
    {
        setChanged();
    }

    @Override
    public RedStoneControlMode getControlMode()
    {
        return machineType().has(BDMachineSettings.REDSTONE.get()) ? setting(BDMachineSettings.REDSTONE.get()) : RedStoneControlMode.IGNORE;
    }

    public void setControlMode(RedStoneControlMode controlMode)
    {
        setSetting(BDMachineSettings.REDSTONE.get(), controlMode);
    }

    @Override
    public boolean hasRedStoneSignal()
    {
        return level.getBestNeighborSignal(worldPosition) > 0;
    }

    @Override
    public int getStepTick()
    {
        return stepTick;
    }

    @Override
    public void setStepTick(int newTick)
    {
        this.stepTick = newTick;
    }

    @Override
    protected void loadAdditional(@NotNull ValueInput input)
    {
        super.loadAdditional(input);
        this.settings = readSettings(machineType(), BDSaveData.whole(input));
        invalidateCapabilities(); // 面配置可能变了
        this.stepTick = input.getIntOr("step_tick", 0);
    }

    @Override
    protected void saveAdditional(@NotNull ValueOutput output)
    {
        super.saveAdditional(output);
        output.store(SETTINGS, CompoundTag.CODEC, settings.toTag());
        output.putInt("step_tick", stepTick);
    }

    /**
     * 读出机器的设置：新存档在 settings 下，旧存档按设置登记的旧写法读出
     */
    public static MachineSettings readSettings(MachineType type, CompoundTag tag)
    {
        if (tag.get(SETTINGS) instanceof CompoundTag)
            return MachineSettings.fromTag(tag.getCompoundOrEmpty(SETTINGS));
        MachineSettings legacy = MachineSettings.EMPTY;
        for (MachineType.Entry<?> entry : type.settings())
            legacy = readLegacy(entry.setting(), tag, legacy);
        return legacy;
    }

    private static <T> MachineSettings readLegacy(MachineSetting<T> setting, CompoundTag tag, MachineSettings into)
    {
        return setting.readLegacy(tag).map(value -> into.with(setting, value)).orElse(into);
    }
}
