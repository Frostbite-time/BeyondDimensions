package com.wintercogs.beyonddimensions.api.storage.handler.impl.ordered;

import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.TxContext;
import com.wintercogs.beyonddimensions.api.storage.tx.TxParticipant;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.Objects;

/**
 * 有序定长槽位存储的事务日志：以原始数组维护每槽 Epoch 基线与平坦回滚记录。
 */
final class OrderedTxJournal implements TxParticipant
{
    private final StackHandler owner;
    private final OrderedSlotTable table;

    private final int[] slotTxEpoch;
    private final IStackKey<?>[] baseKeys;
    private final long[] baseAmounts;
    private int[] dirtySlots = new int[4];
    private int dirtySlotCount = 0;
    private int currentTxEpoch = 1;

    private int[] undoSlots = new int[8];
    private IStackKey<?>[] undoKeys = new IStackKey<?>[8];
    private long[] undoAmounts = new long[8];
    private int[] undoTypePos = new int[8];
    private int[] undoKeyPos = new int[8];
    private Tag[] undoLoadedTags = new Tag[8];
    private int undoSize = 0;

    OrderedTxJournal(StackHandler owner, OrderedSlotTable table)
    {
        this.owner = owner;
        this.table = table;
        this.slotTxEpoch = new int[table.size];
        this.baseKeys = new IStackKey<?>[table.size];
        this.baseAmounts = new long[table.size];
    }

    boolean hasUncommittedChanges()
    {
        return undoSize > 0;
    }

    /**
     * 仅改动存量槽位数量（不更换 Key、不触碰桶索引）的热路径记录。
     */
    void recordAmountMutation(@NotNull TxContext tx, int slot)
    {
        recordMutationInternal(tx, slot, false);
    }

    /**
     * 涉及更换或清空槽位 Key 的结构改动记录，额外保存桶内原始位置以供回滚精确还原。
     */
    void recordSlotMutation(@NotNull TxContext tx, int slot)
    {
        recordMutationInternal(tx, slot, true);
    }

    private void recordMutationInternal(@NotNull TxContext tx, int slot, boolean structural)
    {
        tx.enlist(this);
        IStackKey<?> prevKey = table.keys[slot];
        long prevAmt = table.amounts[slot];
        Tag prevLoaded = (!structural || prevKey == EmptyStackKey.INSTANCE || table.loadedKeys.isEmpty())
                ? null : table.loadedKeys.get(prevKey);

        if (slotTxEpoch[slot] != currentTxEpoch)
        {
            slotTxEpoch[slot] = currentTxEpoch;
            baseKeys[slot] = prevKey;
            baseAmounts[slot] = prevAmt;
            if (dirtySlotCount == dirtySlots.length)
            {
                dirtySlots = Arrays.copyOf(dirtySlots, dirtySlots.length << 1);
            }
            dirtySlots[dirtySlotCount++] = slot;
        }

        if (undoSize == undoSlots.length)
        {
            int nextCap = undoSlots.length << 1;
            undoSlots = Arrays.copyOf(undoSlots, nextCap);
            undoKeys = Arrays.copyOf(undoKeys, nextCap);
            undoAmounts = Arrays.copyOf(undoAmounts, nextCap);
            undoTypePos = Arrays.copyOf(undoTypePos, nextCap);
            undoKeyPos = Arrays.copyOf(undoKeyPos, nextCap);
            undoLoadedTags = Arrays.copyOf(undoLoadedTags, nextCap);
        }
        undoSlots[undoSize] = slot;
        undoKeys[undoSize] = prevKey;
        undoAmounts[undoSize] = prevAmt;
        if (structural)
        {
            undoTypePos[undoSize] = table.getTypeBucketPos(slot);
            undoKeyPos[undoSize] = table.getKeyBucketPos(slot);
        }
        else
        {
            undoTypePos[undoSize] = -1;
            undoKeyPos[undoSize] = -1;
        }
        undoLoadedTags[undoSize] = prevLoaded;
        undoSize++;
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
            int slot = undoSlots[i];
            IStackKey<?> prevKey = undoKeys[i];
            long prevAmt = undoAmounts[i];
            int prevTypePos = undoTypePos[i];
            int prevKeyPos = undoKeyPos[i];
            Tag prevLoaded = undoLoadedTags[i];
            undoKeys[i] = null;
            undoLoadedTags[i] = null;

            // 仅数量变化时直接写回；发生 Key 变更时按 LIFO 逆序还原各桶原始位置
            if (prevKey == table.keys[slot])
            {
                table.setAmount(slot, prevAmt);
            }
            else
            {
                table.restoreSlot(slot, prevKey, prevAmt, prevTypePos, prevKeyPos);
            }
            if (prevLoaded != null && prevKey != EmptyStackKey.INSTANCE)
            {
                table.loadedKeys.put(prevKey, prevLoaded);
            }
        }
        undoSize = mark;
        if (mark == 0)
        {
            resetDirtySlots();
        }
    }

    @Override
    public void commitRoot()
    {
        clearUndoLog();
        boolean changed = false;
        for (int i = 0; i < dirtySlotCount; i++)
        {
            int slot = dirtySlots[i];
            if (table.amounts[slot] != baseAmounts[slot] || !Objects.equals(table.keys[slot], baseKeys[slot]))
            {
                changed = true;
                break;
            }
        }
        resetDirtySlots();
        if (changed)
        {
            owner.onChange();
        }
    }

    private void clearUndoLog()
    {
        for (int i = 0; i < undoSize; i++)
        {
            undoKeys[i] = null;
            undoLoadedTags[i] = null;
        }
        undoSize = 0;
    }

    private void resetDirtySlots()
    {
        for (int i = 0; i < dirtySlotCount; i++)
        {
            baseKeys[dirtySlots[i]] = null;
        }
        dirtySlotCount = 0;
        if (++currentTxEpoch == 0)
        {
            Arrays.fill(slotTxEpoch, 0);
            currentTxEpoch = 1;
        }
    }
}
