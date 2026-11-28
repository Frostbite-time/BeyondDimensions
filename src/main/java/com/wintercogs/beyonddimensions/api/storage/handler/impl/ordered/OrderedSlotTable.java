package com.wintercogs.beyonddimensions.api.storage.handler.impl.ordered;

import com.wintercogs.beyonddimensions.api.storage.handler.impl.ordered.StackHandler.SlotBucket;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * 定长有序槽位表及其二级索引（类型桶、精确 Key 桶、空桶、懒加载输出缓存与原始读档标签）。
 */
final class OrderedSlotTable
{
    final int size;
    final IStackKey<?>[] keys;
    final long[] amounts;
    final Object2ObjectOpenHashMap<IStackKey<?>, Tag> loadedKeys = new Object2ObjectOpenHashMap<>();
    private final Object2ObjectOpenHashMap<IStackKey<?>, Object> key2stackMap = new Object2ObjectOpenHashMap<>();
    private final Object2ObjectOpenHashMap<ResourceLocation, SlotBucket> typeBuckets = new Object2ObjectOpenHashMap<>();
    private final Object2ObjectOpenHashMap<IStackKey<?>, SlotBucket> keyBuckets = new Object2ObjectOpenHashMap<>();

    private final List<KeyAmount> entriesView = Collections.unmodifiableList(new AbstractList<>()
    {
        @Override
        public KeyAmount get(int index)
        {
            if (index < 0 || index >= size) return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
            IStackKey<?> k = keys[index];
            long amt = (k == EmptyStackKey.INSTANCE) ? 0L : amounts[index];
            return new KeyAmount(k, amt);
        }

        @Override
        public int size()
        {
            return size;
        }
    });

    OrderedSlotTable(int size)
    {
        this.size = Math.max(0, size);
        this.keys = new IStackKey<?>[this.size];
        this.amounts = new long[this.size];
        resetAll();
    }

    List<KeyAmount> entriesView()
    {
        return entriesView;
    }

    @NotNull IStackKey<?> getKey(int slot)
    {
        if (slot < 0 || slot >= size) return EmptyStackKey.INSTANCE;
        return keys[slot];
    }

    long getAmount(int slot)
    {
        if (slot < 0 || slot >= size) return 0L;
        return keys[slot] == EmptyStackKey.INSTANCE ? 0L : amounts[slot];
    }

    boolean isEmpty()
    {
        SlotBucket eb = keyBuckets.get(EmptyStackKey.INSTANCE);
        return eb != null && eb.size() == size;
    }

    @Nullable SlotBucket getBucketRaw(ResourceLocation typeId)
    {
        return typeBuckets.get(typeId);
    }

    Optional<SlotBucket> getBucket(ResourceLocation typeId)
    {
        return Optional.ofNullable(typeBuckets.get(typeId));
    }

    @Nullable SlotBucket getBucketRaw(IStackKey<?> key)
    {
        return keyBuckets.get(key);
    }

    Optional<SlotBucket> getBucket(IStackKey<?> key)
    {
        return Optional.ofNullable(keyBuckets.get(key));
    }

    @Nullable Object getOutStackByKey(@Nullable IStackKey<?> key)
    {
        if (key == null || key == EmptyStackKey.INSTANCE) return null;
        Object cached = key2stackMap.get(key);
        if (cached == null)
        {
            SlotBucket kb = keyBuckets.get(key);
            if (kb != null && kb.size() > 0)
            {
                cached = key.copyStack();
                key2stackMap.put(key, cached);
            }
        }
        return cached;
    }

    /**
     * 仅更新非空槽位的正数数量（不改动任何桶索引）。
     */
    void setAmount(int slot, long newAmount)
    {
        amounts[slot] = newAmount;
    }

    /**
     * 清空指定槽位并更新全部桶索引与输出缓存。
     */
    void clearSlot(int slot)
    {
        replaceSlot(slot, EmptyStackKey.INSTANCE, 0L);
    }

    int getTypeBucketPos(int slot)
    {
        IStackKey<?> k = keys[slot];
        if (k == EmptyStackKey.INSTANCE) return -1;
        SlotBucket tb = typeBuckets.get(k.getTypeId());
        return tb == null ? -1 : tb.positionOf(slot);
    }

    int getKeyBucketPos(int slot)
    {
        SlotBucket kb = keyBuckets.get(keys[slot]);
        return kb == null ? -1 : kb.positionOf(slot);
    }

    /**
     * 回滚专用：按原始桶内位置恢复槽位，逆转删除时的 O(1) 换尾，保证各桶顺序与操作前完全一致。
     */
    void restoreSlot(int slot, IStackKey<?> prevKey, long prevAmount, int prevTypePos, int prevKeyPos)
    {
        if (slot < 0 || slot >= size) return;

        IStackKey<?> curKey = keys[slot];
        if (curKey == prevKey || (curKey != EmptyStackKey.INSTANCE && curKey.equals(prevKey)))
        {
            amounts[slot] = prevAmount;
            return;
        }

        detachFromBuckets(slot, curKey);

        keys[slot] = prevKey;
        amounts[slot] = prevAmount;

        if (prevKey == EmptyStackKey.INSTANCE)
        {
            bucketOf(EmptyStackKey.INSTANCE).restoreAt(slot, prevKeyPos);
        }
        else
        {
            bucketOf(prevKey.getTypeId()).restoreAt(slot, prevTypePos);
            bucketOf(prevKey).restoreAt(slot, prevKeyPos);
        }

        evictCacheIfAbsent(curKey);
    }

    /**
     * 替换指定槽位的 Key 与数量，统一维护类型桶、Key 桶、空桶与输出堆叠缓存。
     */
    void replaceSlot(int slot, @Nullable IStackKey<?> key, long amount)
    {
        if (slot < 0 || slot >= size) return;

        IStackKey<?> newKey = (key == null || key == EmptyStackKey.INSTANCE || amount <= 0L)
                ? EmptyStackKey.INSTANCE : key;
        long newAmount = (newKey == EmptyStackKey.INSTANCE) ? 0L : amount;

        IStackKey<?> oldKey = keys[slot];
        if (oldKey == newKey || (oldKey != EmptyStackKey.INSTANCE && oldKey.equals(newKey)))
        {
            amounts[slot] = newAmount;
            return;
        }

        detachFromBuckets(slot, oldKey);

        keys[slot] = newKey;
        amounts[slot] = newAmount;

        if (newKey == EmptyStackKey.INSTANCE)
        {
            bucketOf(EmptyStackKey.INSTANCE).add(slot);
        }
        else
        {
            bucketOf(newKey.getTypeId()).add(slot);
            bucketOf(newKey).add(slot);
        }

        evictCacheIfAbsent(oldKey);
    }

    void resetAll()
    {
        Arrays.fill(keys, EmptyStackKey.INSTANCE);
        Arrays.fill(amounts, 0L);
        typeBuckets.clear();
        keyBuckets.clear();
        key2stackMap.clear();
        SlotBucket eb = bucketOf(EmptyStackKey.INSTANCE);
        for (int i = 0; i < size; i++)
        {
            eb.add(i);
        }
    }

    @Nullable IStackKey<?> mostAbundantVariant(IStackKey<?> key)
    {
        IStackKey<?> best = null;
        long most = 0L;
        for (Map.Entry<IStackKey<?>, SlotBucket> entry : keyBuckets.entrySet())
        {
            IStackKey<?> variant = entry.getKey();
            if (variant == EmptyStackKey.INSTANCE || !variant.isSame(key)) continue;
            SlotBucket bucket = entry.getValue();
            long total = 0L;
            for (int i = 0; i < bucket.size(); i++)
            {
                long amt = amounts[bucket.get(i)];
                total = (Long.MAX_VALUE - total <= amt) ? Long.MAX_VALUE : total + amt;
            }
            if (total > most)
            {
                most = total;
                best = variant;
            }
        }
        return best;
    }

    private void detachFromBuckets(int slot, IStackKey<?> oldKey)
    {
        if (oldKey == EmptyStackKey.INSTANCE)
        {
            SlotBucket eb = keyBuckets.get(EmptyStackKey.INSTANCE);
            if (eb != null) eb.remove(slot);
            return;
        }
        SlotBucket tb = typeBuckets.get(oldKey.getTypeId());
        if (tb != null)
        {
            tb.remove(slot);
            if (tb.size() == 0) typeBuckets.remove(oldKey.getTypeId());
        }
        SlotBucket kb = keyBuckets.get(oldKey);
        if (kb != null)
        {
            kb.remove(slot);
            if (kb.size() == 0) keyBuckets.remove(oldKey);
        }
    }

    private void evictCacheIfAbsent(IStackKey<?> key)
    {
        if (key == null || key == EmptyStackKey.INSTANCE) return;
        SlotBucket kb = keyBuckets.get(key);
        if (kb == null || kb.size() == 0)
        {
            if (kb != null) keyBuckets.remove(key);
            key2stackMap.remove(key);
        }
    }

    private SlotBucket bucketOf(ResourceLocation typeId)
    {
        SlotBucket b = typeBuckets.get(typeId);
        if (b == null)
        {
            b = new SlotBucket();
            typeBuckets.put(typeId, b);
        }
        return b;
    }

    private SlotBucket bucketOf(IStackKey<?> key)
    {
        SlotBucket b = keyBuckets.get(key);
        if (b == null)
        {
            b = new SlotBucket();
            keyBuckets.put(key, b);
        }
        return b;
    }
}
