package com.wintercogs.beyonddimensions.tx;

import com.wintercogs.beyonddimensions.api.capability.helper.wrapper.IStackHandlerWrapper;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.ordered.StackHandler;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.api.storage.tx.TxContext;
import com.wintercogs.beyonddimensions.util.ResourceTransfer;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ResourceTransferTxTest
{
    @BeforeAll
    static void registerKeys()
    {
        TestStackKey.ensureRegistered();
    }

    /* ======================== 1. T -> T ======================== */

    @Test
    void ttFullPartialFuzzySlotAndOuterRollback()
    {
        UnifiedStorage source = new DimensionsNet(true).getUnifiedStorage();
        StackHandler target = new StackHandler(2);
        TestStackKey v1 = TestStackKey.of("ingot", "v1", 10L);
        TestStackKey v2 = TestStackKey.of("ingot", "v2", 10L);
        TestStackKey query = TestStackKey.of("ingot", "query", 10L);

        Tx.commitVoid(tx -> {
            source.insert(v1, 25L, tx);
            source.insert(v2, 25L, tx);
        });

        // 模糊提取到指定槽位（槽位上限 10 -> 首轮 20 回滚，第二轮按 10 精确锁 v1 成功）
        KeyAmount moved = Tx.commit(tx -> ResourceTransfer.move(source, target, 1, query, 20L, true, tx));
        assertEquals(v1, moved.key());
        assertEquals(10L, moved.amount());
        assertEquals(10L, target.getStackBySlot(1).amount());
        assertEquals(15L, source.getStackByKey(v1).amount());
        assertEquals(25L, source.getStackByKey(v2).amount());

        // 槽位到槽位并在外层事务回滚时整体撤销
        try (Tx outer = Tx.openRoot())
        {
            KeyAmount slotMoved = ResourceTransfer.move(target, 1, target, 0, v1, 6L, false, outer);
            assertEquals(6L, slotMoved.amount());
            assertEquals(6L, target.getStackBySlot(0).amount());
            assertEquals(4L, target.getStackBySlot(1).amount());
            // 不提交 outer -> 回滚
        }
        assertTrue(target.getStackBySlot(0).isEmpty());
        assertEquals(10L, target.getStackBySlot(1).amount());
    }

    @Test
    void ttNonConvergingTargetAbortsCleanlyWithoutLooping()
    {
        UnifiedStorage source = new DimensionsNet(true).getUnifiedStorage();
        TestStackKey item = TestStackKey.of("oscillating", 100L);
        Tx.commitVoid(tx -> source.insert(item, 100L, tx));

        AtomicInteger insertCalls = new AtomicInteger();
        // 病态非单调目标：每次都只肯收 requested - 1，永不收满
        StackHandler pathological = new StackHandler(1)
        {
            @Override
            public @NotNull KeyAmount insert(IStackKey<?> key, long amount, @NotNull TxContext tx)
            {
                insertCalls.incrementAndGet();
                long accept = Math.max(0L, amount - 1L);
                super.insert(key, accept, tx);
                return new KeyAmount(key, amount - accept);
            }
        };

        KeyAmount moved = Tx.commit(tx -> ResourceTransfer.move(source, pathological, item, 50L, false, tx));
        assertEquals(0L, moved.amount());
        assertEquals(3, insertCalls.get(), "应在重试上限 3 轮后停止");
        assertEquals(100L, source.getStackByKey(item).amount(), "源端必须完整回滚");
        assertTrue(pathological.getStackBySlot(0).isEmpty(), "目标端必须完整回滚");
    }

    /* ======================== 2. T -> S ======================== */

    @Test
    void tsTargetFullSkipsSourceAndLyingTargetRestoresRemainder()
    {
        AtomicInteger sourceExtractCalls = new AtomicInteger();
        UnifiedStorage source = new DimensionsNet(true).getUnifiedStorage();
        StackHandler countingSource = new StackHandler(1)
        {
            @Override
            public @NotNull KeyAmount extract(IStackKey<?> key, long amount, boolean fuzzy, @NotNull TxContext tx)
            {
                sourceExtractCalls.incrementAndGet();
                return super.extract(key, amount, fuzzy, tx);
            }
        };
        TestStackKey item = TestStackKey.of("iron", 64L);
        Tx.commitVoid(tx -> {
            source.insert(item, 40L, tx);
            countingSource.insert(item, 40L, tx);
        });

        // 1. 非模糊且目标已满：只模拟目标一次，不触碰源端
        MockWrapper fullTarget = new MockWrapper(item, 10L, 10L);
        KeyAmount zero = ResourceTransfer.move(countingSource, fullTarget, 0, item, 20L, false);
        assertEquals(0L, zero.amount());
        assertEquals(0, sourceExtractCalls.get(), "目标已满时非模糊 T->S 不应触碰源端");

        // 2. 目标模拟撒谎（模拟声称可收 30，真实只收 12）：余量 18 必须放回源端
        MockWrapper lyingTarget = new MockWrapper(item, 0L, 12L);
        lyingTarget.simInsertOverride = 30L;
        KeyAmount moved = ResourceTransfer.move(source, lyingTarget, 0, item, 30L, false);
        assertEquals(12L, moved.amount());
        assertEquals(12L, lyingTarget.stored);
        assertEquals(28L, source.getStackByKey(item).amount(), "多取出的 18 个必须安全放回源端");
    }

    @Test
    void tsFuzzyAndBackedByAnotherBdNetworkDoesNotVoid()
    {
        UnifiedStorage netA = new DimensionsNet(true).getUnifiedStorage();
        UnifiedStorage netB = new DimensionsNet(true).getUnifiedStorage();
        netB.setSlotCapacity(15L);

        TestStackKey v1 = TestStackKey.of("gem", "red", 64L);
        TestStackKey query = TestStackKey.of("gem", "any", 64L);
        Tx.commitVoid(tx -> netA.insert(v1, 50L, tx));

        // 模拟“目标 S 背后其实是另一个 BD 网络（内部用 Tx.openOrNested）”，并且模拟偏高
        BdBackedWrapper netBWrapper = new BdBackedWrapper(netB, 50L);
        KeyAmount moved = ResourceTransfer.move(netA, netBWrapper, 0, query, 40L, true);

        assertEquals(v1, moved.key());
        assertEquals(15L, moved.amount());
        assertEquals(35L, netA.getStackByKey(v1).amount(), "netA 应准确剩 35，不能因跨网事务回滚吞物");
        assertEquals(15L, netB.getStackByKey(v1).amount(), "netB 应准确收到 15");
    }

    @Test
    void tsRejectsCallingInsideActiveOuterTx()
    {
        UnifiedStorage source = new DimensionsNet(true).getUnifiedStorage();
        TestStackKey item = TestStackKey.of("stone", 64L);
        Tx.commitVoid(tx -> source.insert(item, 10L, tx));
        MockWrapper target = new MockWrapper(item, 0L, 64L);

        try (Tx outer = Tx.openRoot())
        {
            assertThrows(IllegalStateException.class,
                    () -> ResourceTransfer.move(source, target, 0, item, 5L, false));
        }
    }

    /* ======================== 3. S -> T ======================== */

    @Test
    void stLyingSourceDoesNotDuplicateAndBdSourceDoesNotAlias()
    {
        UnifiedStorage target = new DimensionsNet(true).getUnifiedStorage();
        target.setSlotCapacity(100L);
        TestStackKey item = TestStackKey.of("copper", 64L);

        // 1. 源模拟撒谎（模拟说有 40，真实只给 14）：绝不能按 40 刷物
        MockWrapper lyingSource = new MockWrapper(item, 40L, 64L);
        lyingSource.realExtractCap = 14L;
        KeyAmount moved = ResourceTransfer.move(lyingSource, 0, target, item, 40L);
        assertEquals(14L, moved.amount());
        assertEquals(14L, target.getStackByKey(item).amount());
        assertEquals(26L, lyingSource.stored);

        // 2. 源是另一个 BD 网络（通过适配器伪装成 S），目标只收得下 10
        UnifiedStorage netB = new DimensionsNet(true).getUnifiedStorage();
        Tx.commitVoid(tx -> netB.insert(item, 50L, tx));
        UnifiedStorage netC = new DimensionsNet(true).getUnifiedStorage();
        netC.setSlotCapacity(10L);

        BdBackedWrapper netBWrapper = new BdBackedWrapper(netB, -1L);
        KeyAmount movedBetweenNets = ResourceTransfer.move(netBWrapper, 0, netC, item, 30L);
        assertEquals(10L, movedBetweenNets.amount());
        assertEquals(40L, netB.getStackByKey(item).amount());
        assertEquals(10L, netC.getStackByKey(item).amount());
    }

    @Test
    void stRejectsCallingInsideActiveOuterTx()
    {
        UnifiedStorage target = new DimensionsNet(true).getUnifiedStorage();
        TestStackKey item = TestStackKey.of("gold", 64L);
        MockWrapper source = new MockWrapper(item, 10L, 64L);

        try (Tx outer = Tx.openRoot())
        {
            assertThrows(IllegalStateException.class,
                    () -> ResourceTransfer.move(source, 0, target, item, 5L));
        }
    }

    /* ======================== 4. S -> S ======================== */

    @Test
    void ssLyingSourceAndLyingTargetWithPutBackOrDrop()
    {
        TestStackKey item = TestStackKey.of("coal", 64L);

        // 1. 源模拟说 30、真实只给 12：目标只收到 12（不刷物）
        MockWrapper s1 = new MockWrapper(item, 30L, 64L);
        s1.realExtractCap = 12L;
        MockWrapper s2 = new MockWrapper(item, 0L, 64L);
        KeyAmount moved1 = ResourceTransfer.move(s1, 0, s2, 0, item, 30L);
        assertEquals(12L, moved1.amount());
        assertEquals(12L, s2.stored);
        assertEquals(18L, s1.stored);

        // 2. 目标模拟说能收 20、真实只收 7：余量 13 尝试回插 s3；若 s3 允许回插则恢复，拒收则丢弃
        MockWrapper s3 = new MockWrapper(item, 20L, 64L);
        MockWrapper s4 = new MockWrapper(item, 0L, 7L);
        s4.simInsertOverride = 20L;
        KeyAmount moved2 = ResourceTransfer.move(s3, 0, s4, 0, item, 20L);
        assertEquals(7L, moved2.amount());
        assertEquals(7L, s4.stored);
        assertEquals(13L, s3.stored, "目标模拟虚高后余量应回插回源");

        // 3. 源拒绝回插时，不抛异常、余量按约定丢弃
        MockWrapper noRestoreSource = new MockWrapper(item, 20L, 0L); // capacity = 0 拒绝任何 insert
        MockWrapper lyingTarget = new MockWrapper(item, 0L, 5L);
        lyingTarget.simInsertOverride = 20L;
        KeyAmount moved3 = ResourceTransfer.move(noRestoreSource, 0, lyingTarget, 0, item, 20L);
        assertEquals(5L, moved3.amount());
        assertEquals(5L, lyingTarget.stored);
        assertEquals(0L, noRestoreSource.stored);
    }

    /* ======================== 测试辅助包装器 ======================== */

    private static final class MockWrapper implements IStackHandlerWrapper<String>
    {
        private final TestStackKey key;
        long stored;
        final long capacity;
        long simInsertOverride = -1L;
        long realExtractCap = Long.MAX_VALUE;

        MockWrapper(TestStackKey key, long stored, long capacity)
        {
            this.key = key;
            this.stored = stored;
            this.capacity = capacity;
        }

        @Override
        public ResourceLocation getTypeId()
        {
            return TestStackKey.TYPE_ID;
        }

        @Override
        public int getSlots()
        {
            return 1;
        }

        @Override
        public String getStackInSlot(int slot)
        {
            return slot == 0 && stored > 0 ? key.copyStackWithCount(stored) : "";
        }

        @Override
        public long getCapacity(int slot)
        {
            return slot == 0 ? capacity : 0L;
        }

        @Override
        public boolean isStackValid(int slot, String stack)
        {
            return slot == 0;
        }

        @Override
        public long insert(int slot, String stack, boolean sim)
        {
            KeyAmount parsed = key.fromStackObject(stack);
            if (slot != 0 || parsed == null || parsed.isEmpty() || !parsed.key().equals(key))
                return parsed == null ? 0L : parsed.amount();
            long req = parsed.amount();
            if (sim && simInsertOverride >= 0L)
            {
                long fakeAccept = Math.min(req, simInsertOverride);
                return req - fakeAccept;
            }
            long accept = Math.min(req, Math.max(0L, capacity - stored));
            if (!sim) stored += accept;
            return req - accept;
        }

        @Override
        public long insert(String stack, boolean sim)
        {
            return insert(0, stack, sim);
        }

        @Override
        public long extract(int slot, long amount, boolean sim)
        {
            if (slot != 0 || amount <= 0L || stored <= 0L)
                return 0L;
            long cap = sim ? amount : Math.min(amount, realExtractCap);
            long take = Math.min(stored, cap);
            if (!sim) stored -= take;
            return take;
        }

        @Override
        public long extract(String stack, boolean sim)
        {
            KeyAmount parsed = key.fromStackObject(stack);
            if (parsed == null || parsed.isEmpty() || !parsed.key().equals(key))
                return 0L;
            return extract(0, parsed.amount(), sim);
        }
    }

    /**
     * 模拟内部通过 {@link Tx#openOrNested()} 访问另一个 BD {@link UnifiedStorage} 的能力适配器。
     */
    private static final class BdBackedWrapper implements IStackHandlerWrapper<String>
    {
        private final UnifiedStorage storage;
        private final long fakeSimInsert;

        BdBackedWrapper(UnifiedStorage storage, long fakeSimInsert)
        {
            this.storage = storage;
            this.fakeSimInsert = fakeSimInsert;
        }

        @Override
        public ResourceLocation getTypeId()
        {
            return TestStackKey.TYPE_ID;
        }

        @Override
        public int getSlots()
        {
            return Math.max(1, storage.getSlots());
        }

        @Override
        public String getStackInSlot(int slot)
        {
            if (slot < 0 || slot >= storage.getSlots()) return "";
            KeyAmount ka = storage.getStackBySlot(slot);
            return ka.isEmpty() ? "" : (String) ka.toStack();
        }

        @Override
        public long getCapacity(int slot)
        {
            return storage.getSlotCapacity(slot);
        }

        @Override
        public boolean isStackValid(int slot, String stack)
        {
            return true;
        }

        @Override
        public long insert(int slot, String stack, boolean sim)
        {
            KeyAmount parsed = TestStackKey.PROTOTYPE.fromStackObject(stack);
            if (parsed == null || parsed.isEmpty()) return 0L;
            if (sim && fakeSimInsert >= 0L)
            {
                return parsed.amount() - Math.min(parsed.amount(), fakeSimInsert);
            }
            return Tx.runLong(sim, tx -> storage.insert(parsed.key(), parsed.amount(), tx).amount());
        }

        @Override
        public long insert(String stack, boolean sim)
        {
            return insert(0, stack, sim);
        }

        @Override
        public long extract(int slot, long amount, boolean sim)
        {
            if (slot < 0 || slot >= storage.getSlots() || amount <= 0L) return 0L;
            IStackKey<?> k = storage.getStackBySlot(slot).key();
            if (k == EmptyStackKey.INSTANCE) return 0L;
            return Tx.runLong(sim, tx -> storage.extract(k, amount, false, tx).amount());
        }

        @Override
        public long extract(String stack, boolean sim)
        {
            KeyAmount parsed = TestStackKey.PROTOTYPE.fromStackObject(stack);
            if (parsed == null || parsed.isEmpty()) return 0L;
            return Tx.runLong(sim, tx -> storage.extract(parsed.key(), parsed.amount(), false, tx).amount());
        }
    }
}
