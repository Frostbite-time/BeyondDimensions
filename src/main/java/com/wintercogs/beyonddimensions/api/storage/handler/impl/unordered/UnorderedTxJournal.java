package com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered;

import com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered.AbstractUnorderedStackHandler.UiTimestampPolicy;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered.UnorderedStorageTable.Entry;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.TxContext;
import com.wintercogs.beyonddimensions.api.storage.tx.TxParticipant;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * 无序存储的事务回滚日志与根提交协调器：
 * 热路径通过平坦数组记录存量条目数量变动，冷路径通过完整记录栈支持新增、移除与清空撤销。
 */
final class UnorderedTxJournal implements TxParticipant
{
    private static final byte UNDO_AMOUNT = 0;
    private static final byte UNDO_FULL = 1;

    private record FullUndo(
            Entry entry,
            boolean prevExisted,
            long prevAmount,
            int prevSlotPos,
            int prevBucketPos,
            @Nullable Entry prevFuzzyPrev,
            long prevCreationTime,
            long prevLastModifiedTime,
            @Nullable Tag prevLoadedTag,
            @Nullable CompoundTag prevEncodedTag,
            int prevEncodedGeneration
    )
    {
    }

    private record PendingDelta(IStackKey<?> key, boolean insert, long changedAmount, long newAmount)
    {
    }

    private final AbstractUnorderedStackHandler owner;
    private final UnorderedStorageTable table;
    private final StorageEventBus events;

    private Entry[] undoEntries = new Entry[16];
    private byte[] undoKinds = new byte[16];
    private long[] undoPrevAmounts = new long[16];
    private int undoSize = 0;
    private final ArrayList<FullUndo> fullUndos = new ArrayList<>();

    private final ArrayList<Entry> dirtyEntries = new ArrayList<>();
    private int currentTxEpoch = 1;
    // 记录首次整表结构变更（如 clearStorage）时的 undo 位置；回滚越过该点即清除，否则根提交退化为全量 onChange()
    private int structuralChangeUndoIndex = -1;

    UnorderedTxJournal(AbstractUnorderedStackHandler owner, UnorderedStorageTable table, StorageEventBus events)
    {
        this.owner = owner;
        this.table = table;
        this.events = events;
    }

    boolean hasUncommittedChanges()
    {
        return undoSize > 0 || structuralChangeUndoIndex >= 0;
    }

    void resetDirty()
    {
        dirtyEntries.clear();
    }

    void enlistForStructuralChange(@NotNull TxContext tx)
    {
        tx.enlist(this);
        if (structuralChangeUndoIndex < 0)
        {
            structuralChangeUndoIndex = undoSize;
        }
    }

    /**
     * 存量条目的纯数量改动记录（不涉及索引增删）。
     */
    void recordAmountMutation(@NotNull TxContext tx, @NotNull Entry entry)
    {
        tx.enlist(this);
        markBaseline(entry);
        ensureUndoCapacity(undoSize + 1);
        undoEntries[undoSize] = entry;
        undoKinds[undoSize] = UNDO_AMOUNT;
        undoPrevAmounts[undoSize] = entry.amount;
        undoSize++;
    }

    /**
     * 涉及新增、移除或清空的结构改动记录。
     */
    void recordFullMutation(@NotNull TxContext tx, @NotNull Entry entry)
    {
        tx.enlist(this);
        markBaseline(entry);
        ensureUndoCapacity(undoSize + 1);
        undoEntries[undoSize] = entry;
        undoKinds[undoSize] = UNDO_FULL;
        undoSize++;
        fullUndos.add(new FullUndo(
                entry,
                entry.isIndexed(),
                entry.amount,
                entry.slotPos,
                entry.bucketPos,
                entry.fuzzyPrev,
                entry.creationTime,
                entry.lastModifiedTime,
                entry.loadedTag,
                entry.encodedTag,
                entry.encodedGeneration
        ));
    }

    @Override
    public int savepoint()
    {
        return undoSize;
    }

    @Override
    public void rollback(int mark)
    {
        for (int i = undoSize - 1; i >= mark; i--)
        {
            Entry entry = undoEntries[i];
            undoEntries[i] = null;
            if (undoKinds[i] == UNDO_AMOUNT)
            {
                entry.amount = undoPrevAmounts[i];
            }
            else
            {
                restoreFromFullUndo(fullUndos.remove(fullUndos.size() - 1));
            }
        }
        undoSize = mark;
        if (structuralChangeUndoIndex >= mark)
        {
            structuralChangeUndoIndex = -1;
        }
        if (mark == 0)
        {
            purgeTombstonesAndResetDirty();
        }
    }

    @Override
    public void commitRoot()
    {
        boolean structural = structuralChangeUndoIndex >= 0;
        structuralChangeUndoIndex = -1;
        clearUndoLog();

        final boolean autoTime = (owner.getUiTimestampPolicy() == UiTimestampPolicy.AUTO);
        long commitTime = -1L;

        if (structural)
        {
            if (autoTime)
            {
                for (int i = 0; i < dirtyEntries.size(); i++)
                {
                    Entry entry = dirtyEntries.get(i);
                    if (entry.isIndexed())
                    {
                        if (commitTime < 0L) commitTime = owner.nowMillis();
                        if (entry.creationTime < 0L) entry.creationTime = commitTime;
                        entry.lastModifiedTime = commitTime;
                    }
                }
            }
            purgeTombstonesAndResetDirty();
            owner.onChange();
            return;
        }

        int dirtyCount = dirtyEntries.size();
        if (dirtyCount == 0)
        {
            return;
        }

        // 高频快路径：单键根提交（避免分配 PendingDelta 列表与记录对象）
        if (dirtyCount == 1)
        {
            Entry entry = dirtyEntries.get(0);
            dirtyEntries.clear();
            advanceTxEpoch();

            boolean nowExisted = entry.isIndexed();
            long nowAmount = nowExisted ? entry.amount : 0L;
            if (!nowExisted)
            {
                table.removeEntry(entry.key);
            }

            boolean amountChanged = nowAmount != entry.baseAmount;
            boolean presenceChanged = nowExisted != entry.baseExisted;

            // 同一事务内先取尽（时间戳被清为 -1）再放回时，恢复事务前的时间戳基线
            if (nowExisted && entry.baseExisted)
            {
                if (entry.creationTime < 0L) entry.creationTime = entry.baseCreationTime;
                if (entry.lastModifiedTime < 0L) entry.lastModifiedTime = entry.baseLastModifiedTime;
            }

            if (autoTime && nowExisted && (amountChanged || presenceChanged))
            {
                long now = owner.nowMillis();
                if (!entry.baseExisted && entry.creationTime < 0L)
                {
                    entry.creationTime = now;
                }
                entry.lastModifiedTime = now;
            }

            if (!amountChanged && !presenceChanged)
            {
                return;
            }

            if (amountChanged)
            {
                long diff = Math.abs(nowAmount - entry.baseAmount);
                boolean inserted = nowAmount > entry.baseAmount;
                // 抑制 anyListeners 但保留 owner.onChange() 覆写逻辑（如标记存档脏位），随后仅派发增量事件
                events.beginSuppressAny();
                try
                {
                    owner.onChange();
                }
                finally
                {
                    events.endSuppressAny();
                }
                if (events.hasDeltaListeners())
                {
                    owner.fireDelta(entry.key, inserted, diff, nowAmount);
                }
            }
            else
            {
                owner.onChange();
            }
            return;
        }

        final boolean collectDeltas = events.hasDeltaListeners();
        boolean anyChange = false;
        boolean hasAmountChange = false;
        ArrayList<PendingDelta> deltas = null;

        for (int i = 0; i < dirtyCount; i++)
        {
            Entry entry = dirtyEntries.get(i);
            boolean nowExisted = entry.isIndexed();
            long nowAmount = nowExisted ? entry.amount : 0L;

            if (!nowExisted)
            {
                table.removeEntry(entry.key);
            }

            boolean amountChanged = nowAmount != entry.baseAmount;
            boolean presenceChanged = nowExisted != entry.baseExisted;

            if (amountChanged)
            {
                anyChange = true;
                hasAmountChange = true;
                if (collectDeltas)
                {
                    if (deltas == null) deltas = new ArrayList<>();
                    long diff = Math.abs(nowAmount - entry.baseAmount);
                    deltas.add(new PendingDelta(entry.key, nowAmount > entry.baseAmount, diff, nowAmount));
                }
            }
            else if (presenceChanged)
            {
                anyChange = true;
            }

            // 同一事务内先取尽（时间戳被清为 -1）再放回时，恢复事务前的时间戳基线
            if (nowExisted && entry.baseExisted)
            {
                if (entry.creationTime < 0L) entry.creationTime = entry.baseCreationTime;
                if (entry.lastModifiedTime < 0L) entry.lastModifiedTime = entry.baseLastModifiedTime;
            }

            if (autoTime && nowExisted && (amountChanged || presenceChanged))
            {
                if (commitTime < 0L) commitTime = owner.nowMillis();
                if (!entry.baseExisted && entry.creationTime < 0L)
                {
                    entry.creationTime = commitTime;
                }
                entry.lastModifiedTime = commitTime;
            }
        }
        dirtyEntries.clear();
        advanceTxEpoch();

        if (!anyChange)
        {
            return;
        }

        if (hasAmountChange)
        {
            events.beginSuppressAny();
            try
            {
                owner.onChange();
            }
            finally
            {
                events.endSuppressAny();
            }
            if (deltas != null)
            {
                for (int i = 0; i < deltas.size(); i++)
                {
                    PendingDelta d = deltas.get(i);
                    owner.fireDelta(d.key(), d.insert(), d.changedAmount(), d.newAmount());
                }
            }
        }
        else
        {
            owner.onChange();
        }
    }

    private void markBaseline(Entry entry)
    {
        if (entry.txEpoch != currentTxEpoch)
        {
            entry.txEpoch = currentTxEpoch;
            entry.baseExisted = entry.isIndexed();
            entry.baseAmount = entry.baseExisted ? entry.amount : 0L;
            entry.baseCreationTime = entry.baseExisted ? entry.creationTime : -1L;
            entry.baseLastModifiedTime = entry.baseExisted ? entry.lastModifiedTime : -1L;
            dirtyEntries.add(entry);
        }
    }

    private void ensureUndoCapacity(int needed)
    {
        if (needed <= undoEntries.length) return;
        int nextCap = Math.max(needed, undoEntries.length << 1);
        undoEntries = Arrays.copyOf(undoEntries, nextCap);
        undoKinds = Arrays.copyOf(undoKinds, nextCap);
        undoPrevAmounts = Arrays.copyOf(undoPrevAmounts, nextCap);
    }

    private void clearUndoLog()
    {
        for (int i = 0; i < undoSize; i++)
        {
            undoEntries[i] = null;
        }
        undoSize = 0;
        fullUndos.clear();
    }

    private void purgeTombstonesAndResetDirty()
    {
        for (int i = 0; i < dirtyEntries.size(); i++)
        {
            Entry entry = dirtyEntries.get(i);
            if (!entry.isIndexed())
            {
                table.removeEntry(entry.key);
            }
        }
        dirtyEntries.clear();
        advanceTxEpoch();
    }

    private void advanceTxEpoch()
    {
        if (++currentTxEpoch == 0)
        {
            for (int i = 0; i < table.slotIndex.size(); i++)
            {
                table.slotIndex.get(i).txEpoch = 0;
            }
            currentTxEpoch = 1;
        }
    }

    private void restoreFromFullUndo(FullUndo undo)
    {
        Entry entry = undo.entry();
        if (undo.prevExisted())
        {
            entry.amount = undo.prevAmount();
            table.restoreToIndexes(entry, undo.prevSlotPos(), undo.prevBucketPos(), undo.prevFuzzyPrev());
        }
        else
        {
            table.removeFromIndexes(entry);
            entry.amount = 0L;
            entry.outStack = null;
        }
        entry.creationTime = undo.prevCreationTime();
        entry.lastModifiedTime = undo.prevLastModifiedTime();
        entry.loadedTag = undo.prevLoadedTag();
        entry.encodedTag = undo.prevEncodedTag();
        entry.encodedGeneration = undo.prevEncodedGeneration();
    }
}
