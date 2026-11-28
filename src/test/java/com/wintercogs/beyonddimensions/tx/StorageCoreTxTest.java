package com.wintercogs.beyonddimensions.tx;

import com.wintercogs.beyonddimensions.api.storage.handler.impl.AbstractUnorderedStackHandler;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.RestrictedStackHandler;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.StackHandler;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.UnorderedStackHandlerKeepZero;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.UnorderedStackHandlerRemoveZero;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EnergyStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class StorageCoreTxTest
{
    @BeforeAll
    static void registerKeys()
    {
        TestStackKey.ensureRegistered();
    }

    @Test
    void unorderedIncrementalUndoTimestampsAndNetDelta()
    {
        AtomicInteger onChangeCount = new AtomicInteger();
        AtomicInteger anyListenerCount = new AtomicInteger();
        List<String> deltas = new ArrayList<>();

        UnorderedStackHandlerRemoveZero handler = new UnorderedStackHandlerRemoveZero(
                AbstractUnorderedStackHandler.UiTimestampPolicy.AUTO)
        {
            private long clock = 1000L;

            @Override
            protected long nowMillis()
            {
                return clock += 10L;
            }

            @Override
            public void onChange()
            {
                onChangeCount.incrementAndGet();
                super.onChange();
            }
        };

        Object owner = new Object();
        handler.subscribeAny(owner, anyListenerCount::incrementAndGet);
        handler.subscribeDelta(owner, (k, amt, ins) -> deltas.add((ins ? "+" : "-") + amt + ":" + k));

        TestStackKey a = TestStackKey.of("iron", "v1");
        TestStackKey a2 = TestStackKey.of("iron", "v2");
        TestStackKey b = TestStackKey.of("gold");

        // 1. 初始提交
        Tx.commitVoid(tx -> {
            handler.insert(a, 10, tx);
            handler.insert(a2, 20, tx);
        });
        assertEquals(1, onChangeCount.get(), "一次根事务批量插入只应触发一次 onChange");
        assertEquals(0, anyListenerCount.get(), "增量变更不应误触 anyListener 全量重建");
        assertEquals(2, deltas.size());
        long origACreated = handler.getCreationTimeMap().get(a);
        long origAModified = handler.getLastModifiedTimeMap().get(a);

        // 2. 模拟事务回滚：增删改 + clearStorage 全部回滚，零通知、时间戳零污染且不触发时钟调用
        onChangeCount.set(0);
        deltas.clear();
        try (Tx sim = Tx.openRoot())
        {
            handler.insert(b, 50, sim);
            handler.extract(a, 10, false, sim);
            assertFalse(handler.hasStack(a));
            assertEquals(50L, handler.getStackByKey(b).amount());
            handler.clearStorage(sim);
            assertTrue(handler.isEmpty());
            // 不 commit -> 自动回滚
        }

        assertEquals(0, onChangeCount.get());
        assertEquals(0, anyListenerCount.get());
        assertTrue(deltas.isEmpty());
        assertEquals(10L, handler.getStackByKey(a).amount());
        assertEquals(20L, handler.getStackByKey(a2).amount());
        assertFalse(handler.hasStack(b));
        assertEquals(2, handler.getSlots());
        assertEquals(2, handler.getBucket(TestStackKey.TYPE_ID).orElseThrow().size());
        assertEquals(2, handler.getFuzzyMatches(a).size());
        assertEquals(origACreated, handler.getCreationTimeMap().get(a));
        assertEquals(origAModified, handler.getLastModifiedTimeMap().get(a));
        assertFalse(handler.getCreationTimeMap().containsKey(b));
        assertEquals(origACreated, handler.getCreationTime(a));
        assertEquals(origAModified, handler.getLastModifiedTime(a));
        assertEquals(1010L, origACreated, "一次多 key 根提交仅应调用一次 nowMillis()");

        // 3. 同一事务内先 +10 再 -3 => 合并为单条 +7 Delta；另一 Key +5 再 -5 => 净变化 0 不发 Delta
        Tx.commitVoid(tx -> {
            handler.insert(a, 10, tx);
            handler.extract(a, 3, false, tx);
            handler.insert(b, 5, tx);
            handler.extract(b, 5, false, tx);
        });
        assertEquals(1, onChangeCount.get());
        assertEquals(List.of("+7:" + a), deltas);
        assertEquals(17L, handler.getStackByKey(a).amount());
        assertFalse(handler.hasStack(b));

        // 4. 净变化全为 0 的事务不触发任何 onChange 或 Delta
        onChangeCount.set(0);
        deltas.clear();
        Tx.commitVoid(tx -> {
            handler.insert(b, 8, tx);
            handler.extract(b, 8, false, tx);
        });
        assertEquals(0, onChangeCount.get());
        assertTrue(deltas.isEmpty());

        // 5. clearStorage 提交触发 anyListener
        Tx.commitVoid(handler::clearStorage);
        assertTrue(handler.isEmpty());
        assertEquals(1, anyListenerCount.get());
    }

    @Test
    void unorderedRemoveAndReinsertInSameTxMergesNetDeltaAndCleansTombstones()
    {
        List<String> deltas = new ArrayList<>();
        UnorderedStackHandlerRemoveZero handler = new UnorderedStackHandlerRemoveZero(
                AbstractUnorderedStackHandler.UiTimestampPolicy.AUTO);
        Object owner = new Object();
        handler.subscribeDelta(owner, (k, amt, ins) -> deltas.add((ins ? "+" : "-") + amt + ":" + k));

        TestStackKey a = TestStackKey.of("copper");
        TestStackKey b = TestStackKey.of("tin");
        Tx.commitVoid(tx -> handler.insert(a, 10L, tx));
        deltas.clear();

        // 同一根事务内：a 清零删除再重新插入 4 => 应合并为单条 -6；子事务插入 b 后回滚 => 不应产生 b 的 Delta 或残留
        Tx.commitVoid(root -> {
            assertEquals(10L, handler.extract(a, 10L, false, root).amount());
            assertFalse(handler.hasStack(a));
            try (Tx child = root.openNested())
            {
                handler.insert(b, 25L, child);
                assertTrue(handler.hasStack(b));
            }
            assertFalse(handler.hasStack(b));
            assertEquals(0L, handler.insert(a, 4L, root).amount());
        });

        assertEquals(List.of("-6:" + a), deltas);
        assertEquals(4L, handler.getAmountByKey(a));
        assertFalse(handler.hasStack(b));
        assertEquals(1, handler.getSlots());
    }

    @Test
    void orderedMostAbundantVariantSaturatesAcrossLargeSlots()
    {
        StackHandler handler = new StackHandler(3);
        TestStackKey v1 = TestStackKey.of("ingot", "v1", Long.MAX_VALUE);
        TestStackKey v2 = TestStackKey.of("ingot", "v2", Long.MAX_VALUE);

        Tx.commitVoid(tx -> {
            handler.setStackDirectly(0, v1, Long.MAX_VALUE - 10L, tx);
            handler.setStackDirectly(1, v1, 100L, tx);
            handler.setStackDirectly(2, v2, 500L, tx);
        });

        // v1 总量跨槽相加超过 Long.MAX_VALUE，饱和后仍大于 v2，不会回绕成负数导致误选 v2
        KeyAmount extracted = Tx.simulate(tx -> handler.extract(v2, 1L, true, tx));
        assertEquals(v1, extracted.key());
        assertEquals(1L, extracted.amount());
    }

    @Test
    void unorderedKeepZeroRollbackRestoresPresence()
    {
        UnorderedStackHandlerKeepZero handler = new UnorderedStackHandlerKeepZero(
                AbstractUnorderedStackHandler.UiTimestampPolicy.NONE);
        TestStackKey a = TestStackKey.of("stone");

        try (Tx sim = Tx.openRoot())
        {
            handler.setAmountByKey(a, 0L, sim);
            assertTrue(handler.hasStack(a));
        }
        assertFalse(handler.hasStack(a));
        assertTrue(handler.isEmpty());

        Tx.commitVoid(tx -> handler.setAmountByKey(a, 0L, tx));
        assertTrue(handler.hasStack(a));
        assertEquals(0L, handler.getStackByKey(a).amount());
    }

    @Test
    void orderedStackHandlerAndRestrictedViewTransactions()
    {
        AtomicInteger changes = new AtomicInteger();
        StackHandler handler = new StackHandler(4)
        {
            @Override
            public void onChange()
            {
                changes.incrementAndGet();
            }
        };
        TestStackKey a = TestStackKey.of("oak", 64L);
        TestStackKey b = TestStackKey.of("birch", 64L);

        // 批量多槽插入一次根提交仅触发 1 次 onChange
        Tx.commitVoid(tx -> {
            assertEquals(0L, handler.insert(a, 100, tx).amount());
            assertEquals(0L, handler.insert(b, 30, tx).amount());
        });
        assertEquals(1, changes.get());
        assertEquals(64L, handler.getStackBySlot(0).amount());
        assertEquals(36L, handler.getStackBySlot(1).amount());
        // SlotBucket 采用 O(1) 换尾删除，故 b 所在槽与空槽按桶实际分配位置验证
        int bSlot = handler.getBucket(b).orElseThrow().get(0);
        int emptySlot = handler.getBucket(EmptyStackKey.INSTANCE).orElseThrow().get(0);
        assertEquals(30L, handler.getStackBySlot(bSlot).amount());
        assertTrue(handler.getStackBySlot(emptySlot).isEmpty());
        assertEquals(1, handler.getBucket(EmptyStackKey.INSTANCE).orElseThrow().size());

        // 回滚跨槽提取 + setStackDirectly + clearStorage
        changes.set(0);
        try (Tx sim = Tx.openRoot())
        {
            assertEquals(80L, handler.extract(a, 80, false, sim).amount());
            assertEquals(20L, handler.getStackBySlot(1).amount());
            handler.setStackDirectly(emptySlot, b, 10, sim);
            handler.clearStorage(sim);
            assertTrue(handler.isEmpty());
        }
        assertEquals(0, changes.get());
        assertEquals(64L, handler.getStackBySlot(0).amount());
        assertEquals(36L, handler.getStackBySlot(1).amount());
        assertEquals(30L, handler.getStackBySlot(bSlot).amount());
        assertTrue(handler.getStackBySlot(emptySlot).isEmpty());
        assertEquals(2, handler.getBucket(a).orElseThrow().size());
        assertEquals(1, handler.getBucket(b).orElseThrow().size());
        assertEquals(1, handler.getBucket(EmptyStackKey.INSTANCE).orElseThrow().size());

        // RestrictedStackHandler：只进不出 & 共享同一底层事务
        RestrictedStackHandler inputOnly = new RestrictedStackHandler(handler, true, false);
        try (Tx tx = Tx.openRoot())
        {
            assertTrue(inputOnly.extract(0, 10, tx).isEmpty());
            assertEquals(0L, inputOnly.insert(b, 10, tx).amount());
            assertEquals(40L, handler.getStackBySlot(bSlot).amount());
            // 不 commit 自动回滚底层 delegate
        }
        assertEquals(30L, handler.getStackBySlot(bSlot).amount());
        assertNotNull(handler.getOutStackByKey(a), "懒加载输出堆叠应在首次读取时建立");
        assertNotNull(handler.getOutStackByKey(b));
        assertNull(handler.getOutStackByKey(TestStackKey.of("absent")));
    }

    @Test
    void largeStorageSimulationRemainsConstantTime()
    {
        UnorderedStackHandlerRemoveZero handler = new UnorderedStackHandlerRemoveZero(
                AbstractUnorderedStackHandler.UiTimestampPolicy.AUTO);
        Tx.commitVoid(tx -> {
            for (int i = 0; i < 5_000; i++)
            {
                handler.insert(TestStackKey.of("item_" + i), 100L, tx);
            }
        });
        assertEquals(5_000, handler.getSlots());

        TestStackKey hot = TestStackKey.of("item_42");
        long startNs = System.nanoTime();
        for (int i = 0; i < 2_000; i++)
        {
            long rem = Tx.runLong(true, tx -> handler.insert(hot, 64L, tx).amount());
            assertEquals(0L, rem);
        }
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
        assertEquals(100L, handler.getStackByKey(hot).amount());
        assertEquals(5_000, handler.getSlots());
        // 5000 种物品下 2000 次模拟回滚，O(1) Undo Log 应在数百毫秒内远低于全量拷贝的数秒级耗时
        assertTrue(elapsedMs < 2_000L, "Expected O(1) rollback performance, took " + elapsedMs + " ms");
    }

    @Test
    void nbtSaveCompatibilityNewAndLegacyFormats()
    {
        HolderLookup.Provider provider = HolderLookup.Provider.create(Stream.empty());

        // 1. 无序存储新格式往返
        UnorderedStackHandlerRemoveZero src = new UnorderedStackHandlerRemoveZero(
                AbstractUnorderedStackHandler.UiTimestampPolicy.NONE, 1_000_000L, 50);
        TestStackKey k1 = TestStackKey.of("diamond", "sharp");
        Tx.commitVoid(tx -> {
            src.insert(k1, 12345L, tx);
            src.insert(EnergyStackKey.INSTANCE, 987654L, tx);
        });

        CompoundTag saved = src.serializeNBT(provider);
        assertTrue(saved.contains("stacks"));
        assertEquals(1_000_000L, saved.getLong("slotCapacity"));
        assertEquals(50, saved.getInt("slotMaxSize"));

        UnorderedStackHandlerRemoveZero dst = new UnorderedStackHandlerRemoveZero(
                AbstractUnorderedStackHandler.UiTimestampPolicy.NONE);
        dst.deserializeNBT(provider, saved);
        assertEquals(12345L, dst.getStackByKey(k1).amount());
        assertEquals(987654L, dst.getStackByKey(EnergyStackKey.INSTANCE).amount());
        assertEquals(1_000_000L, dst.slotCapacity);
        assertEquals(50, dst.slotMaxSize);

        // 2. 无序存储旧版 "Stacks" 格式兼容读取
        CompoundTag legacy = new CompoundTag();
        ListTag legacyList = new ListTag();
        CompoundTag legacyEntry = new CompoundTag();
        legacyEntry.putString("Type", EnergyStackKey.ID.toString());
        CompoundTag typed = new CompoundTag();
        typed.putLong("Amount", 42000L);
        legacyEntry.put("TypedStack", typed);
        legacyList.add(legacyEntry);
        legacy.put("Stacks", legacyList);

        UnorderedStackHandlerRemoveZero fromLegacy = new UnorderedStackHandlerRemoveZero(
                AbstractUnorderedStackHandler.UiTimestampPolicy.NONE);
        fromLegacy.deserializeNBT(provider, legacy);
        assertEquals(42000L, fromLegacy.getStackByKey(EnergyStackKey.INSTANCE).amount());

        // 3. 有序 StackHandler NBT 往返
        StackHandler orderedSrc = new StackHandler(3);
        Tx.commitVoid(tx -> {
            orderedSrc.setStackDirectly(0, k1, 55L, tx);
            orderedSrc.setStackDirectly(2, EnergyStackKey.INSTANCE, 777L, tx);
        });
        CompoundTag orderedTag = orderedSrc.serializeNBT(provider);

        StackHandler orderedDst = new StackHandler(3);
        orderedDst.deserializeNBT(provider, orderedTag);
        assertEquals(new KeyAmount(k1, 55L), orderedDst.getStackBySlot(0));
        assertTrue(orderedDst.getStackBySlot(1).isEmpty());
        assertEquals(new KeyAmount(EnergyStackKey.INSTANCE, 777L), orderedDst.getStackBySlot(2));
    }
}
