package com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered;

import com.google.common.collect.Multimap;
import com.wintercogs.beyonddimensions.api.storage.handler.IStackHandler;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered.UnorderedStorageTable.Entry;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.TxContext;
import com.wintercogs.beyonddimensions.api.storage.tx.TxParticipant;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.function.Consumer;

/**
 * 无序资源存储基类：定义容量、零值与时间戳策略及事务式读写语义。
 * 底层单表索引、回滚日志、实例级事件总线与存档编解码由同包协作者分别承担。
 */
public abstract class AbstractUnorderedStackHandler implements IStackHandler
{
    public enum ZeroPolicy
    {KEEP_ZERO, REMOVE_ON_ZERO}

    public enum UiTimestampPolicy
    {NONE, AUTO}

    @FunctionalInterface
    public interface DeltaListener
    {
        void onDelta(IStackKey<?> key, boolean insert, long changedAmount, long newAmount);
    }

    @FunctionalInterface
    public interface AnyChangeListener
    {
        void onAnyChange();
    }

    @FunctionalInterface
    public interface PentaConsumer<A, B, C, D, E>
    {
        void accept(A a, B b, C c, D d, E e);
    }

    /**
     * 按资源类型归组的槽位桶，基于 {@code Entry.bucketPos} 维护 O(1) 换尾增删。
     */
    public static final class TypeBucket
    {
        final ArrayList<Entry> bucketEntries = new ArrayList<>();

        void add(Entry entry)
        {
            if (entry.bucketPos >= 0) return;
            entry.bucketPos = bucketEntries.size();
            bucketEntries.add(entry);
        }

        /**
         * 逆转 {@link #remove(Entry)} 的换尾操作，在 LIFO 回滚时将条目恢复回原位。
         */
        void restoreAt(Entry entry, int pos)
        {
            if (entry.bucketPos >= 0) return;
            int size = bucketEntries.size();
            if (pos < 0 || pos >= size)
            {
                entry.bucketPos = size;
                bucketEntries.add(entry);
                return;
            }
            Entry displaced = bucketEntries.get(pos);
            displaced.bucketPos = size;
            bucketEntries.add(displaced);
            entry.bucketPos = pos;
            bucketEntries.set(pos, entry);
        }

        void remove(Entry entry)
        {
            int p = entry.bucketPos;
            if (p < 0) return;
            entry.bucketPos = -1;
            int last = bucketEntries.size() - 1;
            if (p != last)
            {
                Entry tail = bucketEntries.get(last);
                bucketEntries.set(p, tail);
                tail.bucketPos = p;
            }
            bucketEntries.remove(last);
        }

        public int size()
        {
            return bucketEntries.size();
        }

        public IStackKey<?> get(int i)
        {
            return bucketEntries.get(i).key;
        }

        public long getAmount(int i)
        {
            return bucketEntries.get(i).amount;
        }

        public @Nullable Object getOutStack(int i)
        {
            return bucketEntries.get(i).getOrCreateOutStack();
        }
    }

    private @NotNull ZeroPolicy zeroPolicy;
    private @NotNull UiTimestampPolicy uiTimestampPolicy;

    private long slotCapacity = Long.MAX_VALUE;
    private int slotMaxSize = Integer.MAX_VALUE;

    private final UnorderedStorageTable table = new UnorderedStorageTable();
    private final StorageEventBus events = new StorageEventBus();
    private final UnorderedTxJournal journal = new UnorderedTxJournal(this, table, events);
    private final UnorderedStorageNbt nbt = new UnorderedStorageNbt();

    protected AbstractUnorderedStackHandler(ZeroPolicy policy, UiTimestampPolicy uiTimestampPolicy)
    {
        this(policy, uiTimestampPolicy, Long.MAX_VALUE, Integer.MAX_VALUE);
    }

    protected AbstractUnorderedStackHandler(ZeroPolicy policy, UiTimestampPolicy uiTimestampPolicy, long slotCapacity, int slotMaxSize)
    {
        this.zeroPolicy = Objects.requireNonNull(policy);
        this.uiTimestampPolicy = Objects.requireNonNull(uiTimestampPolicy);
        this.slotCapacity = slotCapacity;
        this.slotMaxSize = slotMaxSize;
    }

    protected final TxParticipant getTxParticipant()
    {
        return journal;
    }

    /* =================== 策略与时间戳 =================== */

    protected long nowMillis()
    {
        return System.currentTimeMillis();
    }

    public long getCreationTime(@Nullable IStackKey<?> key)
    {
        Entry entry = table.getIndexed(key);
        return entry != null ? entry.creationTime : -1L;
    }

    public long getLastModifiedTime(@Nullable IStackKey<?> key)
    {
        Entry entry = table.getIndexed(key);
        return entry != null ? entry.lastModifiedTime : -1L;
    }

    public void setCreationTime(IStackKey<?> key, long timeMillis)
    {
        Entry entry = table.getIndexed(key);
        if (entry != null) entry.creationTime = timeMillis;
    }

    public void setLastModifiedTime(IStackKey<?> key, long timeMillis)
    {
        Entry entry = table.getIndexed(key);
        if (entry != null) entry.lastModifiedTime = timeMillis;
    }

    public Map<IStackKey<?>, Long> getCreationTimeMap()
    {
        return table.creationTimeView();
    }

    public Map<IStackKey<?>, Long> getLastModifiedTimeMap()
    {
        return table.lastModifiedTimeView();
    }

    public void setUiTimestampPolicy(@NotNull UiTimestampPolicy policy)
    {
        this.uiTimestampPolicy = Objects.requireNonNull(policy);
    }

    public @NotNull UiTimestampPolicy getUiTimestampPolicy()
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

    public @NotNull ZeroPolicy getZeroPolicy()
    {
        return this.zeroPolicy;
    }

    private void reconcileAfterZeroPolicyChange()
    {
        if (this.zeroPolicy != ZeroPolicy.REMOVE_ON_ZERO) return;
        boolean anyChange = false;
        for (int i = table.slotCount() - 1; i >= 0; i--)
        {
            Entry entry = table.getBySlot(i);
            if (entry.amount <= 0L)
            {
                anyChange = true;
                table.removeFromIndexesAndClearMeta(entry);
                table.removeEntry(entry.key);
            }
        }
        if (anyChange) onChange();
    }

    /* =================== 实例级订阅 API =================== */

    public AutoCloseable subscribeAny(Object owner, AnyChangeListener onAny)
    {
        return events.subscribeAny(owner, onAny);
    }

    public AutoCloseable subscribeDelta(Object owner, DeltaListener onDelta)
    {
        return events.subscribeDelta(owner, onDelta);
    }

    public <T> AutoCloseable subscribeAnyWeak(T owner, Consumer<T> onAny)
    {
        return events.subscribeAnyWeak(owner, onAny);
    }

    public <T> AutoCloseable subscribeDeltaWeak(T owner, PentaConsumer<T, IStackKey<?>, Boolean, Long, Long> onDelta)
    {
        return events.subscribeDeltaWeak(owner, onDelta);
    }

    protected void fireChange()
    {
        events.fireAny();
    }

    protected void fireDelta(IStackKey<?> key, boolean insert, long changedAmount, long newAmount)
    {
        events.fireDelta(key, insert, changedAmount, newAmount);
    }

    @Override
    public void onChange()
    {
        fireChange();
    }

    /* =================== 查询与视图 =================== */

    @Override
    public List<KeyAmount> getStorage()
    {
        return table.entriesView();
    }

    protected List<IStackKey<?>> snapshotKeys()
    {
        return table.snapshotKeys();
    }

    @Override
    public @NotNull KeyAmount getStackBySlot(int slot)
    {
        if (slot < 0 || slot >= table.slotCount()) return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        Entry entry = table.getBySlot(slot);
        return new KeyAmount(entry.key, entry.amount);
    }

    public long getAmountByKey(@Nullable IStackKey<?> key)
    {
        if (key == null || key.isEmpty()) return 0L;
        Entry entry = table.getIndexed(key);
        return entry != null ? entry.amount : 0L;
    }

    @Override
    public @NotNull KeyAmount getStackByKey(IStackKey<?> key)
    {
        if (key == null || key.isEmpty()) return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        return new KeyAmount(key, getAmountByKey(key));
    }

    @Override
    public boolean hasStack(IStackKey<?> key)
    {
        if (key == null || key.isEmpty()) return false;
        Entry entry = table.getIndexed(key);
        if (entry == null) return false;
        return this.zeroPolicy == ZeroPolicy.KEEP_ZERO || entry.amount > 0L;
    }

    @Override
    public boolean isEmpty()
    {
        return table.isEmpty();
    }

    public long getSlotCapacity()
    {
        return slotCapacity;
    }

    public int getSlotMaxSize()
    {
        return slotMaxSize;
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

    public boolean isFullSlotsSize()
    {
        return table.slotCount() >= slotMaxSize;
    }

    public Optional<TypeBucket> getBucket(ResourceLocation type)
    {
        return table.getBucket(type);
    }

    public Object getOutStackByKey(IStackKey<?> key)
    {
        if (key == null || key.isEmpty()) return null;
        Entry entry = table.getIndexed(key);
        return entry != null ? entry.getOrCreateOutStack() : null;
    }

    protected @Nullable IStackKey<?> mostAbundantVariant(IStackKey<?> key)
    {
        return table.mostAbundantVariant(key);
    }

    @Override
    public List<KeyAmount> getFuzzyMatches(IStackKey<?> key)
    {
        return table.getFuzzyMatches(key);
    }

    protected Multimap<TagKey<?>, IStackKey<?>> tagIndex()
    {
        return table.tagIndex();
    }

    public static void invalidateTagIndexes()
    {
        UnorderedStorageTable.invalidateAllTagIndexes();
    }

    /* =================== 事务式修改 =================== */

    @Override
    public void clearStorage(@NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        journal.enlistForStructuralChange(tx);
        for (int i = table.slotCount() - 1; i >= 0; i--)
        {
            Entry entry = table.getBySlot(i);
            journal.recordFullMutation(tx, entry);
            table.removeFromIndexesAndClearMeta(entry);
        }
        // 兜底清理残留的空类型桶与标签索引代次，主表墓碑留待根提交或回滚统一处理
        table.clearIndexesOnly();
    }

    /**
     * 在事务中直接设置某资源的数量（不受 {@code slotCapacity} 与 {@code slotMaxSize} 限制）。
     */
    public long setAmountByKey(IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        if (key == null || key.isEmpty()) return 0L;

        Entry entry = table.getRaw(key);
        boolean existed = entry != null && entry.isIndexed();
        long current = existed ? entry.amount : 0L;
        long target = Math.max(0L, amount);

        if (target == 0L)
        {
            if (zeroPolicy == ZeroPolicy.REMOVE_ON_ZERO)
            {
                if (existed)
                {
                    journal.recordFullMutation(tx, entry);
                    table.removeFromIndexesAndClearMeta(entry);
                }
            }
            else if (!existed)
            {
                entry = table.getOrCreate(key);
                journal.recordFullMutation(tx, entry);
                entry.amount = 0L;
                table.addToIndexes(entry);
            }
            else if (current != 0L)
            {
                journal.recordAmountMutation(tx, entry);
                entry.amount = 0L;
            }
            return 0L;
        }

        if (existed)
        {
            if (target == current) return current;
            journal.recordAmountMutation(tx, entry);
            entry.amount = target;
            return target;
        }

        entry = table.getOrCreate(key);
        journal.recordFullMutation(tx, entry);
        entry.amount = target;
        table.addToIndexes(entry);
        return target;
    }

    /**
     * 直接修改内存设置某资源的数量（不走事务、不可回滚、不受 {@code slotCapacity} 与 {@code slotMaxSize} 限制）。
     *
     * @param notify 为 {@code false} 时不发任何通知，由调用方批量结束后手动调用 {@link #onChange()}
     */
    public long setAmountByKey(IStackKey<?> key, long amount, boolean notify)
    {
        if (journal.hasUncommittedChanges())
        {
            throw new IllegalStateException("Cannot directly modify storage while it has uncommitted transactional mutations");
        }
        if (key == null || key.isEmpty()) return 0L;

        Entry entry = table.getRaw(key);
        boolean existed = entry != null && entry.isIndexed();
        long current = existed ? entry.amount : 0L;
        long target = Math.max(0L, amount);
        boolean nowExisted = existed;

        if (target == 0L)
        {
            if (zeroPolicy == ZeroPolicy.REMOVE_ON_ZERO)
            {
                if (existed)
                {
                    table.removeFromIndexesAndClearMeta(entry);
                    table.removeEntry(key);
                    nowExisted = false;
                }
            }
            else if (!existed)
            {
                entry = table.getOrCreate(key);
                entry.amount = 0L;
                table.addToIndexes(entry);
                nowExisted = true;
            }
            else if (current != 0L)
            {
                entry.amount = 0L;
            }
        }
        else if (existed)
        {
            if (target == current) return current;
            entry.amount = target;
        }
        else
        {
            entry = table.getOrCreate(key);
            entry.amount = target;
            table.addToIndexes(entry);
            nowExisted = true;
        }

        boolean amountChanged = target != current;
        boolean presenceChanged = nowExisted != existed;

        if (uiTimestampPolicy == UiTimestampPolicy.AUTO && nowExisted && (amountChanged || presenceChanged))
        {
            long now = nowMillis();
            if (!existed && entry.creationTime < 0L)
            {
                entry.creationTime = now;
            }
            entry.lastModifiedTime = now;
        }

        if (notify && (amountChanged || presenceChanged))
        {
            if (amountChanged)
            {
                events.beginSuppressAny();
                try
                {
                    onChange();
                }
                finally
                {
                    events.endSuppressAny();
                }
                if (events.hasDeltaListeners())
                {
                    fireDelta(key, target > current, Math.abs(target - current), target);
                }
            }
            else
            {
                onChange();
            }
        }
        return target;
    }

    @Override
    public void setStackDirectly(int slot, IStackKey<?> newKey, long amount, @NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        if (slot < 0 || slot >= table.slotCount()) return;

        Entry oldEntry = table.getBySlot(slot);
        IStackKey<?> oldKey = oldEntry.key;
        long target = Math.max(0L, amount);

        if (Objects.equals(oldKey, newKey))
        {
            setAmountByKey(oldKey, target, tx);
            return;
        }

        if (zeroPolicy == ZeroPolicy.REMOVE_ON_ZERO)
        {
            journal.recordFullMutation(tx, oldEntry);
            table.removeFromIndexesAndClearMeta(oldEntry);
        }
        else
        {
            journal.recordAmountMutation(tx, oldEntry);
            oldEntry.amount = 0L;
        }

        if (newKey != null && !newKey.isEmpty())
        {
            setAmountByKey(newKey, target, tx);
        }
    }

    @Override
    public void setStackDirectly(int slot, IStackKey<?> newKey, long amount, boolean notify)
    {
        if (journal.hasUncommittedChanges())
        {
            throw new IllegalStateException("Cannot directly modify storage while it has uncommitted transactional mutations");
        }
        if (slot < 0 || slot >= table.slotCount()) return;

        IStackKey<?> oldKey = table.getBySlot(slot).key;
        long target = Math.max(0L, amount);

        if (Objects.equals(oldKey, newKey))
        {
            setAmountByKey(oldKey, target, notify);
            return;
        }

        boolean hasNew = newKey != null && !newKey.isEmpty();
        long oldPrev = getAmountByKey(oldKey);
        boolean oldExisted = hasStack(oldKey);
        long newPrev = hasNew ? getAmountByKey(newKey) : 0L;
        boolean newExisted = hasNew && hasStack(newKey);

        setAmountByKey(oldKey, 0L, false);
        long newNow = hasNew ? setAmountByKey(newKey, target, false) : 0L;

        if (!notify) return;

        boolean oldNowExisted = hasStack(oldKey);
        boolean newNowExisted = hasNew && hasStack(newKey);
        boolean oldAmtChanged = oldPrev != 0L;
        boolean newAmtChanged = hasNew && newNow != newPrev;
        boolean anyPresenceChanged = (oldNowExisted != oldExisted) || (newNowExisted != newExisted);

        if (oldAmtChanged || newAmtChanged)
        {
            events.beginSuppressAny();
            try
            {
                onChange();
            }
            finally
            {
                events.endSuppressAny();
            }
            if (events.hasDeltaListeners())
            {
                if (oldAmtChanged)
                {
                    fireDelta(oldKey, false, oldPrev, 0L);
                }
                if (newAmtChanged)
                {
                    fireDelta(newKey, newNow > newPrev, Math.abs(newNow - newPrev), newNow);
                }
            }
        }
        else if (anyPresenceChanged)
        {
            onChange();
        }
    }

    @Override
    public @NotNull KeyAmount insert(int slot, IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        return insert(key, amount, tx);
    }

    @Override
    public @NotNull KeyAmount insert(IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        if (key == null || key.isEmpty()) return new KeyAmount(Objects.requireNonNullElse(key, EmptyStackKey.INSTANCE), Math.max(0L, amount));
        long add = Math.max(0L, amount);
        if (add == 0L) return new KeyAmount(key, 0L);

        Entry entry = table.getRaw(key);
        boolean existed = entry != null && entry.isIndexed();
        if (!existed && table.slotCount() >= slotMaxSize)
        {
            return new KeyAmount(key, add);
        }

        long current = existed ? entry.amount : 0L;
        long room = slotCapacity <= current ? 0L : (slotCapacity - current);
        if (room <= 0L) return new KeyAmount(key, add);

        long actual = Math.min(room, add);
        long leftover = add - actual;

        if (existed)
        {
            journal.recordAmountMutation(tx, entry);
            entry.amount = current + actual;
        }
        else
        {
            entry = table.getOrCreate(key);
            journal.recordFullMutation(tx, entry);
            entry.amount = actual;
            table.addToIndexes(entry);
        }
        return new KeyAmount(key, leftover);
    }

    @Override
    public @NotNull KeyAmount extract(int slot, long count, @NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        if (slot < 0 || slot >= table.slotCount() || count <= 0L)
        {
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        }
        return extractByKey(table.getBySlot(slot).key, count, tx);
    }

    @Override
    public @NotNull KeyAmount extract(IStackKey<?> key, long amount, boolean fuzzy, @NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        if (key == null || key.isEmpty() || amount <= 0L) return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        if (fuzzy)
        {
            key = mostAbundantVariant(key);
        }
        if (key == null || key.isEmpty()) return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        return extractByKey(key, amount, tx);
    }

    public @NotNull KeyAmount extract(TagKey<?> tagKey, long amount, @NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        var key = tagIndex().get(tagKey).stream().findFirst();
        if (key.isEmpty() || amount <= 0L) return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        return extractByKey(key.get(), amount, tx);
    }

    private @NotNull KeyAmount extractByKey(IStackKey<?> key, long count, @NotNull TxContext tx)
    {
        Entry entry = table.getIndexed(key);
        if (entry == null || entry.amount <= 0L)
        {
            return new KeyAmount(key, 0L);
        }

        long current = entry.amount;
        long take = Math.min(count, current);
        if (take <= 0L) return new KeyAmount(key, 0L);

        long left = current - take;
        if (left == 0L && zeroPolicy == ZeroPolicy.REMOVE_ON_ZERO)
        {
            journal.recordFullMutation(tx, entry);
            table.removeFromIndexesAndClearMeta(entry);
        }
        else
        {
            journal.recordAmountMutation(tx, entry);
            entry.amount = left;
        }
        return new KeyAmount(key, take);
    }

    /* =================== 存档与容量配置 =================== */

    void initCapacityConfig(long capacity, int maxSize)
    {
        this.slotCapacity = capacity;
        this.slotMaxSize = maxSize;
    }

    public CompoundTag serializeNBT(HolderLookup.Provider provider)
    {
        return nbt.serialize(this, table, provider);
    }

    public void deserializeNBT(HolderLookup.Provider provider, CompoundTag tag)
    {
        if (journal.hasUncommittedChanges())
        {
            throw new IllegalStateException("Cannot deserialize storage while it has uncommitted transactional mutations");
        }
        journal.resetDirty();
        nbt.deserialize(this, table, provider, tag);
        onChange();
    }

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
}
