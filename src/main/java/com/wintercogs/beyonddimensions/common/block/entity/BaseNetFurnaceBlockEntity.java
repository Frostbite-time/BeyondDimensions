package com.wintercogs.beyonddimensions.common.block.entity;

import com.mojang.serialization.Codec;
import com.wintercogs.beyonddimensions.api.capability.helper.ordered.ItemStackTypedHandler;
import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.RestrictedStackHandler;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.StackHandler;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EnergyStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.FluidStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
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
import com.wintercogs.beyonddimensions.util.BDSaveData;
import com.wintercogs.beyonddimensions.util.ItemStackHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.transfer.CombinedResourceHandler;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.ResourceHandlerUtil;
import net.neoforged.neoforge.transfer.item.ItemResource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.function.Predicate;
import java.util.function.Supplier;

public abstract class BaseNetFurnaceBlockEntity<R extends AbstractCookingRecipe> extends BaseMachineBlockEntity implements MenuProvider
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
        if (config.get(INPUT_FILTERS) instanceof CompoundTag)
            inputFilterSlots.deserializeNBT(registries, config.getCompoundOrEmpty(INPUT_FILTERS));
        if (config.get(FUEL_FILTERS) instanceof CompoundTag)
            fuelFilterSlots.deserializeNBT(registries, config.getCompoundOrEmpty(FUEL_FILTERS));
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

    // 各槽位的进度属于哪种物品；不存盘，读档时取自输入槽
    private final List<IStackKey<?>> cookingItems = new ArrayList<>(Collections.nCopies(capacity, EmptyStackKey.INSTANCE));

    public List<Integer> getCookTime()
    {
        return cookTime;
    }

    /**
     * 槽位配方所需 tick
     */
    private List<Integer> cookTimeTotal = new ArrayList<>(Collections.nCopies(capacity, 0));

    /**
     * 每个槽位当前燃料的速度倍率，0表示未知，读取请用 {@link #fuelSpeed(int)}
     */
    private final List<Float> fuelSpeed = new ArrayList<>(Collections.nCopies(capacity, 0.0F));

    /**
     * 与这台机器对应的原版方块，用来查询燃料的速度倍率
     */
    protected abstract Block vanillaCounterpart();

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
            return key instanceof ItemStackKey itemKey && level instanceof ServerLevel serverLevel && quickChecks.get(slot).getRecipeFor(new SingleRecipeInput(itemKey.getReadOnlyStack()), serverLevel).isPresent();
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
                    || (key instanceof ItemStackKey itemKey && itemKey.getReadOnlyStack().has(DataComponents.COOKING_FUEL));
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
            restartChangedLanes();
            if (level != null && !level.isClientSide())
                level.blockEntityChanged(worldPosition);
        }

        // 熔炉的特性，只能输入物品
        @Override
        public boolean isStackValid(int slot, IStackKey<?> key)
        {
            // 仅接收可以熔炼的物品
            return key instanceof ItemStackKey itemKey && level instanceof ServerLevel serverLevel && quickChecks.get(slot).getRecipeFor(new SingleRecipeInput(itemKey.getReadOnlyStack()), serverLevel).isPresent();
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
                    || (key instanceof ItemStackKey itemKey && itemKey.getReadOnlyStack().has(DataComponents.COOKING_FUEL));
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

    public static <T extends BaseNetFurnaceBlockEntity<?>> void registerItemHandlerCapability(RegisterCapabilitiesEvent event, Supplier<BlockEntityType<T>> blockEntityType)
    {
        event.registerBlockEntity(
                Capabilities.Item.BLOCK,
                blockEntityType.get(),
                (be, side) -> be.itemHandlerFor(side)
        );
    }

    // 按面限制：能放入的面露出原料与燃料，能取出的面露出产物与返还容器，禁用的面没有能力
    protected @Nullable ResourceHandler<@NotNull ItemResource> itemHandlerFor(@Nullable Direction side)
    {
        SideMode mode = MachineSides.mode(this, side);
        List<ResourceHandler<@NotNull ItemResource>> parts = new ArrayList<>(4);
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
        return parts.isEmpty() ? null : new CombinedResourceHandler<>(parts);
    }

    private static ResourceHandler<@NotNull ItemResource> insertOnly(StackHandler slots)
    {
        return new ItemStackTypedHandler(new RestrictedStackHandler(slots, true, false));
    }

    private static ResourceHandler<@NotNull ItemResource> extractOnly(StackHandler slots)
    {
        return new ItemStackTypedHandler(new RestrictedStackHandler(slots, false, true));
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

        // 无论是否工作，总是先降低燃料持续时间。只有燃烧时计时才会变化，需要保存区块；槽位与设置的变化由它们自己标记
        if (litTime.stream().anyMatch(t -> t > 0))
        {
            litTime.replaceAll(i -> Math.max(0, i - 1));
            level.blockEntityChanged(worldPosition);
        }
        // 更新方块状态
        setLit(!litTime.stream().allMatch(t -> t <= 0));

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
                    storage.extractInto(filterItem, filterItem.getVanillaMaxStackSize(), false,
                            offer -> offer.amount() - inputStorageSlots.insert(slot, offer.key(), offer.amount(), true).amount(),
                            taken -> inputStorageSlots.insert(slot, taken.key(), taken.amount(), false).amount());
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
                    // 配方被移除后，留在槽位里的物品不再允许放入，取出就放不回去了，不参与整理
                    if (!inputStorageSlots.isStackValid(typedSlots.getFirst(), entry.getKey()))
                        continue;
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

                        KeyAmount moved = inputStorageSlots.extract(from, move, false);
                        KeyAmount leftover = inputStorageSlots.insert(to, moved.key(), moved.amount(), false);
                        if (!leftover.isEmpty())
                        {
                            // 插入失败时回滚本次移动，避免吞物品。
                            inputStorageSlots.insert(from, leftover.key(), leftover.amount(), false);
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
                    storage.extractInto(filterStack.key(), filterStack.key().getVanillaMaxStackSize(), false,
                            offer -> offer.amount() - fuelStorageSlots.insert(slot, offer.key(), offer.amount(), true).amount(),
                            taken -> fuelStorageSlots.insert(slot, taken.key(), taken.amount(), false).amount());
                }
            }
        }
        // 4.尝试将燃料分配到燃烧时间
        for (int litSlot = 0; litSlot < capacity; litSlot++)
        {
            // 燃料已经烧完，并且对应槽位仍然有需要冶炼的物品；产物放不下时与原版一样不点燃，避免白烧燃料
            if (litTime.get(litSlot) > 0 || inputStorageSlots.getStackBySlot(litSlot).isEmpty()) continue;
            if (fuelStorageSlots.isEmpty() || !canSmelt(litSlot)) continue;

            for (KeyAmount fuelStack : fuelStorageSlots.getStorage())
            {
                if (fuelStack.isEmpty()) continue;

                IStackKey<?> fuelKey = fuelStack.key();
                if (fuelKey instanceof EnergyStackKey)
                {
                    // 每个fe对应1tick燃烧时间
                    int burnTime = (int) Math.min(fuelStack.amount(), 20000);
                    if (burnTime <= 0) continue;

                    fuelStorageSlots.extract(fuelKey, burnTime, false, false);
                    ignite(litSlot, burnTime, ItemStack.EMPTY, new SimpleContainer(3));
                }
                else if (fuelKey instanceof FluidStackKey fuelFluid && fuelFluid.getSource() == Fluids.LAVA)
                {
                    // 每mb熔岩对应20tick燃烧时间
                    int burnNum = (int) Math.min(fuelStack.amount(), 1000);
                    int burnTime = burnNum * 20;
                    if (burnTime <= 0) continue;

                    fuelStorageSlots.extract(fuelFluid, burnNum, false, false);
                    ignite(litSlot, burnTime, ItemStack.EMPTY, new SimpleContainer(3));
                }
                else if (fuelKey instanceof ItemStackKey fuelItem)
                {
                    ItemStack fuel = fuelItem.copyStackWithCount(fuelStack.amount());
                    ItemStack ingredient = inputStorageSlots.getStackBySlot(litSlot).toStack() instanceof ItemStack inputItem
                            ? inputItem : ItemStack.EMPTY;
                    ItemStack result = outputStorageSlots.getStackBySlot(litSlot).toStack() instanceof ItemStack outputItem
                            ? outputItem : ItemStack.EMPTY;
                    SimpleContainer slots = new SimpleContainer(ingredient, fuel, result);
                    int burnTime = ItemStackHelper.getFuelBurnTime(fuel, this, slots);
                    if (burnTime <= 0) continue;

                    ItemStackTemplate returnTemplate = fuelItem.getReadOnlyStack().getCraftingRemainder();
                    if (returnTemplate == null)
                    {
                        ignite(litSlot, burnTime, fuel, slots);
                        fuelStorageSlots.extract(fuelItem, 1, false, false);
                        continue;
                    }

                    // 先尝试插入returnItem，如果能插入再消耗
                    ItemStack returnItem = returnTemplate.create();
                    IStackKey<?> returnKey = new ItemStackKey(returnItem);
                    int returnCount = returnItem.getCount();
                    if (!fuelReturnSlots.insert(returnKey, returnCount, true).isEmpty())
                    {
                        // 无法补充燃料，则将双时间设为0
                        litTime.set(litSlot, 0);
                        litDuration.set(litSlot, 0);
                        continue;
                    }

                    fuelReturnSlots.insert(returnKey, returnCount, false);
                    ignite(litSlot, burnTime, fuel, slots);
                    fuelStorageSlots.extract(fuelItem, 1, false, false);
                }
            }
        }
    }

    /**
     * 槽位里的物品有配方，并且产物能完全放进输出槽
     */
    private boolean canSmelt(int slot)
    {
        if (!(level instanceof ServerLevel serverLevel)
                || !(inputStorageSlots.getStackBySlot(slot).key() instanceof ItemStackKey input))
            return false;
        // 输出槽已满时不必每刻查找配方
        KeyAmount output = outputStorageSlots.getStackBySlot(slot);
        if (!output.isEmpty() && output.amount() >= output.key().getVanillaMaxStackSize())
            return false;

        SingleRecipeInput recipeInput = new SingleRecipeInput(input.getReadOnlyStack());
        RecipeHolder<R> recipe = quickChecks.get(slot).getRecipeFor(recipeInput, serverLevel).orElse(null);
        if (recipe == null) return false;

        ItemStack result = recipe.value().assemble(recipeInput);
        return outputStorageSlots.insert(slot, new ItemStackKey(result), result.getCount(), true).isEmpty();
    }

    /**
     * 点燃一个槽位；新燃料的速度不同时，已有的进度按比例换算
     */
    private void ignite(int slot, int burnTime, ItemStack fuel, SimpleContainer slots)
    {
        float speed = ItemStackHelper.getFuelSpeed(fuel, this, vanillaCounterpart(), slots);
        float previous = fuelSpeed(slot);
        if (speed != previous)
            cookTime.set(slot, (int) Math.ceil(cookTime.get(slot) * previous / speed));
        fuelSpeed.set(slot, speed);
        litTime.set(slot, burnTime);
        litDuration.set(slot, burnTime);
    }

    // 换了物品就重新熔炼，与原版熔炉一致；熄火或停机时换的也算
    private void restartChangedLanes()
    {
        for (int slot = 0; slot < capacity; slot++)
        {
            IStackKey<?> key = inputStorageSlots.getStackBySlot(slot).key();
            if (!key.isEmpty() && !key.equals(cookingItems.set(slot, key)))
                cookTime.set(slot, 0);
        }
    }

    // 旧存档没有记录倍率，按默认燃料补上
    private float fuelSpeed(int slot)
    {
        if (fuelSpeed.get(slot) <= 0.0F)
            fuelSpeed.set(slot, ItemStackHelper.getFuelSpeed(ItemStack.EMPTY, this, vanillaCounterpart(), new SimpleContainer(3)));
        return fuelSpeed.get(slot);
    }

    @Override
    public void workContent()
    {
        super.workContent();
        if (!(level instanceof ServerLevel serverLevel)) return;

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

            SingleRecipeInput recipeInput = new SingleRecipeInput(inputItem.getReadOnlyStack());
            RecipeHolder<R> recipeHolder = quickChecks.get(inputSlot).getRecipeFor(recipeInput, serverLevel).orElse(null);
            if (recipeHolder == null)
            {
                // 如果不存在recipe，那么时间重设为0
                cookTime.set(inputSlot, 0);
                cookTimeTotal.set(inputSlot, 0);
                continue;
            }

            int totalCookTime = Math.max(1, (int) Math.ceil(recipeHolder.value().cookingTime() / fuelSpeed(inputSlot)));
            cookTimeTotal.set(inputSlot, totalCookTime); // 一旦找到配方，始终重设总时间，以防错误越过
            if (cookTime.get(inputSlot) < totalCookTime)
                cookTime.set(inputSlot, cookTime.get(inputSlot) + 1);
            // 进度走满的那一刻就产出，与原版熔炉一致
            if (cookTime.get(inputSlot) < totalCookTime) continue;

            ItemStack resultItem = recipeHolder.value().assemble(recipeInput);
            ItemStackKey resultKey = new ItemStackKey(resultItem);
            int resultCount = resultItem.getCount();

            // 如果能完全输出，则输出，并重设熔炼时间
            if (!outputStorageSlots.insert(inputSlot, resultKey, resultCount, true).isEmpty()) continue;

            outputStorageSlots.insert(inputSlot, resultKey, resultCount, false);
            inputStorageSlots.extract(inputSlot, 1, false);
            storedExperience = Math.clamp(recipeHolder.value().experience() + storedExperience, 0.0D, Integer.MAX_VALUE);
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

        List<ResourceHandler<@NotNull ItemResource>> neighbors = new ArrayList<>();
        if (popMode() == PopMode.OPEN)
        {
            for (Direction dir : Direction.values())
            {
                // 只送往允许输出的面
                if (!MachineSides.mode(this, dir).allowsOutput()) continue;
                BlockPos targetPos = this.getBlockPos().relative(dir);
                BlockEntity neighbor = level.getBlockEntity(targetPos);
                if (neighbor == null || neighbor instanceof NetedBlockEntity) continue;

                ResourceHandler<@NotNull ItemResource> otherStorage = level.getCapability(Capabilities.Item.BLOCK, targetPos, dir.getOpposite());
                if (otherStorage != null) neighbors.add(otherStorage);
            }
        }

        // 此处的net用于后续收入网络，如果接受模式未打开，此处net直接给null，后续跳过收入网络
        var net = receiveMode() == ReceiveMode.OPEN ? getNet() : null;
        UnifiedStorage storage = net == null ? null : net.getUnifiedStorage();

        for (StackHandler slots : List.of(outputStorageSlots, fuelReturnSlots))
        {
            // 取出与放入在同一个事务里，放不下或对方出错时物品留在原处
            for (ResourceHandler<@NotNull ItemResource> neighbor : neighbors)
                ResourceHandlerUtil.move(extractOnly(slots), neighbor, resource -> true, Integer.MAX_VALUE, null);
            if (storage != null)
                moveToNetwork(slots, storage, key -> true);
        }

        // 自动收入开启时，将没有标记的能量或流体等不方便存取的燃料收回网络，防止能量堵塞在燃料口
        if (storage != null)
        {
            moveToNetwork(fuelStorageSlots, storage, key ->
                    (key instanceof EnergyStackKey || key instanceof FluidStackKey) && !fuelFilterSlots.hasStack(key));
        }

        // 自动收入开启时，将配方经验按经验交换棒的规则转换成经验流体。
        // 网络无法接纳的部分仍保存在方块实体中，等待下次收入阶段重试。
        if (storage != null)
        {
            transferStoredExperienceToNetwork(storage);
        }
    }

    // 把符合条件的堆叠收进网络，网络放不下的部分留在原槽位
    private static void moveToNetwork(StackHandler slots, UnifiedStorage storage, Predicate<IStackKey<?>> filter)
    {
        for (int slot = 0; slot < slots.getSlots(); slot++)
        {
            KeyAmount stack = slots.getStackBySlot(slot);
            if (stack.isEmpty() || !filter.test(stack.key())) continue;

            KeyAmount extracted = slots.extract(slot, stack.amount(), false);
            KeyAmount remaining = storage.insert(extracted.key(), extracted.amount(), false);
            if (!remaining.isEmpty())
                storage.putBack(remaining.key(), slots.insert(slot, remaining.key(), remaining.amount(), false).amount());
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

        FluidStackKey xpFluidKey = new FluidStackKey(new FluidStack(BDFluids.XP_FLUID.source().get(), 1));
        KeyAmount remaining = storage.insert(xpFluidKey, fluidAmount, false);
        long insertedFluid = Math.max(0L, fluidAmount - Math.max(0L, remaining.amount()));
        if (insertedFluid <= 0L) return;

        storedExperience = Math.max(0.0D, storedExperience - insertedFluid / (double) conversionRate);
        setChanged();
    }

    private void awardStoredExperience(Player player)
    {
        if (level == null || level.isClientSide() || receiveMode() == ReceiveMode.OPEN || storedExperience <= 0.0D)
            return;

        int experience = takeStoredExperience(level);
        if (experience > 0)
        {
            player.giveExperiencePoints(experience);
        }
    }

    // 取出全部经验。与原版熔炉一致：总经验的小数部分按概率向上取整
    private int takeStoredExperience(Level level)
    {
        int experience = (int) Math.floor(storedExperience);
        double fraction = storedExperience - experience;
        if (fraction > 0.0D && level.getRandom().nextDouble() < fraction)
        {
            experience++;
        }

        storedExperience = 0.0D;
        setChanged();
        return experience;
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
    public void preRemoveSideEffects(BlockPos pos, BlockState state)
    {
        super.preRemoveSideEffects(pos, state);
        if (level instanceof ServerLevel serverLevel)
        {
            dropContent();
            // 与原版熔炉一致，还没有领取的经验随方块掉落
            ExperienceOrb.award(serverLevel, Vec3.atCenterOf(pos), takeStoredExperience(serverLevel));
        }
    }


    @Override
    protected void loadAdditional(@NotNull ValueInput input)
    {
        super.loadAdditional(input);
        this.inputFilterSlots.deserializeNBT(input.lookup(), BDSaveData.storage(input, "input_filter_slots"));
        this.fuelFilterSlots.deserializeNBT(input.lookup(), BDSaveData.storage(input, "fuel_filter_slots"));
        this.inputStorageSlots.deserializeNBT(input.lookup(), BDSaveData.storage(input, "input_storage_slots"));
        this.outputStorageSlots.deserializeNBT(input.lookup(), BDSaveData.storage(input, "output_storage_slots"));
        this.fuelStorageSlots.deserializeNBT(input.lookup(), BDSaveData.storage(input, "fuel_storage_slots"));
        this.fuelReturnSlots.deserializeNBT(input.lookup(), BDSaveData.storage(input, "fuel_return_slots"));
        this.litTime = readTimes(input, "lit_time");
        this.litDuration = readTimes(input, "lit_duration");
        this.cookTime = readTimes(input, "cook_time");
        for (int i = 0; i < capacity; i++)
            cookingItems.set(i, inputStorageSlots.getStackBySlot(i).key());
        this.cookTimeTotal = readTimes(input, "cook_time_total");
        List<Float> speeds = input.read("fuel_speed", Codec.FLOAT.listOf()).orElse(List.of());
        for (int i = 0; i < capacity; i++)
            fuelSpeed.set(i, i < speeds.size() ? speeds.get(i) : 0.0F);
        double loadedExperience = input.getDoubleOr("stored_experience", 0.0D);
        this.storedExperience = Double.isFinite(loadedExperience) && loadedExperience > 0.0D ? loadedExperience : 0.0D;
    }

    @Override
    protected void saveAdditional(@NotNull ValueOutput output)
    {
        super.saveAdditional(output);
        output.store("input_filter_slots", CompoundTag.CODEC, this.inputFilterSlots.serializeNBT(lookupProvider()));
        output.store("fuel_filter_slots", CompoundTag.CODEC, this.fuelFilterSlots.serializeNBT(lookupProvider()));
        output.store("input_storage_slots", CompoundTag.CODEC, this.inputStorageSlots.serializeNBT(lookupProvider()));
        output.store("output_storage_slots", CompoundTag.CODEC, this.outputStorageSlots.serializeNBT(lookupProvider()));
        output.store("fuel_storage_slots", CompoundTag.CODEC, this.fuelStorageSlots.serializeNBT(lookupProvider()));
        output.store("fuel_return_slots", CompoundTag.CODEC, this.fuelReturnSlots.serializeNBT(lookupProvider()));
        output.putIntArray("lit_time", toIntArray(litTime));
        output.putIntArray("lit_duration", toIntArray(litDuration));
        output.putIntArray("cook_time", toIntArray(cookTime));
        output.putIntArray("cook_time_total", toIntArray(cookTimeTotal));
        output.store("fuel_speed", Codec.FLOAT.listOf(), fuelSpeed);
        output.putDouble("stored_experience", this.storedExperience);
    }

    private static int[] toIntArray(List<Integer> values)
    {
        return values.stream().mapToInt(Integer::intValue).toArray();
    }

    // 每个任务格一项，存档里缺少的记为 0
    private static List<Integer> readTimes(ValueInput input, String key)
    {
        int[] source = input.getIntArray(key).orElseGet(() -> new int[0]);
        List<Integer> times = new ArrayList<>(capacity);
        for (int i = 0; i < capacity; i++)
            times.add(i < source.length ? source[i] : 0);
        return times;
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
    public @Nullable AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player)
    {
        awardStoredExperience(player);
        return new NetFurnaceMenu(containerId, inventory, this);
    }

}
