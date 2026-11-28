package com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered;

import com.google.common.collect.HashMultimap;
import com.google.common.collect.Multimap;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered.AbstractUnorderedStackHandler.TypeBucket;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * 无序存储的底层单表条目与全部二级索引（槽位表、类型桶、模糊分组索引、标签索引、时间戳视图）。
 */
final class UnorderedStorageTable
{
    /**
     * 主表条目：{@code slotPos >= 0} 表示当前在二级索引中存活；
     * 活跃事务内被移除的条目会暂留于主表作为墓碑（{@code slotPos == -1}），直至根提交或根回滚清理。
     */
    static final class Entry
    {
        final IStackKey<?> key;
        long amount;
        int slotPos = -1;
        int bucketPos = -1;
        @Nullable Entry fuzzyPrev;
        @Nullable Entry fuzzyNext;
        long creationTime = -1L;
        long lastModifiedTime = -1L;
        @Nullable Object outStack;
        @Nullable CompoundTag encodedTag;
        int encodedGeneration;
        @Nullable Tag loadedTag;

        // 当前根事务首次修改前的基线，配合 currentTxEpoch 实现 O(1) 脏集登记
        int txEpoch;
        boolean baseExisted;
        long baseAmount;
        long baseCreationTime;
        long baseLastModifiedTime;

        Entry(IStackKey<?> key)
        {
            this.key = key;
        }

        boolean isIndexed()
        {
            return slotPos >= 0;
        }

        @Nullable Object getOrCreateOutStack()
        {
            Object out = this.outStack;
            if (out == null)
            {
                out = this.key.copyStack();
                this.outStack = out;
            }
            return out;
        }
    }

    private record FuzzyGroup(ResourceLocation type, Object group)
    {
        static FuzzyGroup of(IStackKey<?> key)
        {
            return new FuzzyGroup(key.getTypeId(), key.fuzzyGroup());
        }
    }

    /**
     * 侵入式双向链表（复用 {@link Entry#fuzzyPrev}/{@link Entry#fuzzyNext}）：
     * 支持 O(1) 摘链与按前驱节点精确插回，避免批量清空与回滚时退化为 O(V²)。
     */
    private static final class FuzzyList
    {
        @Nullable Entry head;
        @Nullable Entry tail;
        int size;

        void addLast(Entry e)
        {
            e.fuzzyPrev = tail;
            e.fuzzyNext = null;
            if (tail != null) tail.fuzzyNext = e;
            else head = e;
            tail = e;
            size++;
        }

        void insertAfter(Entry e, @Nullable Entry prev)
        {
            if (prev == null)
            {
                e.fuzzyPrev = null;
                e.fuzzyNext = head;
                if (head != null) head.fuzzyPrev = e;
                else tail = e;
                head = e;
            }
            else
            {
                Entry next = prev.fuzzyNext;
                e.fuzzyPrev = prev;
                e.fuzzyNext = next;
                prev.fuzzyNext = e;
                if (next != null) next.fuzzyPrev = e;
                else tail = e;
            }
            size++;
        }

        void remove(Entry e)
        {
            Entry p = e.fuzzyPrev;
            Entry n = e.fuzzyNext;
            if (p != null) p.fuzzyNext = n;
            else head = n;
            if (n != null) n.fuzzyPrev = p;
            else tail = p;
            e.fuzzyPrev = null;
            e.fuzzyNext = null;
            size--;
        }

        boolean isEmpty()
        {
            return size == 0;
        }
    }

    private static volatile int globalTagGeneration;

    final Object2ObjectOpenHashMap<IStackKey<?>, Entry> entries = new Object2ObjectOpenHashMap<>();
    final ArrayList<Entry> slotIndex = new ArrayList<>();
    final Object2ObjectOpenHashMap<ResourceLocation, TypeBucket> typeBuckets = new Object2ObjectOpenHashMap<>();
    final Multimap<TagKey<?>, IStackKey<?>> tag2stackMap = HashMultimap.create();
    private final Object2ObjectOpenHashMap<FuzzyGroup, FuzzyList> fuzzyIndex = new Object2ObjectOpenHashMap<>();
    private int tagIndexGeneration = -1;

    private final List<KeyAmount> entriesView = Collections.unmodifiableList(new AbstractList<>()
    {
        @Override
        public KeyAmount get(int index)
        {
            Entry entry = slotIndex.get(index);
            return new KeyAmount(entry.key, entry.amount);
        }

        @Override
        public int size()
        {
            return slotIndex.size();
        }
    });

    private final Map<IStackKey<?>, Long> creationTimeView = new TimestampMapView(true);
    private final Map<IStackKey<?>, Long> lastModifiedTimeView = new TimestampMapView(false);

    static void invalidateAllTagIndexes()
    {
        globalTagGeneration++;
    }

    List<KeyAmount> entriesView()
    {
        return entriesView;
    }

    Map<IStackKey<?>, Long> creationTimeView()
    {
        return creationTimeView;
    }

    Map<IStackKey<?>, Long> lastModifiedTimeView()
    {
        return lastModifiedTimeView;
    }

    int slotCount()
    {
        return slotIndex.size();
    }

    boolean isEmpty()
    {
        return slotIndex.isEmpty();
    }

    @Nullable Entry getRaw(IStackKey<?> key)
    {
        return entries.get(key);
    }

    @Nullable Entry getIndexed(@Nullable IStackKey<?> key)
    {
        if (key == null) return null;
        Entry entry = entries.get(key);
        return (entry != null && entry.isIndexed()) ? entry : null;
    }

    Entry getOrCreate(IStackKey<?> key)
    {
        Entry entry = entries.get(key);
        if (entry == null)
        {
            entry = new Entry(key);
            entries.put(key, entry);
        }
        return entry;
    }

    void removeEntry(IStackKey<?> key)
    {
        entries.remove(key);
    }

    Entry getBySlot(int slot)
    {
        return slotIndex.get(slot);
    }

    List<IStackKey<?>> snapshotKeys()
    {
        ArrayList<IStackKey<?>> keys = new ArrayList<>(slotIndex.size());
        for (int i = 0; i < slotIndex.size(); i++)
        {
            keys.add(slotIndex.get(i).key);
        }
        return keys;
    }

    void addToIndexes(Entry entry)
    {
        if (entry.isIndexed()) return;
        IStackKey<?> key = entry.key;

        entry.slotPos = slotIndex.size();
        slotIndex.add(entry);
        bucketOf(key.getTypeId()).add(entry);

        FuzzyGroup groupKey = FuzzyGroup.of(key);
        FuzzyList list = fuzzyIndex.get(groupKey);
        if (list == null)
        {
            list = new FuzzyList();
            fuzzyIndex.put(groupKey, list);
        }
        list.addLast(entry);

        if (tagIndexGeneration == globalTagGeneration)
        {
            key.getTags().forEach(tag -> tag2stackMap.put(tag, key));
        }
    }

    /**
     * 回滚专用：配合 LIFO 逆序撤销，在 O(1) 内逆转槽位表与类型桶的换尾删除，并按原前驱节点插回模糊链表。
     */
    void restoreToIndexes(Entry entry, int prevSlotPos, int prevBucketPos, @Nullable Entry prevFuzzyPrev)
    {
        if (entry.isIndexed()) return;
        IStackKey<?> key = entry.key;

        int size = slotIndex.size();
        if (prevSlotPos < 0 || prevSlotPos >= size)
        {
            entry.slotPos = size;
            slotIndex.add(entry);
        }
        else
        {
            Entry displaced = slotIndex.get(prevSlotPos);
            displaced.slotPos = size;
            slotIndex.add(displaced);
            entry.slotPos = prevSlotPos;
            slotIndex.set(prevSlotPos, entry);
        }

        bucketOf(key.getTypeId()).restoreAt(entry, prevBucketPos);

        FuzzyGroup groupKey = FuzzyGroup.of(key);
        FuzzyList list = fuzzyIndex.get(groupKey);
        if (list == null)
        {
            list = new FuzzyList();
            fuzzyIndex.put(groupKey, list);
        }
        list.insertAfter(entry, prevFuzzyPrev);

        if (tagIndexGeneration == globalTagGeneration)
        {
            key.getTags().forEach(tag -> tag2stackMap.put(tag, key));
        }
    }

    void removeFromIndexes(Entry entry)
    {
        int pos = entry.slotPos;
        if (pos < 0) return;
        entry.slotPos = -1;
        int last = slotIndex.size() - 1;
        if (pos != last)
        {
            Entry tail = slotIndex.get(last);
            slotIndex.set(pos, tail);
            tail.slotPos = pos;
        }
        slotIndex.remove(last);

        IStackKey<?> key = entry.key;
        TypeBucket bucket = typeBuckets.get(key.getTypeId());
        if (bucket != null)
        {
            bucket.remove(entry);
        }
        FuzzyGroup groupKey = FuzzyGroup.of(key);
        FuzzyList list = fuzzyIndex.get(groupKey);
        if (list != null)
        {
            list.remove(entry);
            if (list.isEmpty()) fuzzyIndex.remove(groupKey);
        }
        if (tagIndexGeneration == globalTagGeneration)
        {
            key.getTags().forEach(tag -> tag2stackMap.remove(tag, key));
        }
    }

    void removeFromIndexesAndClearMeta(Entry entry)
    {
        removeFromIndexes(entry);
        clearEntryState(entry);
    }

    static void clearEntryState(Entry entry)
    {
        entry.slotPos = -1;
        entry.bucketPos = -1;
        entry.fuzzyPrev = null;
        entry.fuzzyNext = null;
        entry.amount = 0L;
        entry.outStack = null;
        entry.encodedTag = null;
        entry.encodedGeneration = 0;
        entry.loadedTag = null;
        entry.creationTime = -1L;
        entry.lastModifiedTime = -1L;
    }

    /**
     * 仅清空二级索引，保留主表中的条目以便活跃事务回滚或根提交清理墓碑。
     */
    void clearIndexesOnly()
    {
        slotIndex.clear();
        typeBuckets.clear();
        tag2stackMap.clear();
        tagIndexGeneration = -1;
        fuzzyIndex.clear();
    }

    void resetAll()
    {
        entries.clear();
        clearIndexesOnly();
    }

    TypeBucket bucketOf(ResourceLocation type)
    {
        TypeBucket bucket = typeBuckets.get(type);
        if (bucket == null)
        {
            bucket = new TypeBucket();
            typeBuckets.put(type, bucket);
        }
        return bucket;
    }

    @Nullable TypeBucket getBucketRaw(ResourceLocation type)
    {
        return typeBuckets.get(type);
    }

    Optional<TypeBucket> getBucket(ResourceLocation type)
    {
        return Optional.ofNullable(typeBuckets.get(type));
    }

    @Nullable IStackKey<?> mostAbundantVariant(IStackKey<?> key)
    {
        FuzzyList variants = fuzzyIndex.get(FuzzyGroup.of(key));
        if (variants == null) return null;
        IStackKey<?> best = null;
        long most = 0L;
        for (Entry variant = variants.head; variant != null; variant = variant.fuzzyNext)
        {
            long amount = variant.amount;
            if (amount > most && variant.key.isSame(key))
            {
                most = amount;
                best = variant.key;
            }
        }
        return best;
    }

    List<KeyAmount> getFuzzyMatches(IStackKey<?> key)
    {
        if (key == null) return List.of();
        FuzzyList variants = fuzzyIndex.get(FuzzyGroup.of(key));
        if (variants == null) return List.of();
        List<KeyAmount> out = new ArrayList<>(variants.size);
        for (Entry variant = variants.head; variant != null; variant = variant.fuzzyNext)
        {
            if (variant.amount > 0L && variant.key.isSame(key))
            {
                out.add(new KeyAmount(variant.key, variant.amount));
            }
        }
        return out;
    }

    Multimap<TagKey<?>, IStackKey<?>> tagIndex()
    {
        if (tagIndexGeneration != globalTagGeneration)
        {
            tag2stackMap.clear();
            for (int i = 0; i < slotIndex.size(); i++)
            {
                IStackKey<?> key = slotIndex.get(i).key;
                key.getTags().forEach(tag -> tag2stackMap.put(tag, key));
            }
            tagIndexGeneration = globalTagGeneration;
        }
        return tag2stackMap;
    }

    private final class TimestampMapView extends AbstractMap<IStackKey<?>, Long>
    {
        private final boolean creation;

        TimestampMapView(boolean creation)
        {
            this.creation = creation;
        }

        private long readTime(UnorderedStorageTable.Entry entry)
        {
            return creation ? entry.creationTime : entry.lastModifiedTime;
        }

        private void writeTime(UnorderedStorageTable.Entry entry, long time)
        {
            if (creation) entry.creationTime = time;
            else entry.lastModifiedTime = time;
        }

        @Override
        public Long get(Object key)
        {
            if (!(key instanceof IStackKey<?> stackKey)) return null;
            UnorderedStorageTable.Entry entry = getIndexed(stackKey);
            if (entry == null) return null;
            long t = readTime(entry);
            return t >= 0L ? t : null;
        }

        @Override
        public boolean containsKey(Object key)
        {
            return get(key) != null;
        }

        @Override
        public Long put(IStackKey<?> key, Long value)
        {
            if (key == null || value == null) return null;
            UnorderedStorageTable.Entry entry = getIndexed(key);
            if (entry == null) return null;
            long prev = readTime(entry);
            writeTime(entry, value);
            return prev >= 0L ? prev : null;
        }

        @Override
        public Long remove(Object key)
        {
            if (!(key instanceof IStackKey<?> stackKey)) return null;
            UnorderedStorageTable.Entry entry = getIndexed(stackKey);
            if (entry == null) return null;
            long prev = readTime(entry);
            writeTime(entry, -1L);
            return prev >= 0L ? prev : null;
        }

        @Override
        public @NotNull Set<Map.Entry<IStackKey<?>, Long>> entrySet()
        {
            return new AbstractSet<>()
            {
                @Override
                public @NotNull Iterator<Map.Entry<IStackKey<?>, Long>> iterator()
                {
                    List<Map.Entry<IStackKey<?>, Long>> snapshot = new ArrayList<>(slotIndex.size());
                    for (int i = 0; i < slotIndex.size(); i++)
                    {
                        UnorderedStorageTable.Entry e = slotIndex.get(i);
                        long t = readTime(e);
                        if (t >= 0L)
                        {
                            snapshot.add(Map.entry(e.key, t));
                        }
                    }
                    return snapshot.iterator();
                }

                @Override
                public int size()
                {
                    int count = 0;
                    for (int i = 0; i < slotIndex.size(); i++)
                    {
                        if (readTime(slotIndex.get(i)) >= 0L) count++;
                    }
                    return count;
                }
            };
        }
    }
}
