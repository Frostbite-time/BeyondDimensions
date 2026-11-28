package com.wintercogs.beyonddimensions.common.block.entity;

import com.wintercogs.beyonddimensions.api.capability.helper.ordered.ItemStackTypedHandler;
import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.ordered.StackHandler;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EnergyStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.FluidStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.api.util.CombinedItemHandlerWrapper;
import com.wintercogs.beyonddimensions.util.ResourceTransfer;
import com.wintercogs.beyonddimensions.common.block.BaseNetFurnaceBlock;
import com.wintercogs.beyonddimensions.common.init.BDDataComponents;
import com.wintercogs.beyonddimensions.common.init.BDFluids;
import com.wintercogs.beyonddimensions.common.init.BDItems;
import com.wintercogs.beyonddimensions.common.init.BDMachineSettings;
import com.wintercogs.beyonddimensions.common.item.MatterCompressionBall;
import com.wintercogs.beyonddimensions.common.item.XpExchangeItem;
import com.wintercogs.beyonddimensions.common.machine.MachineSides;
import com.wintercogs.beyonddimensions.common.machine.setting.AutoSortMode;
import com.wintercogs.beyonddimensions.common.machine.setting.PopMode;
import com.wintercogs.beyonddimensions.common.machine.setting.ReceiveMode;
import com.wintercogs.beyonddimensions.common.machine.setting.SideMode;
import com.wintercogs.beyonddimensions.common.menu.NetFurnaceMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public abstract class BaseNetFurnaceBlockEntity<R extends AbstractCookingRecipe> extends BaseMachineBlockEntity
        implements MenuProvider
{
    /**
     * 同时处理的任务格数
     */
    private static final int capacity = 9;

    public int getCapacity()
    {
        return capacity;
    }

    /**
     * 同时能用的标记格数
     */
    private static final int filterCapacity = 8;

    public int getFilterCapacity()
    {
        return filterCapacity;
    }

    /**
     * 燃料槽个数
     */
    private static final int fuelCapacity = 1;

    public int getFuelCapacity()
    {
        return fuelCapacity;
    }

    private static final String INPUT_FILTERS = "input_filters";
    private static final String FUEL_FILTERS = "fuel_filters";

    /**
     * 是否弹出输出物
     */
    public PopMode popMode()
    {
        return setting(BDMachineSettings.POP.get());
    }

    /**
     * 是否将输出物送回网络
     */
    public ReceiveMode receiveMode()
    {
        return setting(BDMachineSettings.RECEIVE.get());
    }

    /**
     * 自动整理内容物
     */
    public AutoSortMode sortMode()
    {
        return setting(BDMachineSettings.SORT.get());
    }

    /**
     * 配置卡连同原料与燃料的过滤槽一起复制
     */
    @Override
    public void exportConfig(CompoundTag config, HolderLookup.Provider registries)
    {
        super.exportConfig(config, registries);
        config.put(INPUT_FILTERS, inputFilterSlots.serializeNBT(registries));
        config.put(FUEL_FILTERS, fuelFilterSlots.serializeNBT(registries));
    }

    @Override
    public void applyConfig(CompoundTag config, HolderLookup.Provider registries)
    {
        super.applyConfig(config, registries);
        if (config.contains(INPUT_FILTERS, Tag.TAG_COMPOUND))
            inputFilterSlots.deserializeNBT(registries, config.getCompound(INPUT_FILTERS));
        if (config.contains(FUEL_FILTERS, Tag.TAG_COMPOUND))
            fuelFilterSlots.deserializeNBT(registries, config.getCompound(FUEL_FILTERS));
        setChanged();
    }

    private final RecipeType<R> recipeType;
    private final Component displayName;
    private final List<RecipeManager.CachedCheck<SingleRecipeInput, R>> quickChecks;

    /**
     * 尚未收入网络或发放给玩家的熔炼经验
     */
    private double storedExperience = 0.0D;

    public double getStoredExperience()
    {
        return storedExperience;
    }

    /**
     * 槽位剩余燃烧 tick
     */
    private List<Integer> litTime = new ArrayList<>(Collections.nCopies(capacity, 0));

    public List<Integer> getLitTime()
    {
        return litTime;
    }

    /**
     * 槽位燃料总 tick
     */
    private List<Integer> litDuration = new ArrayList<>(Collections.nCopies(capacity, 0));

    public List<Integer> getLitDuration()
    {
        return litDuration;
    }

    /**
     * 槽位为此次配方燃烧的 tick
     */
    private List<Integer> cookTime = new ArrayList<>(Collections.nCopies(capacity, 0));

    public List<Integer> getCookTime()
    {
        return cookTime;
    }

    /**
     * 槽位配方所需 tick
     */
    private List<Integer> cookTimeTotal = new ArrayList<>(Collections.nCopies(capacity, 0));

    public List<Integer> getCookTimeTotal()
    {
        return cookTimeTotal;
    }

    /**
     * 输入标记
     */
    private final StackHandler inputFilterSlots = new StackHandler(filterCapacity)
    {
        @Override
        public void onChange()
        {
            if (level != null && !level.isClientSide())
                level.blockEntityChanged(worldPosition);
        }

        @Override
        public boolean isStackValid(int slot, IStackKey<?> key)
        {
            // 仅接收可以熔炼的物品
            return key instanceof ItemStackKey itemKey && level != null && quickChecks.get(slot).getRecipeFor(new SingleRecipeInput(itemKey.getReadOnlyStack()), level).isPresent();
        }
    };

    public StackHandler getInputFilterSlots()
    {
        return inputFilterSlots;
    }


    /**
     * 燃料标记
     */
    private final StackHandler fuelFilterSlots = new StackHandler(filterCapacity)
    {
        @Override
        public void onChange()
        {
            if (level != null && !level.isClientSide())
                level.blockEntityChanged(worldPosition);
        }

        @Override
        public boolean isStackValid(int slot, IStackKey<?> key)
        {
            // 能量或者可以燃烧的物品能作为燃料标记
            return (key instanceof EnergyStackKey)
                    || (key instanceof FluidStackKey fluidKey && fluidKey.getSource() == Fluids.LAVA)
                    || (key instanceof ItemStackKey itemKey && itemKey.getReadOnlyStack().getBurnTime(recipeType) > 0);
        }

    };

    public StackHandler getFuelFilterSlots()
    {
        return fuelFilterSlots;
    }


    /**
     * 输入存储
     */
    private final StackHandler inputStorageSlots = new StackHandler(capacity)
    {
        @Override
        public void onChange()
        {
            if (level != null && !level.isClientSide())
                level.blockEntityChanged(worldPosition);
        }

        // 熔炉的特性，只能输入物品
        @Override
        public boolean isStackValid(int slot, IStackKey<?> key)
        {
            // 仅接收可以熔炼的物品
            return key instanceof ItemStackKey itemKey && level != null && quickChecks.get(slot).getRecipeFor(new SingleRecipeInput(itemKey.getReadOnlyStack()), level).isPresent();
        }
    };

    public StackHandler getInputStorageSlots()
    {
        return inputStorageSlots;
    }

    /**
     * 输出存储
     */
    private final StackHandler outputStorageSlots = new StackHandler(capacity)
    {
        @Override
        public void onChange()
        {
            if (level != null && !level.isClientSide())
                level.blockEntityChanged(worldPosition);
        }

    };

    public StackHandler getOutputStorageSlots()
    {
        return outputStorageSlots;
    }

    /**
     * 燃料存储
     */
    private final StackHandler fuelStorageSlots = new StackHandler(fuelCapacity)
    {
        @Override
        public void onChange()
        {
            if (level != null && !level.isClientSide())
                level.blockEntityChanged(worldPosition);
        }

        @Override
        public boolean isStackValid(int slot, IStackKey<?> key)
        {
            // 能量或者可以燃烧的物品能作为燃料标记
            return (key instanceof EnergyStackKey)
                    || (key instanceof FluidStackKey fluidKey && fluidKey.getSource() == Fluids.LAVA)
                    || (key instanceof ItemStackKey itemKey && itemKey.getReadOnlyStack().getBurnTime(recipeType) > 0);
        }
    };

    public StackHandler getFuelStorageSlots()
    {
        return fuelStorageSlots;
    }

    /**
     * 燃料返回物存储
     */
    private final StackHandler fuelReturnSlots = new StackHandler(fuelCapacity)
    {
        @Override
        public void onChange()
        {
            if (level != null && !level.isClientSide())
                level.blockEntityChanged(worldPosition);
        }
    };

    public StackHandler getFuelReturnSlots()
    {
        return fuelReturnSlots;
    }

    public BaseNetFurnaceBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState blockState, RecipeType<R> recipeType, Component displayName)
    {
        super(type, pos, blockState);
        this.recipeType = recipeType;
        this.displayName = displayName;
        this.quickChecks = new ArrayList<>(capacity);
        for (int i = 0; i < capacity; i++)
        {
            this.quickChecks.add(RecipeManager.createCheck(recipeType));
        }
    }

    // 能力注册
    public static <T extends BaseNetFurnaceBlockEntity<?>> void registerItemHandlerCapability(RegisterCapabilitiesEvent event, Supplier<BlockEntityType<T>> blockEntityType)
    {
        event.registerBlockEntity(
                Capabilities.ItemHandler.BLOCK,
                blockEntityType.get(),
                (be, side) -> be.itemHandlerFor(side)
        );
    }

    // 按面限制：能放入的面露出原料与燃料，能取出的面露出产物与返还容器，禁用的面没有能力
    protected @Nullable IItemHandler itemHandlerFor(@Nullable Direction side)
    {
        SideMode mode = MachineSides.mode(this, side);
        List<IItemHandler> parts = new ArrayList<>(4);
        if (mode.allowsInput())
        {
            parts.add(insertOnly(inputStorageSlots));
            parts.add(insertOnly(fuelStorageSlots));
        }
        if (mode.allowsOutput())
        {
            parts.add(extractOnly(outputStorageSlots));
            parts.add(extractOnly(fuelReturnSlots));
        }
        return parts.isEmpty() ? null : new CombinedItemHandlerWrapper(parts.toArray(IItemHandler[]::new));
    }

    private static IItemHandler insertOnly(StackHandler slots)
    {
        return new ItemStackTypedHandler(slots)
        {
            @Override
            public @NotNull ItemStack extractItem(int slot, int count, boolean sim)
            {
                return ItemStack.EMPTY; //禁止提取
            }
        };
    }

    private static IItemHandler extractOnly(StackHandler slots)
    {
        return new ItemStackTypedHandler(slots)
        {
            @Override
            public @NotNull ItemStack insertItem(int slot, ItemStack itemStack, boolean sim)
            {
                return itemStack; //禁止插入
            }
        };
    }

    // 面配置可能变了，相邻方块要重新取能力
    @Override
    protected void onSettingsChanged()
    {
        super.onSettingsChanged();
        invalidateCapabilities();
    }

    @Override
    public int getTicksPerWork()
    {
        return 1;
    }

    @Override
    public boolean shouldWork()
    {
        if (level == null) return false;

        // 无论是否工作，总是先降低燃料持续时间
        litTime.replaceAll(i -> Math.max(0, i - 1));
        // 更新方块状态
        setLit(!litTime.stream().allMatch(t -> t <= 0));

        // 总是保存区块
        level.blockEntityChanged(worldPosition);

        // 输入槽为空 并且 标记槽无物品，可以判为无工作意图
        // 再加上output和fuelreturn，可以正确执行弹出和收纳设置
        return super.shouldWork() &&
                (!inputStorageSlots.isEmpty() || !inputFilterSlots.isEmpty() || !outputStorageSlots.isEmpty() || !fuelReturnSlots.isEmpty() || !fuelStorageSlots.isEmpty() || !fuelFilterSlots.isEmpty());
    }

    @Override
    public void workStart()
    {
        super.workStart();

        var net = getNet();
        UnifiedStorage storage = net == null ? null : net.getUnifiedStorage();
        if (storage != null)
        {
            // 1.尝试按照标记槽位从网络抽取原料
            for (int inputSlot = 0; inputSlot < capacity; inputSlot++)
            {
                if (!inputStorageSlots.getStackBySlot(inputSlot).isEmpty()) continue;

                for (KeyAmount filterStack : inputFilterSlots.getStorage())
                {
                    if (!inputStorageSlots.getStackBySlot(inputSlot).isEmpty()) break; // 如果已经插入过则直接跳过
                    if (!(filterStack.key() instanceof ItemStackKey filterItem) || filterItem.isEmpty()) continue;

                    int slot = inputSlot;
                    Tx.commitVoid(tx -> ResourceTransfer.moveToSlot(
                            storage, inputStorageSlots, slot, filterItem, filterItem.getVanillaMaxStackSize(), false, tx));
                }
            }
            // 2.如果开启了自动整理，则每tick进行一次快速整理
            if (sortMode() == AutoSortMode.OPEN)
            {
                long[] amounts = new long[capacity]; //种类数量
                Map<IStackKey<?>, List<Integer>> groupSlots = new HashMap<>(); // 所属槽位
                Map<IStackKey<?>, Long> groupTotal = new HashMap<>(); // 种类总数
                List<Integer> emptySlots = new ArrayList<>(); // 标记可用的空槽位

                for (int i = 0; i < capacity; i++)
                {
                    KeyAmount stack = inputStorageSlots.getStackBySlot(i);
                    if (stack.isEmpty())
                    {
                        emptySlots.add(i);
                        continue;
                    }

                    IStackKey<?> key = stack.key();
                    long amount = stack.amount();
                    amounts[i] = amount;
                    groupSlots.computeIfAbsent(key, k -> new ArrayList<>()).add(i);
                    groupTotal.put(key, groupTotal.getOrDefault(key, 0L) + amount);
                }

                // 将同类物品在现有槽与可用空槽间尽量均分：先扩展目标槽列表，再用双指针从盈余槽搬到欠额槽。
                for (Map.Entry<IStackKey<?>, List<Integer>> entry : groupSlots.entrySet())
                {
                    List<Integer> typedSlots = entry.getValue();
                    long total = groupTotal.get(entry.getKey());

                    int k = (int) Math.min(total, typedSlots.size() + emptySlots.size());

                    while (typedSlots.size() < k && !emptySlots.isEmpty())
                    {
                        int idx = emptySlots.remove(emptySlots.size() - 1);
                        typedSlots.add(idx);
                    }

                    long base = total / k;
                    int extra = (int) (total % k);

                    int surplusPtr = 0, deficitPtr = 0;
                    while (true)
                    {
                        while (surplusPtr < k)
                        {
                            int idx = typedSlots.get(surplusPtr);
                            long target = base + (surplusPtr < extra ? 1 : 0);
                            if (amounts[idx] > target) break;
                            surplusPtr++;
                        }

                        while (deficitPtr < k)
                        {
                            int idx = typedSlots.get(deficitPtr);
                            long target = base + (deficitPtr < extra ? 1 : 0);
                            if (amounts[idx] < target) break;
                            deficitPtr++;
                        }

                        if (surplusPtr >= k || deficitPtr >= k) break;

                        int from = typedSlots.get(surplusPtr);
                        int to = typedSlots.get(deficitPtr);

                        long surplus = amounts[from] - (base + (surplusPtr < extra ? 1 : 0));
                        long deficit = (base + (deficitPtr < extra ? 1 : 0)) - amounts[to];
                        long move = Math.min(surplus, deficit);

                        boolean movedOk;
                        try (Tx tx = Tx.openOrNested())
                        {
                            KeyAmount moved = inputStorageSlots.extract(from, move, tx);
                            KeyAmount leftover = inputStorageSlots.insert(to, moved.key(), moved.amount(), tx);
                            movedOk = leftover.isEmpty();
                            if (movedOk) tx.commit();
                        }
                        if (!movedOk)
                        {
                            break;
                        }

                        amounts[from] -= move;
                        amounts[to] += move;
                    }
                }
            }
            // 3.尝试按燃料标记从网络抽取燃料 虽然当前燃料槽仅有一个，但是还是可以继续使用这个方法来方便后续修改
            for (int fuelSlot = 0; fuelSlot < fuelCapacity; fuelSlot++)
            {
                if (!fuelStorageSlots.getStackBySlot(fuelSlot).isEmpty()) continue;

                for (KeyAmount filterStack : fuelFilterSlots.getStorage())
                {
                    if (filterStack.isEmpty()) continue;
                    if (!fuelStorageSlots.getStackBySlot(fuelSlot).isEmpty()) break; // 如果已经插入过则直接跳过

                    int slot = fuelSlot;
                    Tx.commitVoid(tx -> ResourceTransfer.moveToSlot(
                            storage, fuelStorageSlots, slot, filterStack.key(), filterStack.key().getVanillaMaxStackSize(), false, tx));
                }
            }
        }
        // 4.尝试将燃料分配到燃烧时间
        for (int litSlot = 0; litSlot < capacity; litSlot++)
        {
            // 燃料已经烧完，并且对应槽位仍然有需要冶炼的物品
            if (litTime.get(litSlot) > 0 || inputStorageSlots.getStackBySlot(litSlot).isEmpty()) continue;

            for (KeyAmount fuelStack : fuelStorageSlots.getStorage())
            {
                if (fuelStack.isEmpty()) continue;

                IStackKey<?> fuelKey = fuelStack.key();
                if (fuelKey instanceof EnergyStackKey)
                {
                    // 每个fe对应1tick燃烧时间
                    int burnTime = (int) Math.min(fuelStack.amount(), 20000);
                    if (burnTime <= 0) continue;

                    Tx.commitVoid(tx -> fuelStorageSlots.extract(fuelKey, burnTime, false, tx));
                    litTime.set(litSlot, burnTime);
                    litDuration.set(litSlot, burnTime);
                }
                else if (fuelKey instanceof FluidStackKey fuelFluid && fuelFluid.getSource() == Fluids.LAVA)
                {
                    // 每mb熔岩对应20tick燃烧时间
                    int burnNum = (int) Math.min(fuelStack.amount(), 1000);
                    int burnTime = burnNum * 20;
                    if (burnTime <= 0) continue;

                    Tx.commitVoid(tx -> fuelStorageSlots.extract(fuelFluid, burnNum, false, tx));
                    litTime.set(litSlot, burnTime);
                    litDuration.set(litSlot, burnTime);
                }
                else if (fuelKey instanceof ItemStackKey fuelItem)
                {
                    int burnTime = fuelItem.getReadOnlyStack().getBurnTime(recipeType);
                    if (burnTime <= 0) continue;

                    ItemStack returnItem = fuelItem.getReadOnlyStack().getCraftingRemainingItem();
                    if (returnItem.isEmpty())
                    {
                        Tx.commitVoid(tx -> fuelStorageSlots.extract(fuelItem, 1, false, tx));
                        litTime.set(litSlot, burnTime);
                        litDuration.set(litSlot, burnTime);
                        continue;
                    }

                    // 同一事务内放入返回物并消耗燃料，放不下则自动回滚
                    IStackKey<?> returnKey = new ItemStackKey(returnItem);
                    int returnCount = returnItem.getCount();
                    boolean consumed;
                    try (Tx tx = Tx.openOrNested())
                    {
                        consumed = fuelReturnSlots.insert(returnKey, returnCount, tx).isEmpty();
                        if (consumed)
                        {
                            fuelStorageSlots.extract(fuelItem, 1, false, tx);
                            tx.commit();
                        }
                    }
                    if (!consumed)
                    {
                        litTime.set(litSlot, 0);
                        litDuration.set(litSlot, 0);
                        continue;
                    }
                    litTime.set(litSlot, burnTime);
                    litDuration.set(litSlot, burnTime);
                }
            }
        }
    }

    @Override
    public void workContent()
    {
        super.workContent();
        if (level == null) return;

        //开始熔炼
        for (int inputSlot = 0; inputSlot < capacity; inputSlot++)
        {
            if (litTime.get(inputSlot) <= 0) continue;

            KeyAmount inputStack = inputStorageSlots.getStackBySlot(inputSlot);
            if (!(inputStack.key() instanceof ItemStackKey inputItem) || inputItem.isEmpty())
            {
                // 如果物品不合法，时间重设为0
                cookTime.set(inputSlot, 0);
                cookTimeTotal.set(inputSlot, 0);
                continue;
            }

            RecipeHolder<R> recipeHolder = quickChecks.get(inputSlot)
                    .getRecipeFor(new SingleRecipeInput(inputItem.getReadOnlyStack()), level).orElse(null);
            if (recipeHolder == null)
            {
                // 如果不存在recipe，那么时间重设为0
                cookTime.set(inputSlot, 0);
                cookTimeTotal.set(inputSlot, 0);
                continue;
            }

            int totalCookTime = recipeHolder.value().getCookingTime();
            cookTimeTotal.set(inputSlot, totalCookTime); // 一旦找到配方，始终重设总时间，以防错误越过
            if (cookTime.get(inputSlot) < totalCookTime)
            {
                cookTime.set(inputSlot, cookTime.get(inputSlot) + 1);
                continue;
            }

            ItemStack resultItem = recipeHolder.value().getResultItem(level.registryAccess());
            ItemStackKey resultKey = new ItemStackKey(resultItem);
            int resultCount = resultItem.getCount();

            // 在同一事务内尝试输出并扣除原料，放不下则自动回滚
            boolean smelted;
            try (Tx tx = Tx.openOrNested())
            {
                smelted = outputStorageSlots.insert(inputSlot, resultKey, resultCount, tx).isEmpty();
                if (smelted)
                {
                    inputStorageSlots.extract(inputSlot, 1, tx);
                    tx.commit();
                }
            }
            if (!smelted) continue;

            storedExperience = Math.clamp(recipeHolder.value().getExperience() + storedExperience, 0.0D, Integer.MAX_VALUE);
            cookTime.set(inputSlot, 0);
            cookTimeTotal.set(inputSlot, totalCookTime);
        }
    }

    @Override
    public void workEnd()
    {
        super.workEnd();
        if (level == null || level.isClientSide()) return;

        // 应用转移模式与弹出模式的设置
        // 优先弹出，再转移

        ArrayList<IItemHandler> otherStorages = new ArrayList<>();
        if (popMode() == PopMode.OPEN)
        {
            for (Direction dir : Direction.values())
            {
                // 只送往允许输出的面
                if (!MachineSides.mode(this, dir).allowsOutput()) continue;
                BlockPos targetPos = this.getBlockPos().relative(dir);
                BlockEntity neighbor = level.getBlockEntity(targetPos);
                if (neighbor == null || neighbor instanceof NetedBlockEntity) continue;

                IItemHandler otherStorage = level.getCapability(Capabilities.ItemHandler.BLOCK, targetPos, dir.getOpposite());
                if (otherStorage != null) otherStorages.add(otherStorage);
            }
        }

        // 此处的net用于后续收入网络，如果接受模式未打开，此处net直接给null，后续跳过收入网络
        var net = receiveMode() == ReceiveMode.OPEN ? getNet() : null;
        UnifiedStorage storage = net == null ? null : net.getUnifiedStorage();

        // 输出槽处理
        for (int outputSlot = 0; outputSlot < capacity; outputSlot++)
        {
            KeyAmount outputStack = outputStorageSlots.getStackBySlot(outputSlot);
            if (outputStack.isEmpty()) continue;

            // 弹出模式
            for (IItemHandler otherStorage : otherStorages)
            {
                for (int otherSlot = 0; otherSlot < otherStorage.getSlots(); otherSlot++)
                {
                    try (Tx tx = Tx.openOrNested())
                    {
                        KeyAmount extracted = outputStorageSlots.extract(outputSlot, outputStack.key().getVanillaMaxStackSize(), tx);
                        if (extracted.isEmpty()) break;
                        if (extracted.key() instanceof ItemStackKey extractedItemKey)
                        {
                            int remaining = otherStorage.insertItem(otherSlot, extractedItemKey.copyStackWithCount(extracted.amount()), false).getCount();
                            if (remaining == extracted.amount())
                            {
                                continue; // 未收下：不 commit 自动回滚
                            }
                            if (remaining > 0)
                            {
                                outputStorageSlots.insert(outputSlot, extracted.key(), remaining, tx);
                            }
                            tx.commit();
                        }
                    }
                }
            }

            // 转移至网络
            if (storage != null)
            {
                int slot = outputSlot;
                Tx.commitVoid(tx -> {
                    KeyAmount cur = outputStorageSlots.getStackBySlot(slot);
                    if (cur.isEmpty()) return;
                    long accepted = storage.insertAmount(cur.key(), cur.amount(), tx);
                    if (accepted > 0)
                    {
                        outputStorageSlots.extract(slot, accepted, tx);
                    }
                });
            }
        }

        // 燃料返回槽处理
        for (int returnSlot = 0; returnSlot < fuelCapacity; returnSlot++)
        {
            KeyAmount returnStack = fuelReturnSlots.getStackBySlot(returnSlot);
            if (returnStack.isEmpty()) continue;

            // 弹出模式
            for (IItemHandler otherStorage : otherStorages)
            {
                for (int otherSlot = 0; otherSlot < otherStorage.getSlots(); otherSlot++)
                {
                    try (Tx tx = Tx.openOrNested())
                    {
                        KeyAmount extracted = fuelReturnSlots.extract(returnSlot, returnStack.key().getVanillaMaxStackSize(), tx);
                        if (extracted.isEmpty()) break;
                        if (extracted.key() instanceof ItemStackKey extractedItemKey)
                        {
                            int remaining = otherStorage.insertItem(otherSlot, extractedItemKey.copyStackWithCount(extracted.amount()), false).getCount();
                            if (remaining == extracted.amount())
                            {
                                continue;
                            }
                            if (remaining > 0)
                            {
                                fuelReturnSlots.insert(returnSlot, extracted.key(), remaining, tx);
                            }
                            tx.commit();
                        }
                    }
                }
            }

            // 转移至网络
            if (storage != null)
            {
                int slot = returnSlot;
                Tx.commitVoid(tx -> {
                    KeyAmount cur = fuelReturnSlots.getStackBySlot(slot);
                    if (cur.isEmpty()) return;
                    long accepted = storage.insertAmount(cur.key(), cur.amount(), tx);
                    if (accepted > 0)
                    {
                        fuelReturnSlots.extract(slot, accepted, tx);
                    }
                });
            }
        }

        // 燃料槽处理-如果开始接收模式，在不标记能量时，将能量或流体等不方便存取的堆叠收回网络
        // 这会防止能量堵塞在燃料口
        for (int fuelSlot = 0; fuelSlot < fuelCapacity; fuelSlot++)
        {
            KeyAmount fuelStack = fuelStorageSlots.getStackBySlot(fuelSlot);
            if (fuelStack.isEmpty()) continue;
            if (!(fuelStack.key() instanceof EnergyStackKey || fuelStack.key() instanceof FluidStackKey)) continue;
            if (storage == null || fuelFilterSlots.hasStack(fuelStack.key())) continue;

            int slot = fuelSlot;
            Tx.commitVoid(tx -> {
                KeyAmount cur = fuelStorageSlots.getStackBySlot(slot);
                if (cur.isEmpty()) return;
                long accepted = storage.insertAmount(cur.key(), cur.amount(), tx);
                if (accepted > 0)
                {
                    fuelStorageSlots.extract(slot, accepted, tx);
                }
            });
        }

        // 自动收入开启时，将配方经验按经验交换棒的规则转换成经验流体。
        // 网络无法接纳的部分仍保存在方块实体中，等待下次收入阶段重试。
        if (storage != null)
        {
            transferStoredExperienceToNetwork(storage);
        }
    }

    private void transferStoredExperienceToNetwork(UnifiedStorage storage)
    {
        if (storedExperience <= 0.0D) return;

        int conversionRate = XpExchangeItem.getConversionRate();
        if (conversionRate <= 0) return;

        double exactFluidAmount = storedExperience * conversionRate;
        long fluidAmount = exactFluidAmount >= Long.MAX_VALUE
                ? Long.MAX_VALUE
                : Math.round(exactFluidAmount);
        if (fluidAmount <= 0L) return;

        FluidStackKey xpFluidKey = new FluidStackKey(new FluidStack(BDFluids.XP_FLUID.source(), 1));
        KeyAmount remaining = Tx.commit(tx -> storage.insert(xpFluidKey, fluidAmount, tx));
        long insertedFluid = Math.max(0L, fluidAmount - Math.max(0L, remaining.amount()));
        if (insertedFluid <= 0L) return;

        storedExperience = Math.max(0.0D, storedExperience - insertedFluid / (double) conversionRate);
        setChanged();
    }

    private void awardStoredExperience(Player player)
    {
        if (level == null || level.isClientSide() || receiveMode() == ReceiveMode.OPEN || storedExperience <= 0.0D)
            return;

        // 与原版熔炉一致：总经验的小数部分按概率向上取整。
        int experience = (int) Math.floor(storedExperience);
        double fraction = storedExperience - experience;
        if (fraction > 0.0D && level.random.nextDouble() < fraction)
        {
            experience++;
        }

        storedExperience = 0.0D;
        setChanged();
        if (experience > 0)
        {
            player.giveExperiencePoints(experience);
        }
    }

    public void dropContent()
    {
        if (level == null || level.isClientSide()) return;

        List<KeyAmount> dropList = new ArrayList<>();
        StackHandler[] handlers = {inputStorageSlots, outputStorageSlots, fuelStorageSlots, fuelReturnSlots};
        for (StackHandler handler : handlers)
        {
            for (KeyAmount stack : handler.getStorage())
            {
                if (stack.isEmpty()) continue;

                if (stack.key() instanceof ItemStackKey itemKey && itemKey.getSource() instanceof MatterCompressionBall)
                {
                    // 如果内含物质球，直接弹出，防止NBT套娃
                    Block.popResource(level, getBlockPos(), itemKey.copyStackWithCount(stack.amount()));
                    continue;
                }

                dropList.add(stack);
            }
        }

        if (dropList.isEmpty()) return;

        ItemStack ball = new ItemStack(BDItems.MATTER_COMPRESS_BALL.get());
        ball.set(BDDataComponents.ISTACK_SLOTS, dropList);
        Block.popResource(level, getBlockPos(), ball);
    }


    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries)
    {
        super.loadAdditional(tag, registries);
        this.inputFilterSlots.deserializeNBT(registries, tag.getCompound("input_filter_slots"));
        this.fuelFilterSlots.deserializeNBT(registries, tag.getCompound("fuel_filter_slots"));
        this.inputStorageSlots.deserializeNBT(registries, tag.getCompound("input_storage_slots"));
        this.outputStorageSlots.deserializeNBT(registries, tag.getCompound("output_storage_slots"));
        this.fuelStorageSlots.deserializeNBT(registries, tag.getCompound("fuel_storage_slots"));
        this.fuelReturnSlots.deserializeNBT(registries, tag.getCompound("fuel_return_slots"));
        this.litTime = Arrays.stream(tag.getIntArray("lit_time")).boxed().collect(Collectors.toList());
        this.litDuration = Arrays.stream(tag.getIntArray("lit_duration")).boxed().collect(Collectors.toList());
        this.cookTime = Arrays.stream(tag.getIntArray("cook_time")).boxed().collect(Collectors.toList());
        this.cookTimeTotal = Arrays.stream(tag.getIntArray("cook_time_total")).boxed().collect(Collectors.toList());
        double loadedExperience = tag.getDouble("stored_experience");
        this.storedExperience = Double.isFinite(loadedExperience) && loadedExperience > 0.0D ? loadedExperience : 0.0D;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries)
    {
        super.saveAdditional(tag, registries);
        tag.put("input_filter_slots", this.inputFilterSlots.serializeNBT(registries));
        tag.put("fuel_filter_slots", this.fuelFilterSlots.serializeNBT(registries));
        tag.put("input_storage_slots", this.inputStorageSlots.serializeNBT(registries));
        tag.put("output_storage_slots", this.outputStorageSlots.serializeNBT(registries));
        tag.put("fuel_storage_slots", this.fuelStorageSlots.serializeNBT(registries));
        tag.put("fuel_return_slots", this.fuelReturnSlots.serializeNBT(registries));
        tag.putIntArray("lit_time", litTime);
        tag.putIntArray("lit_duration", litDuration);
        tag.putIntArray("cook_time", cookTime);
        tag.putIntArray("cook_time_total", cookTimeTotal);
        tag.putDouble("stored_experience", this.storedExperience);
    }

    public void setLit(boolean lit)
    {
        if (level == null || level.isClientSide()) return;

        BlockState state = this.getBlockState();
        if (state.getValue(BaseNetFurnaceBlock.LIT) != lit)
        {
            level.setBlock(
                    worldPosition,
                    state.setValue(BaseNetFurnaceBlock.LIT, lit),
                    Block.UPDATE_CLIENTS
            );
            setChanged(level, worldPosition, state);
        }
    }


    @Override
    public @NotNull Component getDisplayName()
    {
        return displayName;
    }

    @Override
    public @Nullable AbstractContainerMenu createMenu(int containerId, @NotNull Inventory inventory, @NotNull Player player)
    {
        awardStoredExperience(player);
        return new NetFurnaceMenu(containerId, inventory, this);
    }

}
