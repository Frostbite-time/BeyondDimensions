package com.wintercogs.beyonddimensions.api.storage.handler.impl.ordered;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.wintercogs.beyonddimensions.api.storage.handler.IStackHandler;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.TxContext;
import com.wintercogs.beyonddimensions.api.storage.tx.TxParticipant;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 有序、固定槽位的堆叠容器实现（箱子类）：允许同一 Key 占用多个槽位，支持槽位级事务回滚并在根提交时触发 {@link #onChange()}。
 */
public class StackHandler implements IStackHandler
{
    public static final MapCodec<StackHandler> TYPE_CODEC = StackHandlerCodec.TYPE_CODEC;
    public static final Codec<StackHandler> CODEC = StackHandlerCodec.CODEC;

    /**
     * 基于原始类型数组的 O(1) 换尾槽位桶。
     */
    public static final class SlotBucket
    {
        final IntArrayList slots = new IntArrayList();
        final Int2IntOpenHashMap pos = new Int2IntOpenHashMap();

        SlotBucket()
        {
            pos.defaultReturnValue(-1);
        }

        void add(int slot)
        {
            if (pos.containsKey(slot)) return;
            int i = slots.size();
            slots.add(slot);
            pos.put(slot, i);
        }

        int positionOf(int slot)
        {
            return pos.get(slot);
        }

        /**
         * 逆转 {@link #remove(int)} 的换尾操作，在 LIFO 回滚时恢复槽位在桶中的原序。
         */
        void restoreAt(int slot, int p)
        {
            if (pos.containsKey(slot)) return;
            int size = slots.size();
            if (p < 0 || p >= size)
            {
                slots.add(slot);
                pos.put(slot, size);
                return;
            }
            int displaced = slots.getInt(p);
            slots.add(displaced);
            pos.put(displaced, size);
            slots.set(p, slot);
            pos.put(slot, p);
        }

        void remove(int slot)
        {
            int p = pos.remove(slot);
            if (p < 0) return;
            int last = slots.size() - 1;
            if (p != last)
            {
                int tail = slots.getInt(last);
                slots.set(p, tail);
                pos.put(tail, p);
            }
            slots.removeInt(last);
        }

        public int size()
        {
            return slots.size();
        }

        public int get(int i)
        {
            return slots.getInt(i);
        }

        public int[] toIntArray()
        {
            return slots.toIntArray();
        }

        public List<Integer> snapshot()
        {
            return new ArrayList<>(slots);
        }
    }

    private final OrderedSlotTable table;
    private final OrderedTxJournal journal;

    public StackHandler(int size)
    {
        this.table = new OrderedSlotTable(size);
        this.journal = new OrderedTxJournal(this, table);
    }

    public StackHandler(List<KeyAmount> stacks)
    {
        this(stacks.size());
        for (int i = 0; i < table.size; i++)
        {
            KeyAmount ka = stacks.get(i);
            if (ka != null)
            {
                table.replaceSlot(i, ka.key(), ka.amount());
            }
        }
    }

    protected final TxParticipant getTxParticipant()
    {
        return journal;
    }

    List<KeyAmount> snapshotSlots()
    {
        ArrayList<KeyAmount> list = new ArrayList<>(table.size);
        for (int i = 0; i < table.size; i++)
        {
            list.add(new KeyAmount(table.keys[i], table.amounts[i]));
        }
        return list;
    }

    /* ================= 查询与视图 ================= */

    @Override
    public List<KeyAmount> getStorage()
    {
        return table.entriesView();
    }

    @Override
    public void onChange()
    {
    }

    @Override
    public int getSlots()
    {
        return table.size;
    }

    @Override
    public boolean isEmpty()
    {
        return table.isEmpty();
    }

    @Override
    public long getSlotCapacity(int slot)
    {
        return Long.MAX_VALUE;
    }

    @Override
    public boolean isStackValid(int slot, IStackKey<?> key)
    {
        return key != null;
    }

    public @NotNull IStackKey<?> getKeyBySlot(int slot)
    {
        return table.getKey(slot);
    }

    public long getAmountBySlot(int slot)
    {
        return table.getAmount(slot);
    }

    @Override
    public @NotNull KeyAmount getStackBySlot(int slot)
    {
        if (slot < 0 || slot >= table.size) return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        IStackKey<?> k = table.keys[slot];
        return new KeyAmount(k, (k == EmptyStackKey.INSTANCE) ? 0L : table.amounts[slot]);
    }

    @Override
    public @NotNull KeyAmount getStackByKey(IStackKey<?> key)
    {
        if (key == null || key == EmptyStackKey.INSTANCE) return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        SlotBucket b = table.getBucketRaw(key);
        if (b == null || b.size() == 0) return new KeyAmount(key, 0L);
        return new KeyAmount(key, table.amounts[b.get(0)]);
    }

    @Override
    public boolean hasStack(IStackKey<?> key)
    {
        if (key == null || key == EmptyStackKey.INSTANCE) return false;
        SlotBucket b = table.getBucketRaw(key);
        return b != null && b.size() > 0;
    }

    public Optional<SlotBucket> getBucket(ResourceLocation typeId)
    {
        return table.getBucket(typeId);
    }

    public Optional<SlotBucket> getBucket(IStackKey<?> key)
    {
        return table.getBucket(key);
    }

    public @Nullable Object getOutStackByKey(IStackKey<?> key)
    {
        return table.getOutStackByKey(key);
    }

    /* ================= 事务式修改 ================= */

    @Override
    public void clearStorage(@NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        for (int i = 0; i < table.size; i++)
        {
            if (table.keys[i] != EmptyStackKey.INSTANCE || table.amounts[i] != 0L)
            {
                journal.recordSlotMutation(tx, i);
                table.clearSlot(i);
            }
        }
    }

    @Override
    public void setStackDirectly(int slot, IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        if (slot < 0 || slot >= table.size) return;

        IStackKey<?> normalizedKey = (key == null || key == EmptyStackKey.INSTANCE || amount <= 0L)
                ? EmptyStackKey.INSTANCE : key;
        long clamped = (normalizedKey == EmptyStackKey.INSTANCE) ? 0L : Math.max(0L, amount);

        if (Objects.equals(table.keys[slot], normalizedKey) && table.amounts[slot] == clamped)
        {
            return;
        }

        journal.recordSlotMutation(tx, slot);
        table.replaceSlot(slot, normalizedKey, clamped);
    }

    @Override
    public void setStackDirectly(int slot, IStackKey<?> key, long amount, boolean notify)
    {
        if (journal.hasUncommittedChanges())
        {
            throw new IllegalStateException("Cannot directly modify StackHandler while it has uncommitted transactional mutations");
        }
        if (slot < 0 || slot >= table.size) return;

        IStackKey<?> normalizedKey = (key == null || key == EmptyStackKey.INSTANCE || amount <= 0L)
                ? EmptyStackKey.INSTANCE : key;
        long clamped = (normalizedKey == EmptyStackKey.INSTANCE) ? 0L : Math.max(0L, amount);

        if (Objects.equals(table.keys[slot], normalizedKey) && table.amounts[slot] == clamped)
        {
            return;
        }

        table.replaceSlot(slot, normalizedKey, clamped);
        if (notify)
        {
            onChange();
        }
    }

    @Override
    public @NotNull KeyAmount insert(int slot, IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        if (key == null || key == EmptyStackKey.INSTANCE || amount <= 0L)
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        if (slot < 0 || slot >= table.size || !isStackValid(slot, key))
            return new KeyAmount(key, amount);

        IStackKey<?> curKey = table.keys[slot];
        long cap = Math.min(key.getVanillaMaxStackSize(), getSlotCapacity(slot));

        if (curKey == EmptyStackKey.INSTANCE)
        {
            long ins = Math.min(amount, cap);
            if (ins <= 0L) return new KeyAmount(key, amount);
            journal.recordSlotMutation(tx, slot);
            table.replaceSlot(slot, key, ins);
            return new KeyAmount(key, amount - ins);
        }

        if (!curKey.equals(key))
        {
            return new KeyAmount(key, amount);
        }

        long room = Math.max(0L, cap - table.amounts[slot]);
        long ins = Math.min(amount, room);
        if (ins <= 0L) return new KeyAmount(key, amount);

        journal.recordAmountMutation(tx, slot);
        table.setAmount(slot, table.amounts[slot] + ins);
        return new KeyAmount(key, amount - ins);
    }

    @Override
    public @NotNull KeyAmount insert(IStackKey<?> key, long amount, @NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        if (key == null || key == EmptyStackKey.INSTANCE || amount <= 0L)
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);

        long left = amount;
        long vanillaMax = key.getVanillaMaxStackSize();

        // 1) 合并到已有同 Key 槽位
        SlotBucket exact = table.getBucketRaw(key);
        if (exact != null && exact.size() > 0)
        {
            for (int i = 0; i < exact.size() && left > 0L; i++)
            {
                int slot = exact.get(i);
                long cap = Math.min(vanillaMax, getSlotCapacity(slot));
                long room = Math.max(0L, cap - table.amounts[slot]);
                if (room <= 0L) continue;
                long ins = Math.min(left, room);
                journal.recordAmountMutation(tx, slot);
                table.setAmount(slot, table.amounts[slot] + ins);
                left -= ins;
            }
        }

        // 2) 填充空槽位
        if (left > 0L)
        {
            SlotBucket eb = table.getBucketRaw(EmptyStackKey.INSTANCE);
            if (eb != null && eb.size() > 0)
            {
                for (int slot : eb.toIntArray())
                {
                    if (left <= 0L) break;
                    if (!isStackValid(slot, key)) continue;
                    long cap = Math.min(vanillaMax, getSlotCapacity(slot));
                    long ins = Math.min(left, cap);
                    if (ins > 0L)
                    {
                        journal.recordSlotMutation(tx, slot);
                        table.replaceSlot(slot, key, ins);
                        left -= ins;
                    }
                }
            }
        }

        return new KeyAmount(key, left);
    }

    @Override
    public @NotNull KeyAmount extract(int slot, long count, @NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        if (slot < 0 || slot >= table.size || count <= 0L) return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        IStackKey<?> k = table.keys[slot];
        if (k == EmptyStackKey.INSTANCE) return new KeyAmount(EmptyStackKey.INSTANCE, 0L);

        long have = table.amounts[slot];
        long take = Math.min(count, have);
        if (take <= 0L) return new KeyAmount(k, 0L);

        long left = have - take;
        if (left == 0L)
        {
            journal.recordSlotMutation(tx, slot);
            table.clearSlot(slot);
        }
        else
        {
            journal.recordAmountMutation(tx, slot);
            table.setAmount(slot, left);
        }
        return new KeyAmount(k, take);
    }

    @Override
    public @NotNull KeyAmount extract(IStackKey<?> key, long amount, boolean fuzzy, @NotNull TxContext tx)
    {
        Objects.requireNonNull(tx);
        IStackKey<?> realKey = (fuzzy && key != null) ? table.mostAbundantVariant(key) : key;
        if (realKey == null || realKey == EmptyStackKey.INSTANCE || amount <= 0L)
        {
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        }

        SlotBucket exact = table.getBucketRaw(realKey);
        if (exact == null || exact.size() == 0) return new KeyAmount(realKey, 0L);

        long need = amount;
        long taken = 0L;
        for (int slot : exact.toIntArray())
        {
            if (need <= 0L) break;
            long have = table.amounts[slot];
            if (have <= 0L) continue;
            long t = Math.min(need, have);

            long left = have - t;
            if (left == 0L)
            {
                journal.recordSlotMutation(tx, slot);
                table.clearSlot(slot);
            }
            else
            {
                journal.recordAmountMutation(tx, slot);
                table.setAmount(slot, left);
            }
            taken += t;
            need -= t;
        }
        return new KeyAmount(realKey, taken);
    }

    /* ================= 存档序列化 ================= */

    public CompoundTag serializeNBT(HolderLookup.Provider provider)
    {
        return StackHandlerCodec.serializeNBT(table, provider);
    }

    public void deserializeNBT(HolderLookup.Provider provider, CompoundTag tag)
    {
        if (journal.hasUncommittedChanges())
        {
            throw new IllegalStateException("Cannot deserialize StackHandler while it has uncommitted transactional mutations");
        }
        StackHandlerCodec.deserializeNBT(table, provider, tag);
        onChange();
    }
}
