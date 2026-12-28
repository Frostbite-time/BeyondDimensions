package com.wintercogs.beyonddimensions.api.storage.handler.impl;

import com.google.common.collect.HashMultimap;
import com.google.common.collect.Multimap;
import com.mojang.serialization.DynamicOps;
import com.wintercogs.beyonddimensions.BeyondDimensions;
import com.wintercogs.beyonddimensions.api.storage.handler.IStackHandler;
import com.wintercogs.beyonddimensions.api.storage.key.ErrorData;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.util.LegacyItemData;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.tags.TagKey;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

public abstract class AbstractUnorderedStackHandler implements IStackHandler
{

    /* ---------- 是否保留 amount==0 的键 ---------- */
    public enum ZeroPolicy
    {KEEP_ZERO, REMOVE_ON_ZERO}

    /* ---------- UI 时间戳维护策略 ---------- */
    public enum UiTimestampPolicy
    {NONE, AUTO} // NONE: 不主动维护；AUTO: 自动维护

    private @NotNull ZeroPolicy zeroPolicy;
    private @NotNull UiTimestampPolicy uiTimestampPolicy; // 默认自动维护（可通过 setter 修改）

    protected AbstractUnorderedStackHandler(ZeroPolicy policy, UiTimestampPolicy uiTimestampPolicy)
    {
        this.zeroPolicy = Objects.requireNonNull(policy);
        this.uiTimestampPolicy = Objects.requireNonNull(uiTimestampPolicy);
    }

    /* ---------- 内部存储 ---------- */
    protected final Map<IStackKey<?>, Long> storage = new HashMap<>();
    protected final ArrayList<IStackKey<?>> slotIndex = new ArrayList<>();
    protected final Map<IStackKey<?>, Integer> posMap = new HashMap<>();
    /**
     * 对外输出用的堆叠（能力按槽位读取时使用），首次读取时才建立，见 {@link #getOutStackByKey}
     */
    protected final Map<IStackKey<?>, Object> key2stackMap = new HashMap<>();
    protected final Map<Identifier, TypeBucket> type2buckets = new HashMap<>();
    /**
     * 标签索引，首次按标签取出时才建立，标签重载后重建；读取请用 {@link #tagIndex()}
     */
    protected final Multimap<TagKey<?>, IStackKey<?>> tag2stackMap = HashMultimap.create();

    /* ---------- 模糊匹配索引：(类型, 模糊分组) → 变体，按加入顺序 ---------- */
    private record FuzzyGroup(Identifier type, Object group)
    {
        static FuzzyGroup of(IStackKey<?> key)
        {
            return new FuzzyGroup(key.getTypeId(), key.fuzzyGroup());
        }
    }

    private final Map<FuzzyGroup, TreeMap<Long, IStackKey<?>>> fuzzyIndex = new HashMap<>();
    /**
     * 每个键加入时的序号。变体按它排序，事务回滚时还原序号，数量相同的变体先后不变
     */
    private final Map<IStackKey<?>, Long> joinOrder = new HashMap<>();
    private long nextJoinOrder;

    /* ---------- 标签索引的代次：标签重载时加一，各存储的标签索引随之过期 ---------- */
    private static volatile int tagGeneration;
    private int tagIndexGeneration = -1;

    /* ---------- 存档：每个键编码后的 NBT。键不可变，编码结果不再修改，可直接复用 ---------- */
    private final Map<IStackKey<?>, CompoundTag> encodedKeys = new HashMap<>();
    private HolderGetter.Provider encodedProvider;

    /* ---------- 读档：每个键在存档里的原样数据，保存时编码不了就写回它；正常编码过一次后不再需要 ---------- */
    private final Map<IStackKey<?>, Tag> loadedKeys = new HashMap<>();

    /* ---------- 仅供 UI 使用的时间表 ---------- */
    /**
     * 记录该 Key 最近一次“从无到有建槽位”的时间（毫秒时间戳）。仅供 UI 展示，无其他语义。
     */
    protected final Map<IStackKey<?>, Long> creationTimeMap = new HashMap<>();
    /**
     * 记录该 Key 最近一次“数量被修改”的时间（毫秒时间戳）。仅供 UI 展示，无其他语义。
     */
    protected final Map<IStackKey<?>, Long> lastModifiedTimeMap = new HashMap<>();

    /* ---------- 只读、动态的 KeyAmount 视图 ---------- */
    private final List<KeyAmount> entriesView = Collections.unmodifiableList(
            new AbstractList<>()
            {
                @Override
                public KeyAmount get(int index)
                {
                    IStackKey<?> key = slotIndex.get(index);
                    long amt = storage.getOrDefault(key, 0L);
                    return new KeyAmount(key, amt);
                }

                @Override
                public int size()
                {
                    return slotIndex.size();
                }
            }
    );

    /* ---------- 订阅：强/弱 + 增量上下文 ---------- */
    @FunctionalInterface
    public interface DeltaListener
    {
        void onDelta(IStackKey<?> key, long size, boolean insert);
    }

    @FunctionalInterface
    public interface AnyChangeListener
    {
        void onAnyChange();
    }

    @FunctionalInterface
    public interface QuadConsumer<A, B, C, D>
    {
        void accept(A a, B b, C c, D d);
    }

    private static final class OwnerRef extends WeakReference<Object>
    {
        OwnerRef(Object owner, ReferenceQueue<Object> q)
        {
            super(owner, q);
        }
    }

    private static final class AnyEntry
    {
        final OwnerRef ownerRef;
        final AnyChangeListener listener;

        AnyEntry(OwnerRef ref, AnyChangeListener l)
        {
            this.ownerRef = ref;
            this.listener = l;
        }
    }

    private static final class DeltaEntry
    {
        final OwnerRef ownerRef;
        final DeltaListener listener;

        DeltaEntry(OwnerRef ref, DeltaListener l)
        {
            this.ownerRef = ref;
            this.listener = l;
        }
    }

    private final CopyOnWriteArrayList<AnyEntry> anyListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<DeltaEntry> deltaListeners = new CopyOnWriteArrayList<>();
    private int deltaContextDepth = 0;

    private void beginDeltaContext()
    {
        deltaContextDepth++;
    }

    private void endDeltaContext()
    {
        deltaContextDepth = Math.max(0, deltaContextDepth - 1);
    }

    private boolean inDeltaContext()
    {
        return deltaContextDepth > 0;
    }

    private final ReferenceQueue<Object> refQueue = new ReferenceQueue<>();

    /* ---------- 可配置容量/槽位上限 ---------- */
    public long slotCapacity = Long.MAX_VALUE;
    public int slotMaxSize = Integer.MAX_VALUE;

    /* =================== UI 时间策略：工具 =================== */
    protected long nowMillis()
    {
        return System.currentTimeMillis();
    }

    /**
     * 主动覆写：设定某个 key 的“建槽位时间”
     */
    public void setCreationTime(IStackKey<?> key, long timeMillis)
    {
        if (key != null) creationTimeMap.put(key, timeMillis);
    }

    /**
     * 主动覆写：设定某个 key 的“最后修改时间”
     */
    public void setLastModifiedTime(IStackKey<?> key, long timeMillis)
    {
        if (key != null) lastModifiedTimeMap.put(key, timeMillis);
    }

    /**
     * 获取“建槽位时间表”，返回的是真实引用而不是副本
     */
    public Map<IStackKey<?>, Long> getCreationTimeMap()
    {
        return creationTimeMap;
    }

    /**
     * 获取“最后修改时间表”，返回的是真实引用而不是副本
     */
    public Map<IStackKey<?>, Long> getLastModifiedTimeMap()
    {
        return lastModifiedTimeMap;
    }

    /**
     * 切换 UI 时间戳策略
     */
    public void setUiTimestampPolicy(@NotNull UiTimestampPolicy policy)
    {
        Objects.requireNonNull(policy);
        if (this.uiTimestampPolicy == policy) return;

        this.uiTimestampPolicy = policy;
    }

    @NotNull
    public UiTimestampPolicy getUiTimestampPolicy()
    {
        return this.uiTimestampPolicy;
    }

    public void setZeroPolicy(@NotNull ZeroPolicy policy)
    {
        Objects.requireNonNull(policy);
        if (this.zeroPolicy == policy) return;

        this.zeroPolicy = policy;
        reconcileAfterZeroPolicyChange();
    }

    @NotNull
    public ZeroPolicy getZeroPolicy()
    {
        return this.zeroPolicy;
    }

    /**
     * 零值策略切换到 REMOVE_ON_ZERO 时，清理数量为零的键
     */
    private void reconcileAfterZeroPolicyChange()
    {
        if (this.zeroPolicy != ZeroPolicy.REMOVE_ON_ZERO) return;

        boolean anyChange = false;
        for (Iterator<Map.Entry<IStackKey<?>, Long>> it = storage.entrySet().iterator(); it.hasNext(); )
        {
            Map.Entry<IStackKey<?>, Long> e = it.next();
            if (e.getValue() <= 0L)
            {
                anyChange = true;
                IStackKey<?> key = e.getKey();
                it.remove();
                removeFromIndex(key);
            }
        }

        if (anyChange)
        {
            onChange();
        }
    }

    /* ================= 公共订阅 API ================= */
    public AutoCloseable subscribeAny(Object owner, AnyChangeListener onAny)
    {
        if (owner == null || onAny == null) throw new IllegalArgumentException();
        drainRefQueue();
        AnyEntry e = new AnyEntry(new OwnerRef(owner, refQueue), onAny);
        anyListeners.add(e);
        return () -> anyListeners.remove(e);
    }

    public AutoCloseable subscribeDelta(Object owner, DeltaListener onDelta)
    {
        if (owner == null || onDelta == null) throw new IllegalArgumentException();
        drainRefQueue();
        DeltaEntry e = new DeltaEntry(new OwnerRef(owner, refQueue), onDelta);
        deltaListeners.add(e);
        return () -> deltaListeners.remove(e);
    }

    public <T> AutoCloseable subscribeAnyWeak(T owner, java.util.function.Consumer<T> onAny)
    {
        if (owner == null || onAny == null) throw new IllegalArgumentException();
        drainRefQueue();
        OwnerRef ref = new OwnerRef(owner, refQueue);
        AnyEntry e = new AnyEntry(ref, () -> {
            @SuppressWarnings("unchecked") T o = (T) ref.get();
            if (o != null) onAny.accept(o);
            else drainRefQueue();
        });
        anyListeners.add(e);
        return () -> anyListeners.remove(e);
    }

    public <T> AutoCloseable subscribeDeltaWeak(T owner, QuadConsumer<T, IStackKey<?>, Long, Boolean> onDelta)
    {
        if (owner == null || onDelta == null) throw new IllegalArgumentException();
        drainRefQueue();
        OwnerRef ref = new OwnerRef(owner, refQueue);
        DeltaEntry e = new DeltaEntry(ref, (type, size, insert) -> {
            @SuppressWarnings("unchecked") T o = (T) ref.get();
            if (o != null) onDelta.accept(o, type, size, insert);
            else drainRefQueue();
        });
        deltaListeners.add(e);
        return () -> deltaListeners.remove(e);
    }

    protected void fireChange()
    {
        if (inDeltaContext()) return;
        drainRefQueue();
        for (AnyEntry e : anyListeners)
        {
            try
            {
                e.listener.onAnyChange();
            }
            catch (Throwable ignored)
            {
            }
        }
    }

    protected void fireDelta(IStackKey<?> type, long size, boolean insert)
    {
        drainRefQueue();
        for (DeltaEntry e : deltaListeners)
        {
            try
            {
                e.listener.onDelta(type, size, insert);
            }
            catch (Throwable ignored)
            {
            }
        }
    }

    private void drainRefQueue()
    {
        OwnerRef ref;
        while ((ref = (OwnerRef) refQueue.poll()) != null)
        {
            OwnerRef dead = ref;
            anyListeners.removeIf(e -> e.ownerRef == dead);
            deltaListeners.removeIf(e -> e.ownerRef == dead);
        }
    }

    /* ============== 生命周期：留给子类覆写的统一入口 ============== */
    @Override
    public void onChange()
    {
        fireChange();
    }

    protected void onContentChanged(IStackKey<?> type, long size, boolean insert)
    {
        beginDeltaContext();
        try
        {
            onChange();
        }
        finally
        {
            endDeltaContext();
        }
        fireDelta(type, size, insert);
    }

    /* ================= IStackHandler 实现（通用） ================= */
    @Override
    public List<KeyAmount> getStorage()
    {
        return entriesView;
    }

    @Override
    public void clearStorage()
    {
        resetContents();
        onChange();
    }

    private void resetContents()
    {
        storage.clear();
        slotIndex.clear();
        posMap.clear();
        key2stackMap.clear();
        type2buckets.clear();
        tag2stackMap.clear();
        tagIndexGeneration = -1;
        fuzzyIndex.clear();
        encodedKeys.clear();
        loadedKeys.clear();
        creationTimeMap.clear();
        lastModifiedTimeMap.clear();
    }

    @Override
    public @NotNull KeyAmount getStackBySlot(int slot)
    {
        if (slot < 0 || slot >= slotIndex.size()) return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        IStackKey<?> key = slotIndex.get(slot);
        return new KeyAmount(key, storage.getOrDefault(key, 0L));
    }

    @Override
    public @NotNull KeyAmount getStackByKey(IStackKey<?> key)
    {
        if (key == null) return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        return new KeyAmount(key, storage.getOrDefault(key, 0L));
    }

    @Override
    public boolean hasStack(IStackKey<?> key)
    {
        if (key == null) return false;
        if (this.zeroPolicy == ZeroPolicy.KEEP_ZERO)
        {
            return storage.containsKey(key);
        }
        return storage.getOrDefault(key, 0L) > 0L;
    }

    public long setAmountByKey(IStackKey<?> key, long amount)
    {
        if (key == null) return 0L;

        long current = storage.getOrDefault(key, 0L);
        long target = Math.max(0L, Math.min(amount, slotCapacity));
        if (target == current) return current;

        if (target == 0L)
        {
            if (zeroPolicy == ZeroPolicy.REMOVE_ON_ZERO)
            {
                if (current > 0L || posMap.containsKey(key))
                {
                    storage.remove(key);
                    removeFromIndex(key);
                    // 修改时间：数量变化
                    if (uiTimestampPolicy == UiTimestampPolicy.AUTO)
                    {
                        lastModifiedTimeMap.put(key, nowMillis());
                    }
                    onContentChanged(key, current, false);
                }
            }
            else
            { // 策略为 KEEP_ZERO：保留数量为零的键
                storage.put(key, 0L);
                ensureInIndex(key); // ensureInIndex 内部会做“建槽位时间”记录（首次）
                if (uiTimestampPolicy == UiTimestampPolicy.AUTO)
                {
                    lastModifiedTimeMap.put(key, nowMillis());
                }
                long delta = current; // 全部减少
                if (delta > 0L) onContentChanged(key, delta, false);
            }
            return 0L;
        }

        // 以下是 target 大于 0 的情况
        boolean isNew = (current == 0L) && !posMap.containsKey(key);
        if (isNew && slotIndex.size() >= slotMaxSize)
        {
            return current;
        }
        storage.put(key, target);
        ensureInIndex(key);
        if (uiTimestampPolicy == UiTimestampPolicy.AUTO)
        {
            lastModifiedTimeMap.put(key, nowMillis());
        }
        long delta = Math.abs(target - current);
        if (delta > 0L) onContentChanged(key, delta, target > current);
        return target;
    }

    @Override
    public void setStackDirectly(int slot, IStackKey<?> newKey, long amount)
    {
        if (slot < 0 || slot >= slotIndex.size()) return;

        IStackKey<?> oldKey = slotIndex.get(slot);
        long target = Math.max(0L, amount);

        if (Objects.equals(oldKey, newKey))
        {
            setAmountByKey(oldKey, target);
            return;
        }

        long oldAmt = storage.getOrDefault(oldKey, 0L);
        if (zeroPolicy == ZeroPolicy.REMOVE_ON_ZERO)
        {
            storage.remove(oldKey);
            removeFromIndex(oldKey);
        }
        else
        {
            storage.put(oldKey, 0L);
            // 保留索引
        }
        if (uiTimestampPolicy == UiTimestampPolicy.AUTO)
        {
            lastModifiedTimeMap.put(oldKey, nowMillis());
        }
        if (oldAmt > 0L) onContentChanged(oldKey, oldAmt, false);

        if (newKey != null)
        {
            setAmountByKey(newKey, target);
            if (uiTimestampPolicy == UiTimestampPolicy.AUTO)
            {
                lastModifiedTimeMap.put(newKey, nowMillis());
            }
        }
    }

    @Override
    public void addStackDirectly(IStackKey<?> key, long amount)
    {
        insert(key, amount, false);
    }

    @Override
    public @NotNull KeyAmount insert(int slot, IStackKey<?> key, long amount, boolean simulate)
    {
        return insert(key, amount, simulate);
    }

    @Override
    public @NotNull KeyAmount insert(IStackKey<?> key, long amount, boolean simulate)
    {
        if (key == null) return new KeyAmount(EmptyStackKey.INSTANCE, Math.max(0L, amount));
        long add = Math.max(0L, amount);
        if (add == 0L) return new KeyAmount(key, 0L);

        long current = storage.getOrDefault(key, 0L);
        boolean needNewSlot = (current == 0L) && !posMap.containsKey(key);
        if (needNewSlot && slotIndex.size() >= slotMaxSize)
        {
            return new KeyAmount(key, add);
        }

        long cap = slotCapacity;
        long room = cap <= current ? 0L : (cap - current);
        if (room <= 0L) return new KeyAmount(key, add);

        long actual = Math.min(room, add);
        long leftover = add - actual;

        if (!simulate)
        {
            storage.put(key, current + actual);
            ensureInIndex(key);
            if (uiTimestampPolicy == UiTimestampPolicy.AUTO)
            {
                lastModifiedTimeMap.put(key, nowMillis());
            }
            onContentChanged(key, actual, true);
        }
        return new KeyAmount(key, leftover);
    }

    private @NotNull KeyAmount extractByKey(IStackKey<?> key, long count, boolean simulate)
    {
        long current = storage.getOrDefault(key, 0L);
        if (current <= 0L) return new KeyAmount(key, 0L);

        long take = Math.min(count, current);
        if (!simulate)
        {
            long left = current - take;
            if (left == 0L)
            {
                if (uiTimestampPolicy == UiTimestampPolicy.AUTO)
                {
                    lastModifiedTimeMap.put(key, nowMillis());
                }
                if (zeroPolicy == ZeroPolicy.REMOVE_ON_ZERO)
                {
                    storage.remove(key);
                    removeFromIndex(key);
                }
                else
                {
                    storage.put(key, 0L);
                    ensureInIndex(key);
                }
            }
            else
            {
                storage.put(key, left);
                if (uiTimestampPolicy == UiTimestampPolicy.AUTO)
                {
                    lastModifiedTimeMap.put(key, nowMillis());
                }
            }
            onContentChanged(key, take, false);
        }
        return new KeyAmount(key, take);
    }

    @Override
    public @NotNull KeyAmount extract(int slot, long count, boolean simulate)
    {
        if (slot < 0 || slot >= slotIndex.size() || count <= 0L)
        {
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        }
        IStackKey<?> key = slotIndex.get(slot);
        return extractByKey(key, count, simulate);
    }

    /**
     * 模糊匹配时取数量最多的变体，数量相同时取先加入的
     */
    @Override
    public @NotNull KeyAmount extract(IStackKey<?> key, long amount, boolean simulate, boolean fuzzy)
    {
        if (fuzzy && key != null)
        {
            key = mostAbundantVariant(key);
        }
        if (key == null || amount <= 0L) return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        return extractByKey(key, amount, simulate);
    }

    /**
     * 与 key 模糊匹配、数量最多的变体；数量相同时取先加入的，没有时返回 null
     */
    protected @Nullable IStackKey<?> mostAbundantVariant(IStackKey<?> key)
    {
        TreeMap<Long, IStackKey<?>> variants = fuzzyIndex.get(FuzzyGroup.of(key));
        if (variants == null) return null;
        IStackKey<?> best = null;
        long most = 0L;
        for (IStackKey<?> variant : variants.values())
        {
            long amount = storage.getOrDefault(variant, 0L);
            if (amount > most && variant.isSame(key))
            {
                most = amount;
                best = variant;
            }
        }
        return best;
    }

    @Override
    public List<KeyAmount> getFuzzyMatches(IStackKey<?> key)
    {
        if (key == null) return List.of();
        TreeMap<Long, IStackKey<?>> variants = fuzzyIndex.get(FuzzyGroup.of(key));
        if (variants == null) return List.of();
        List<KeyAmount> out = new ArrayList<>(variants.size());
        for (IStackKey<?> variant : variants.values())
        {
            long amount = storage.getOrDefault(variant, 0L);
            if (amount > 0L && variant.isSame(key)) out.add(new KeyAmount(variant, amount));
        }
        return out;
    }

    public @NotNull KeyAmount extract(TagKey<?> tagKey, long amount, boolean simulate)
    {
        var key = tagIndex().get(tagKey).stream().findFirst();
        if (key.isEmpty() || amount <= 0L) return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        return extractByKey(key.get(), amount, simulate);
    }

    /**
     * 标签到资源的索引，首次调用时建立，标签重载后重建
     */
    protected Multimap<TagKey<?>, IStackKey<?>> tagIndex()
    {
        if (tagIndexGeneration != tagGeneration)
        {
            tag2stackMap.clear();
            for (IStackKey<?> key : slotIndex)
            {
                key.getTags().forEach(tag -> tag2stackMap.put(tag, key));
            }
            tagIndexGeneration = tagGeneration;
        }
        return tag2stackMap;
    }

    /**
     * 标签重载后调用，让所有存储的标签索引在下次使用时重建
     */
    public static void invalidateTagIndexes()
    {
        tagGeneration++;
    }

    /**
     * 直接加入数量：不经过插入钩子，不受容量与种类上限约束，用于读档与合并网络。
     * 只发出增量通知，调用方在一批之后调用 {@link #onChange()}
     */
    public void restore(IStackKey<?> key, long amount)
    {
        if (key == null || key.isEmpty() || amount <= 0L) return;
        long current = storage.getOrDefault(key, 0L);
        long next = current + amount;
        storage.put(key, next < 0L ? Long.MAX_VALUE : next);
        ensureInIndex(key);
        if (uiTimestampPolicy == UiTimestampPolicy.AUTO)
        {
            lastModifiedTimeMap.put(key, nowMillis());
        }
        fireDelta(key, amount, true);
    }

    @Override
    public long getSlotCapacity(int slot)
    {
        return slotCapacity;
    }

    @Override
    public boolean isStackValid(int slot, IStackKey<?> key)
    {
        return true;
    }

    @Override
    public boolean isEmpty()
    {
        return slotIndex.isEmpty();
    }

    /* ---------------- 撤销：事务回滚时把一个资源恢复到改动之前 ---------------- */

    /**
     * 一个资源改动之前的状态。位置与时间一并记下，恢复后按槽位读取的一方看到的顺序不变
     */
    protected record EntryState(IStackKey<?> key, long amount, int slot, int bucketSlot, long order, @Nullable Long created,
                                @Nullable Long modified, @Nullable CompoundTag encoded, @Nullable Tag loaded)
    {
    }

    protected final EntryState captureEntry(IStackKey<?> key)
    {
        Integer slot = posMap.get(key);
        if (slot == null)
            return new EntryState(key, 0L, -1, -1, -1L, null, null, null, null);
        return new EntryState(key, storage.getOrDefault(key, 0L), slot, bucketOf(key.getTypeId()).pos.get(key), joinOrder.get(key),
                creationTimeMap.get(key), lastModifiedTimeMap.get(key), encodedKeys.get(key), loadedKeys.get(key));
    }

    /**
     * 撤销一次改动：数量按 change 反向调整，期间别处对同一资源的改动得以保留。
     * 事务期间的改动没有通知过任何人，撤销时同样不通知
     *
     * @param change 当时改动的数量，增加为正
     */
    protected final void revertEntry(EntryState before, long change)
    {
        IStackKey<?> key = before.key();
        long current = storage.getOrDefault(key, 0L);
        long target = Math.max(0L, current - change);
        if (target == 0L && (before.slot() < 0 || zeroPolicy == ZeroPolicy.REMOVE_ON_ZERO))
        {
            storage.remove(key);
            removeFromIndex(key);
        }
        else
        {
            boolean gone = !posMap.containsKey(key);
            storage.put(key, target);
            ensureInIndex(key);
            if (gone && before.slot() >= 0)
            {
                swapSlots(posMap.get(key), before.slot());
                bucketOf(key.getTypeId()).swap(key, before.bucketSlot());
                leaveFuzzyGroup(key);
                joinFuzzyGroup(key, before.order());
                if (before.encoded() != null) encodedKeys.put(key, before.encoded());
                if (before.loaded() != null) loadedKeys.put(key, before.loaded());
            }
            if (before.created() != null) creationTimeMap.put(key, before.created());
            if (before.modified() != null) lastModifiedTimeMap.put(key, before.modified());
        }
    }

    private void swapSlots(int a, int b)
    {
        if (a == b || b >= slotIndex.size()) return;
        Collections.swap(slotIndex, a, b);
        posMap.put(slotIndex.get(a), a);
        posMap.put(slotIndex.get(b), b);
    }

    private void joinFuzzyGroup(IStackKey<?> key, long order)
    {
        joinOrder.put(key, order);
        fuzzyIndex.computeIfAbsent(FuzzyGroup.of(key), g -> new TreeMap<>()).put(order, key);
    }

    private void leaveFuzzyGroup(IStackKey<?> key)
    {
        Long order = joinOrder.remove(key);
        if (order == null) return;
        FuzzyGroup group = FuzzyGroup.of(key);
        TreeMap<Long, IStackKey<?>> variants = fuzzyIndex.get(group);
        if (variants != null && variants.remove(order) != null && variants.isEmpty()) fuzzyIndex.remove(group);
    }

    /* ---------------- 索引维护：O(1) 换尾 ---------------- */
    protected void ensureInIndex(IStackKey<?> key)
    {
        if (posMap.containsKey(key)) return;
        int idx = slotIndex.size();
        slotIndex.add(key);
        posMap.put(key, idx);
        bucketOf(key.getTypeId()).add(key);
        joinFuzzyGroup(key, nextJoinOrder++);
        if (tagIndexGeneration == tagGeneration)
        {
            key.getTags().forEach(tag -> tag2stackMap.put(tag, key));
        }
        // 新建槽位时间
        if (uiTimestampPolicy == UiTimestampPolicy.AUTO)
        {
            creationTimeMap.put(key, nowMillis());
        }
    }

    protected void removeFromIndex(IStackKey<?> key)
    {
        Integer pos = posMap.remove(key);
        if (pos == null) return;
        int last = slotIndex.size() - 1;
        if (pos != last)
        {
            IStackKey<?> tail = slotIndex.get(last);
            slotIndex.set(pos, tail);
            posMap.put(tail, pos);
        }
        slotIndex.remove(last);
        bucketOf(key.getTypeId()).remove(key);
        key2stackMap.remove(key);
        leaveFuzzyGroup(key);
        if (tagIndexGeneration == tagGeneration)
        {
            key.getTags().forEach(tag -> tag2stackMap.remove(tag, key));
        }
        encodedKeys.remove(key);
        loadedKeys.remove(key);
        // 为避免无上限增长，这里选择在移除槽位时一并清理时间记录
        creationTimeMap.remove(key);
        lastModifiedTimeMap.remove(key);
    }

    /* ---------------- 类型桶 ---------------- */
    public static final class TypeBucket
    {
        final ArrayList<IStackKey<?>> keys = new ArrayList<>();
        final Map<IStackKey<?>, Integer> pos = new HashMap<>();

        void add(IStackKey<?> k)
        {
            if (pos.containsKey(k)) return;
            int i = keys.size();
            keys.add(k);
            pos.put(k, i);
        }

        void remove(IStackKey<?> k)
        {
            Integer p = pos.remove(k);
            if (p == null) return;
            int last = keys.size() - 1;
            if (p != last)
            {
                IStackKey<?> tail = keys.get(last);
                keys.set(p, tail);
                pos.put(tail, p);
            }
            keys.remove(last);
        }

        void swap(IStackKey<?> k, int to)
        {
            Integer from = pos.get(k);
            if (from == null || from == to || to >= keys.size()) return;
            Collections.swap(keys, from, to);
            pos.put(keys.get(from), from);
            pos.put(k, to);
        }

        public int size()
        {
            return keys.size();
        }

        public IStackKey<?> get(int i)
        {
            return keys.get(i);
        }
    }

    protected TypeBucket bucketOf(Identifier type)
    {
        return type2buckets.computeIfAbsent(type, t -> new TypeBucket());
    }

    public Optional<TypeBucket> getBucket(Identifier type)
    {
        return Optional.ofNullable(type2buckets.get(type));
    }

    /**
     * 对外输出用的堆叠，同一资源每次返回同一个对象；首次读取时建立，存储里没有的资源返回 null
     */
    public Object getOutStackByKey(IStackKey<?> key)
    {
        Object out = key2stackMap.get(key);
        if (out == null && key != null && posMap.containsKey(key))
        {
            out = key.copyStack();
            key2stackMap.put(key, out);
        }
        return out;
    }

    /* ---------------- NBT 序列化（仅写新格式） ---------------- */
    public CompoundTag serializeNBT(HolderGetter.Provider provider)
    {
        CompoundTag tag = new CompoundTag();
        LegacyItemData.markVersion(tag, LegacyItemData.currentVersion());
        tag.putLong("slot_capacity", this.slotCapacity);
        tag.putInt("slot_max_size", this.slotMaxSize);

        ListTag stacksTag = new ListTag();
        final boolean writeZero = (zeroPolicy == ZeroPolicy.KEEP_ZERO);
        final DynamicOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, provider);
        if (encodedProvider != provider)
        {
            encodedKeys.clear();
            encodedProvider = provider;
        }

        for (Map.Entry<IStackKey<?>, Long> entry : storage.entrySet())
        {
            IStackKey<?> key = entry.getKey();
            long value = entry.getValue();
            if (key == null || key.isEmpty()) continue;
            if (!writeZero && value <= 0L) continue;

            CompoundTag ct = encodedKeys.get(key);
            if (ct == null)
            {
                // 一个资源编码不了不中断整个存储的保存：写回读档时的原样数据，或封装成错误数据
                ErrorData.Saved saved = ErrorData.encodeForSave(key, ops, loadedKeys.get(key));
                if (saved == null) continue;
                if (!(saved.tag() instanceof CompoundTag encodedTag))
                {
                    BeyondDimensions.LOGGER.warn("Encoded IStackKey is not a CompoundTag: {} | key={}",
                            saved.tag().getClass().getName(), key);
                    continue;
                }
                if (saved.encoded()) loadedKeys.remove(key);
                ct = encodedTag;
                encodedKeys.put(key, ct);
            }

            CompoundTag stackTag = new CompoundTag();
            stackTag.put("key", ct);
            stackTag.putLong("amount", value);
            stacksTag.add(stackTag);
        }

        tag.put("stacks", stacksTag);
        return tag;
    }

    /* ---------------- NBT 反序列化（新优先 + 旧兼容） ---------------- */

    /**
     * 读档：条目按存档原样恢复，不经过插入钩子，也不受容量与种类上限约束；解析不了的资源封装成错误数据
     */
    public void deserializeNBT(HolderGetter.Provider provider, CompoundTag tag)
    {
        try (ErrorData.Report ignored = ErrorData.report("storage"))
        {
            readEntries(provider, tag);
        }
        onChange();
    }

    private void readEntries(HolderGetter.Provider provider, CompoundTag tag)
    {
        resetContents();
        LegacyItemData.updateStorage(tag);

        slotCapacity = tag.getLongOr("slot_capacity", Long.MAX_VALUE);
        slotMaxSize = tag.getIntOr("slot_max_size", Integer.MAX_VALUE);

        final DynamicOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, provider);

        ListTag stacksNew = tag.getListOrEmpty("stacks");
        if (!stacksNew.isEmpty())
        {
            for (int i = 0; i < stacksNew.size(); i++)
            {
                Tag el = stacksNew.get(i);
                if (!(el instanceof CompoundTag stackTag)) continue;

                long amount = stackTag.getLongOr("amount", 0);
                Tag keyTag = stackTag.get("key");
                if (keyTag == null) continue;

                try
                {
                    IStackKey.CODEC.parse(ops, keyTag)
                            .resultOrPartial(err -> BeyondDimensions.LOGGER.warn("Failed to decode IStackKey: {}", err))
                            .ifPresent(key -> acceptLoaded(key, amount, keyTag));
                }
                catch (Throwable t)
                {
                    BeyondDimensions.LOGGER.warn("Error while decoding new-format entry {}: {}", i, t.toString());
                }
            }
        }
    }

    // 读档的条目照常写入，并记下键在存档里的原样数据
    private void acceptLoaded(IStackKey<?> key, long amount, Tag raw)
    {
        acceptEntry(key, amount);
        if (key != null && !key.isEmpty()) loadedKeys.put(key, raw);
    }

    /* ---------- 辅助：把解码后的 (key, amount) 原样写入当前结构，含零值与 UI 时间策略 ---------- */
    private void acceptEntry(IStackKey<?> key, long amount)
    {
        if (key == null || key.isEmpty()) return;

        if (amount <= 0L)
        {
            if (zeroPolicy == ZeroPolicy.KEEP_ZERO && !storage.containsKey(key))
            {
                storage.put(key, 0L);
                ensureInIndex(key);
            }
        }
        else
        {
            restore(key, amount);
        }

        if (uiTimestampPolicy == UiTimestampPolicy.AUTO)
        {
            long now = nowMillis();
            creationTimeMap.put(key, now);
            lastModifiedTimeMap.put(key, now);
        }
    }


    /* ---------------- 便捷设置 ---------------- */
    public void setSlotCapacity(long capacity)
    {
        this.slotCapacity = capacity;
        onChange();
    }

    public void setSlotMaxSize(int maxSize)
    {
        this.slotMaxSize = maxSize;
        onChange();
    }

    public boolean isFullSlotsSize()
    {
        return slotIndex.size() >= slotMaxSize;
    }
}
