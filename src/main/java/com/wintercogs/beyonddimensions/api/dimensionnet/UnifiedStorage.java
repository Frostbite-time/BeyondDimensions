package com.wintercogs.beyonddimensions.api.dimensionnet;

import com.wintercogs.beyonddimensions.BeyondDimensions;
import com.wintercogs.beyonddimensions.api.dimensionnet.rule.UnifiedStorageRules;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.UnorderedStackHandlerRemoveZero;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.util.ResourceTransfer;
import net.minecraft.tags.TagKey;
import net.neoforged.neoforge.transfer.transaction.SnapshotJournal;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;


/**
 * 维度网络的统一存储：
 * - 策略采用“到0即删除”（继承 UnorderedStackHandlerRemoveZero）
 * - 在 onChange() 时对接 DimensionsNet.setDirty()，再广播变更（调用 super.onChange()）
 * - 资源进出都经过 {@link UnifiedStorageRules}：规则只给出计划，这里在一次事务里算完，接收的整单位一起提交，
 * 余量总是调用方交来的那种资源
 * - 注意：此存储仅用于维度网络，维度网络也仅使用此存储，以便存放一些维度网络专用特性
 */
public class UnifiedStorage extends UnorderedStackHandlerRemoveZero
{
    // 规则计算计划期间，同一线程不允许真正改动任何统一存储
    private static final ThreadLocal<int[]> PLANNING = ThreadLocal.withInitial(() -> new int[1]);

    /**
     * 对应的维度网络，仅用于持久化脏标记
     */
    private final DimensionsNet net;

    public UnifiedStorage(DimensionsNet net, UiTimestampPolicy uiTimestampPolicy)
    {
        super(uiTimestampPolicy);
        this.net = net;
    }

    public UnifiedStorage(DimensionsNet net, UiTimestampPolicy uiTimestampPolicy, long slotCapacity, int slotMaxSize)
    {
        super(uiTimestampPolicy, slotCapacity, slotMaxSize);
        this.net = net;
    }

    /**
     * 返回一个“完全不可用”的空实现（0容量、0槽位），对外表现为全空容器且不会做脏标记
     */
    public static UnifiedStorage getEmpty()
    {
        return new UnifiedStorage(null, UiTimestampPolicy.NONE, 0, 0)
        {
            @Override
            public void onChange()
            {
                // no-op：空实现不做脏标记也不广播
            }

            @Override
            public long getSlotCapacity(int slot)
            {
                return 0L;
            }

            @Override
            public boolean isEmpty()
            {
                return true;
            }
        };
    }

    @Nullable
    public DimensionsNet getNet()
    {
        return net;
    }

    @Override
    public void onChange()
    {
        if (net != null)
        {
            net.setDirty();
        }
        // 调用基类的广播逻辑（Any/Delta 订阅）
        super.onChange();
    }

    @Override
    public @NotNull KeyAmount insert(IStackKey<?> key, long amount, boolean simulate)
    {
        return insert(key, amount, simulate, null);
    }

    /**
     * 插入，并且只接收最终加入网络的每种资源都满足 admits 的部分，规则转换出的资源同样要满足
     *
     * @param admits null 表示不限
     * @return 余量，总是传入的那种资源
     */
    public @NotNull KeyAmount insert(IStackKey<?> key, long amount, boolean simulate, @Nullable Predicate<IStackKey<?>> admits)
    {
        if (!simulate)
            checkNotPlanning();
        if (key == null || key.isEmpty() || amount <= 0L)
            return new KeyAmount(Objects.requireNonNullElse(key, EmptyStackKey.INSTANCE), Math.max(0L, amount));
        // 没有网络的空存储不走规则，免得销毁类规则在没有网络时吞掉东西
        if (net == null || !StorageTransaction.hasInsertRule(key))
        {
            if (admits != null && !admits.test(key))
                return new KeyAmount(key, amount);
            return insertDirectly(key, amount, simulate);
        }
        StorageTransaction transaction = new StorageTransaction(this, admits);
        long accepted;
        try
        {
            accepted = transaction.insert(key, amount);
        }
        catch (StorageTransaction.RuleFailed failed)
        {
            return new KeyAmount(key, amount);
        }
        if (!simulate)
            transaction.commit(journal::runEffect);
        return new KeyAmount(key, amount - accepted);
    }

    @Override
    public @NotNull KeyAmount extract(int slot, long amount, boolean simulate)
    {
        if (amount <= 0L)
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);

        KeyAmount stack = getStackBySlot(slot);
        if (stack.isEmpty())
            return stack;

        return extract(stack.key(), amount, simulate, false);
    }

    /**
     * 交出的总是网络里现成的资源；模糊匹配时先定下数量最多的变体，规则看到的就是它。
     * 模拟给出 n 个时，状态不变的情况下不超过 n 个的实际提取总能足量交出
     */
    @Override
    public @NotNull KeyAmount extract(IStackKey<?> key, long amount, boolean simulate, boolean fuzzy)
    {
        if (!simulate)
            checkNotPlanning();
        if (key == null || amount <= 0L)
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        IStackKey<?> target = fuzzy ? mostAbundantVariant(key) : key;
        if (target == null)
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);
        if (net == null || !StorageTransaction.hasExtractRule(target))
            return extractDirectly(target, amount, simulate);
        StorageTransaction transaction = new StorageTransaction(this, null);
        long delivered;
        try
        {
            delivered = transaction.extract(target, amount);
        }
        catch (StorageTransaction.RuleFailed failed)
        {
            return new KeyAmount(target, 0L);
        }
        if (!simulate)
            transaction.commit(journal::runEffect);
        return new KeyAmount(target, delivered);
    }

    /**
     * 取出资源放进别处，不需要先取后放回：先模拟能给出什么、对方能收下多少，再只取出收得下的数量。
     * 模糊匹配只用来选定变体，之后按这个变体精确取出
     *
     * @param accepts 对方能收下多少，只模拟，不改动对方
     * @param place   把取出的资源放进对方，返回没放下的数量
     * @return 放进对方的资源
     */
    public @NotNull KeyAmount extractInto(IStackKey<?> key, long amount, boolean fuzzy, ToLongFunction<KeyAmount> accepts, ToLongFunction<KeyAmount> place)
    {
        return ResourceTransfer.move(key, amount, (k, n, simulate) -> extract(k, n, simulate, simulate && fuzzy), this::putBack, accepts, place);
    }

    /**
     * 退回刚取出却没能送出去的资源：对方可能在收下时又往网络里放了东西，因此不受规则、容量和种类上限限制。
     * 只用于撤销取出，存入资源用 {@link #insert}
     */
    public void putBack(IStackKey<?> key, long amount)
    {
        long left = insertDirectly(key, amount, false).amount();
        if (left <= 0L)
            return;
        restore(key, left);
        onChange();
    }

    @Override
    public @NotNull KeyAmount extract(TagKey<?> tagKey, long amount, boolean simulate)
    {
        var key = tagIndex().get(tagKey).stream().findFirst();
        if (key.isEmpty() || amount <= 0L)
            return new KeyAmount(EmptyStackKey.INSTANCE, 0L);

        return extract(key.get(), amount, simulate, false);
    }

    /* ---------- NeoForge 事务 ---------- */

    // 所有能力共用这一份日志：几个能力在同一事务里改动同一个网络时，才能按正确的顺序撤销
    private final Journal journal = new Journal();

    /**
     * 在 NeoForge 事务里存入，规则照常生效；事务回滚时撤销全部变化，规则的效果推迟到最外层事务提交
     *
     * @return 接收的数量
     */
    public long insert(IStackKey<?> key, long amount, TransactionContext transaction)
    {
        return journal.record(transaction, () -> amount - insert(key, amount, false).amount());
    }

    /**
     * 在 NeoForge 事务里取出，见 {@link #insert(IStackKey, long, TransactionContext)}
     *
     * @return 取出的数量
     */
    public long extract(IStackKey<?> key, long amount, TransactionContext transaction)
    {
        return journal.record(transaction, () -> extract(key, amount, false, false).amount());
    }

    private record Change(EntryState before, long amount)
    {
    }

    /**
     * 日志在某一时刻的长度，回滚时退回到这里
     */
    private record Mark(int changes, int effects)
    {
    }

    /**
     * 只记下改动过的资源，与网络的大小无关
     */
    private final class Journal extends SnapshotJournal<Mark>
    {
        private final List<Change> changes = new ArrayList<>();
        private final List<Runnable> effects = new ArrayList<>();
        private boolean recording;

        long record(TransactionContext transaction, LongSupplier operation)
        {
            updateSnapshots(transaction);
            boolean outer = recording;
            recording = true;
            try
            {
                return operation.getAsLong();
            }
            finally
            {
                recording = outer;
            }
        }

        void runEffect(Runnable effect)
        {
            if (recording)
                effects.add(effect);
            else
                effect.run();
        }

        @Override
        protected Mark createSnapshot()
        {
            return new Mark(changes.size(), effects.size());
        }

        @Override
        protected void revertToSnapshot(Mark mark)
        {
            while (changes.size() > mark.changes())
            {
                Change change = changes.removeLast();
                revertEntry(change.before(), change.amount());
            }
            while (effects.size() > mark.effects())
                effects.removeLast();
        }

        @Override
        protected void onRootCommit(Mark original)
        {
            // 效果可能又开启新的事务，先清空日志再运行
            List<Runnable> pending = List.copyOf(effects);
            changes.clear();
            effects.clear();
            for (Runnable effect : pending)
            {
                try
                {
                    effect.run();
                }
                catch (RuntimeException e)
                {
                    // 改动已经提交，一个监听者出错不能让其余的收不到通知
                    BeyondDimensions.LOGGER.error("A listener failed after a storage transaction was committed", e);
                }
            }
        }
    }

    // 事务里的改动可能撤销，保存标记与变更通知都等最外层事务提交再发出
    @Override
    protected void onContentChanged(IStackKey<?> type, long size, boolean insert)
    {
        journal.runEffect(() -> super.onContentChanged(type, size, insert));
    }

    // 资源进出存储都经过这两个方法，事务期间在这里记下改动
    private @NotNull KeyAmount insertDirectly(IStackKey<?> key, long amount, boolean simulate)
    {
        if (simulate || !journal.recording)
            return super.insert(key, amount, simulate);
        EntryState before = captureEntry(key);
        KeyAmount left = super.insert(key, amount, false);
        if (left.amount() < amount)
            journal.changes.add(new Change(before, amount - left.amount()));
        return left;
    }

    private @NotNull KeyAmount extractDirectly(IStackKey<?> key, long amount, boolean simulate)
    {
        if (simulate || !journal.recording)
            return super.extract(key, amount, simulate, false);
        EntryState before = captureEntry(key);
        KeyAmount taken = super.extract(key, amount, false, false);
        if (taken.amount() > 0L)
            journal.changes.add(new Change(before, -taken.amount()));
        return taken;
    }

    /* ---------- 供事务使用 ---------- */

    static void beginPlanning()
    {
        PLANNING.get()[0]++;
    }

    static void endPlanning()
    {
        PLANNING.get()[0]--;
    }

    private static void checkNotPlanning()
    {
        if (PLANNING.get()[0] > 0)
            throw new IllegalStateException("A storage rule tried to modify a network storage while planning; put the change in its plan instead");
    }

    long storedAmount(IStackKey<?> key)
    {
        return storage.getOrDefault(key, 0L);
    }

    int slotsInUse()
    {
        return slotIndex.size();
    }

    /**
     * 不经过规则加入，返回没放下的数量，仅供事务内部处理
     */
    long addWithoutRules(IStackKey<?> key, long amount)
    {
        return insertDirectly(key, amount, false).amount();
    }

    /**
     * 不经过规则扣除，返回扣除的数量，仅供事务内部处理
     */
    long removeWithoutRules(IStackKey<?> key, long amount)
    {
        return extractDirectly(key, amount, false).amount();
    }

}
