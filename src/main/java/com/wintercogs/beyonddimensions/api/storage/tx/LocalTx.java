package com.wintercogs.beyonddimensions.api.storage.tx;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Objects;

/**
 * 基于线程本地平坦栈的默认 {@link Tx} 实现。
 * <p>
 * 事务句柄生命周期为四态：{@code OPEN -> COMMITTED / ABORTED -> RELEASED}。
 * 同深度池化帧仅在 {@link #close()} 标记 {@code STATE_RELEASED} 后才允许复用，
 * 避免已提交句柄在离开 {@code try-with-resources} 前与同深度新开事务共享实例。
 */
final class LocalTx implements Tx
{
    private static final int STATE_OPEN = 0;
    private static final int STATE_COMMITTED = 1;
    private static final int STATE_ABORTED = 2;
    private static final int STATE_RELEASED = 3;

    private static final ThreadLocal<TxStack> STACKS = ThreadLocal.withInitial(TxStack::new);

    private final TxStack stack;
    private @Nullable LocalTx parent;
    private final int depth;
    private int enlistedBase;
    private int effectBase;
    private int state = STATE_RELEASED;

    private LocalTx(TxStack stack, @Nullable LocalTx parent, int depth)
    {
        this.stack = stack;
        this.parent = parent;
        this.depth = depth;
    }

    private void resetForOpen(@Nullable LocalTx parent)
    {
        this.parent = parent;
        this.enlistedBase = stack.enlistedSize;
        this.effectBase = stack.effectSize;
        this.state = STATE_OPEN;
    }

    static @NotNull Tx openRoot()
    {
        TxStack stack = STACKS.get();
        if (stack.top != null)
        {
            throw new IllegalStateException("Cannot open a root transaction while another transaction is active at depth " + stack.top.depth);
        }
        return stack.push(null);
    }

    static @NotNull Tx openOrNested()
    {
        TxStack stack = STACKS.get();
        return stack.top == null ? stack.push(null) : stack.top.openNested();
    }

    static @Nullable TxContext current()
    {
        return STACKS.get().top;
    }

    @Override
    public int depth()
    {
        return depth;
    }

    @Override
    public @NotNull Tx openNested()
    {
        ensureTopOpen();
        return stack.push(this);
    }

    @Override
    public void enlist(@NotNull TxParticipant participant)
    {
        Objects.requireNonNull(participant);
        ensureTopOpen();
        stack.enlistInCurrent(this, participant);
    }

    @Override
    public void deferEffect(@NotNull Runnable effect)
    {
        Objects.requireNonNull(effect);
        ensureTopOpen();
        stack.addEffect(effect);
    }

    @Override
    public boolean isOpen()
    {
        return state == STATE_OPEN;
    }

    @Override
    public void commit()
    {
        ensureTopOpen();
        state = STATE_COMMITTED;
        stack.top = parent;

        if (parent != null)
        {
            stack.mergeCommittedChild(parent, this);
            return;
        }

        int pCount = stack.enlistedSize;
        int eCount = stack.effectSize;

        if (pCount == 0 && eCount == 0)
        {
            return;
        }
        if (pCount == 1 && eCount == 0)
        {
            TxParticipant single = stack.enlistedParticipants[0];
            stack.enlistedParticipants[0] = null;
            stack.enlistedSize = 0;
            single.commitRoot();
            return;
        }

        TxParticipant[] participants = pCount > 0 ? Arrays.copyOf(stack.enlistedParticipants, pCount) : null;
        stack.clearEnlistedFrom(0);

        Runnable[] effects = eCount > 0 ? Arrays.copyOf(stack.deferredEffects, eCount) : null;
        stack.clearEffectsFrom(0);

        RuntimeException firstFailure = null;
        if (participants != null)
        {
            for (int i = 0; i < pCount; i++)
            {
                try
                {
                    participants[i].commitRoot();
                }
                catch (RuntimeException ex)
                {
                    if (firstFailure == null) firstFailure = ex;
                    else firstFailure.addSuppressed(ex);
                }
            }
        }
        if (effects != null)
        {
            for (int i = 0; i < eCount; i++)
            {
                try
                {
                    effects[i].run();
                }
                catch (RuntimeException ex)
                {
                    if (firstFailure == null) firstFailure = ex;
                    else firstFailure.addSuppressed(ex);
                }
            }
        }
        if (firstFailure != null)
        {
            throw firstFailure;
        }
    }

    @Override
    public void abort()
    {
        ensureTopOpen();
        state = STATE_ABORTED;
        stack.top = parent;

        RuntimeException firstFailure = null;
        try
        {
            for (int i = stack.enlistedSize - 1; i >= enlistedBase; i--)
            {
                TxParticipant participant = stack.enlistedParticipants[i];
                int mark = stack.enlistedMarks[i];
                stack.enlistedParticipants[i] = null;
                try
                {
                    participant.rollback(mark);
                }
                catch (RuntimeException ex)
                {
                    if (firstFailure == null) firstFailure = ex;
                    else firstFailure.addSuppressed(ex);
                }
            }
        }
        finally
        {
            stack.enlistedSize = enlistedBase;
            stack.clearEffectsFrom(effectBase);
        }
        if (firstFailure != null)
        {
            throw firstFailure;
        }
    }

    @Override
    public void close()
    {
        try
        {
            if (state == STATE_OPEN)
            {
                abort();
            }
        }
        finally
        {
            state = STATE_RELEASED;
            parent = null;
        }
    }

    private void ensureTopOpen()
    {
        if (state != STATE_OPEN)
        {
            throw new IllegalStateException("Transaction at depth " + depth + " is already closed");
        }
        if (stack.top != this)
        {
            throw new IllegalStateException("Transaction at depth " + depth + " is not the innermost active transaction (active depth: "
                    + (stack.top == null ? "none" : stack.top.depth) + ")");
        }
    }

    private static final class TxStack
    {
        @Nullable LocalTx top;
        LocalTx[] frames = new LocalTx[8];

        TxParticipant[] enlistedParticipants = new TxParticipant[8];
        int[] enlistedMarks = new int[8];
        int enlistedSize = 0;

        Runnable[] deferredEffects = new Runnable[4];
        int effectSize = 0;

        LocalTx push(@Nullable LocalTx parent)
        {
            int depth = parent == null ? 0 : parent.depth + 1;
            if (depth >= frames.length)
            {
                frames = Arrays.copyOf(frames, Math.max(depth + 1, frames.length << 1));
            }
            LocalTx tx = frames[depth];
            if (tx == null)
            {
                tx = new LocalTx(this, parent, depth);
                frames[depth] = tx;
            }
            else if (tx.state != STATE_RELEASED)
            {
                // 同深度先前的句柄尚未 close()，不能复用，分配独立实例隔离生命周期
                tx = new LocalTx(this, parent, depth);
            }
            tx.resetForOpen(parent);
            top = tx;
            return tx;
        }

        void enlistInCurrent(LocalTx tx, TxParticipant participant)
        {
            for (int i = tx.enlistedBase; i < enlistedSize; i++)
            {
                if (enlistedParticipants[i] == participant)
                {
                    return;
                }
            }
            int mark = participant.savepoint();
            if (enlistedSize == enlistedParticipants.length)
            {
                int nextCap = enlistedParticipants.length << 1;
                enlistedParticipants = Arrays.copyOf(enlistedParticipants, nextCap);
                enlistedMarks = Arrays.copyOf(enlistedMarks, nextCap);
            }
            enlistedParticipants[enlistedSize] = participant;
            enlistedMarks[enlistedSize] = mark;
            enlistedSize++;
        }

        /**
         * 子事务提交后将其参与者切片并入父事务：父层已登记的参与者保留父层更早的保存点，仅保留子层新增的参与者。
         */
        void mergeCommittedChild(LocalTx parent, LocalTx child)
        {
            int write = child.enlistedBase;
            for (int read = child.enlistedBase; read < enlistedSize; read++)
            {
                TxParticipant p = enlistedParticipants[read];
                if (!containsParticipant(parent.enlistedBase, child.enlistedBase, p))
                {
                    if (write != read)
                    {
                        enlistedParticipants[write] = p;
                        enlistedMarks[write] = enlistedMarks[read];
                    }
                    write++;
                }
            }
            for (int i = write; i < enlistedSize; i++)
            {
                enlistedParticipants[i] = null;
            }
            enlistedSize = write;
        }

        private boolean containsParticipant(int fromInclusive, int toExclusive, TxParticipant participant)
        {
            for (int i = fromInclusive; i < toExclusive; i++)
            {
                if (enlistedParticipants[i] == participant) return true;
            }
            return false;
        }

        void addEffect(Runnable effect)
        {
            if (effectSize == deferredEffects.length)
            {
                deferredEffects = Arrays.copyOf(deferredEffects, deferredEffects.length << 1);
            }
            deferredEffects[effectSize++] = effect;
        }

        void clearEnlistedFrom(int base)
        {
            for (int i = base; i < enlistedSize; i++)
            {
                enlistedParticipants[i] = null;
            }
            enlistedSize = base;
        }

        void clearEffectsFrom(int base)
        {
            for (int i = base; i < effectSize; i++)
            {
                deferredEffects[i] = null;
            }
            effectSize = base;
        }
    }
}
