package com.wintercogs.beyonddimensions.tx;

import com.wintercogs.beyonddimensions.api.capability.helper.ordered.EnergyStackTypedHandler;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered.AbstractUnorderedStackHandler;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.ordered.RestrictedStackHandler;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.ordered.StackHandler;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered.UnorderedStackHandlerKeepZero;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered.UnorderedStackHandlerRemoveZero;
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
        handler.subscribeDelta(owner, (k, ins, changed, nowAmt) -> deltas.add((ins ? "+" : "-") + changed + "=>" + nowAmt + ":" + k));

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
        assertEquals(List.of("+7=>17:" + a), deltas);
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
        handler.subscribeDelta(owner, (k, ins, changed, nowAmt) -> deltas.add((ins ? "+" : "-") + changed + "=>" + nowAmt + ":" + k));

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
            assertEquals(4L, handler.insert(a, 4L, root));
        });

        assertEquals(List.of("-6=>4:" + a), deltas);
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
            assertEquals(100L, handler.insert(a, 100, tx));
            assertEquals(30L, handler.insert(b, 30, tx));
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
        RestrictedStackHandler extractOnly = new RestrictedStackHandler(handler, false, true);
        try (Tx tx = Tx.openRoot())
        {
            assertTrue(inputOnly.extract(0, 10, tx).isEmpty());
            assertEquals(10L, inputOnly.insert(b, 10, tx));
            assertEquals(0L, extractOnly.insert(b, 10, tx));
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
            long inserted = Tx.runLong(true, tx -> handler.insert(hot, 64L, tx));
            assertEquals(64L, inserted);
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
        assertEquals(1_000_000L, dst.getSlotCapacity());
        assertEquals(50, dst.getSlotMaxSize());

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

    @Test
    void restrictedStackHandlerForwardsRawBucketAndSlotAccessors()
    {
        StackHandler base = new StackHandler(3);
        TestStackKey a = TestStackKey.of("steel", 64L);
        Tx.commitVoid(tx -> {
            base.setStackDirectly(0, a, 12L, tx);
            base.setStackDirectly(1, EnergyStackKey.INSTANCE, 5000L, tx);
        });

        RestrictedStackHandler inputView = new RestrictedStackHandler(base, true, false);
        assertTrue(inputView.getBucket(TestStackKey.TYPE_ID).isPresent());
        assertEquals(1, inputView.getBucket(TestStackKey.TYPE_ID).orElseThrow().size());
        assertTrue(inputView.getBucket(a).isPresent());
        assertEquals(0, inputView.getBucket(a).orElseThrow().get(0));
        assertTrue(inputView.getBucket(EmptyStackKey.INSTANCE).isPresent());
        assertEquals(1, inputView.getBucket(EmptyStackKey.INSTANCE).orElseThrow().size());
        assertEquals(a, inputView.getKeyBySlot(0));
        assertEquals(12L, inputView.getAmountBySlot(0));

        EnergyStackTypedHandler energyAdapter = new EnergyStackTypedHandler(inputView);
        assertEquals(5000, energyAdapter.getEnergyStored());
        assertTrue(energyAdapter.getMaxEnergyStored() > 0);
    }

    @Test
    void unorderedRollbackPreservesSlotTypeBucketAndFuzzyOrder()
    {
        UnorderedStackHandlerRemoveZero handler = new UnorderedStackHandlerRemoveZero(
                AbstractUnorderedStackHandler.UiTimestampPolicy.NONE);
        TestStackKey a = TestStackKey.of("ore", "a");
        TestStackKey b = TestStackKey.of("ore", "b");
        TestStackKey c = TestStackKey.of("gem", "c");

        Tx.commitVoid(tx -> {
            handler.insert(a, 10L, tx);
            handler.insert(b, 10L, tx);
            handler.insert(c, 10L, tx);
        });

        // 模拟完整提取槽位 0（会触发 slotIndex 与 TypeBucket 换尾），回滚后顺序必须完全不变
        KeyAmount sim = Tx.simulate(tx -> handler.extract(0, 10L, tx));
        assertEquals(a, sim.key());
        assertEquals(10L, sim.amount());

        assertEquals(a, handler.getStackBySlot(0).key());
        assertEquals(b, handler.getStackBySlot(1).key());
        assertEquals(c, handler.getStackBySlot(2).key());
        var bucket = handler.getBucket(TestStackKey.TYPE_ID).orElseThrow();
        assertEquals(List.of(a, b, c), List.of(bucket.get(0), bucket.get(1), bucket.get(2)));
        // 模糊匹配数量相同时仍按原加入顺序选 a
        assertEquals(a, Tx.simulate(tx -> handler.extract(b, 1L, true, tx)).key());

        // 回滚后实际提取槽位 0 仍得到 a
        KeyAmount real = Tx.commit(tx -> handler.extract(0, 5L, tx));
        assertEquals(a, real.key());
        assertEquals(5L, real.amount());

        // 模拟 clearStorage 回滚也应精确恢复 slotIndex 与 TypeBucket 顺序
        try (Tx clearSim = Tx.openRoot())
        {
            handler.clearStorage(clearSim);
            assertTrue(handler.isEmpty());
        }
        assertEquals(a, handler.getStackBySlot(0).key());
        assertEquals(b, handler.getStackBySlot(1).key());
        assertEquals(c, handler.getStackBySlot(2).key());
        bucket = handler.getBucket(TestStackKey.TYPE_ID).orElseThrow();
        assertEquals(List.of(a, b, c), List.of(bucket.get(0), bucket.get(1), bucket.get(2)));
    }

    @Test
    void orderedRollbackPreservesBucketOrderAcrossSimulateAndMultiStep()
    {
        StackHandler handler = new StackHandler(4);
        TestStackKey a = TestStackKey.of("wood_a", 64L);
        TestStackKey b = TestStackKey.of("wood_b", 64L);
        TestStackKey c = TestStackKey.of("wood_c", 64L);
        TestStackKey d = TestStackKey.of("wood_d", 64L);

        Tx.commitVoid(tx -> {
            handler.setStackDirectly(0, a, 10L, tx);
            handler.setStackDirectly(1, b, 10L, tx);
            handler.setStackDirectly(2, c, 10L, tx);
        });

        // 1) 模拟抽空槽位 0 后，类型桶必须恢复为 [0, 1, 2]，而非 [2, 1, 0]
        KeyAmount sim = Tx.simulate(tx -> handler.extract(0, 10L, tx));
        assertEquals(a, sim.key());
        var typeBucket = handler.getBucket(TestStackKey.TYPE_ID).orElseThrow();
        assertArrayEquals(new int[]{0, 1, 2}, typeBucket.toIntArray());
        assertArrayEquals(new int[]{3}, handler.getBucket(EmptyStackKey.INSTANCE).orElseThrow().toIntArray());

        // 2) 多步连锁改动（抽空 0、抽空 2、在 0 放入 d、用 d 替换 1）回滚后全部桶顺序精确还原
        try (Tx multi = Tx.openRoot())
        {
            handler.extract(0, 10L, multi);
            handler.extract(2, 10L, multi);
            handler.insert(0, d, 5L, multi);
            handler.setStackDirectly(1, d, 7L, multi);
        }
        typeBucket = handler.getBucket(TestStackKey.TYPE_ID).orElseThrow();
        assertArrayEquals(new int[]{0, 1, 2}, typeBucket.toIntArray());
        assertArrayEquals(new int[]{3}, handler.getBucket(EmptyStackKey.INSTANCE).orElseThrow().toIntArray());
        assertEquals(a, handler.getKeyBySlot(0));
        assertEquals(b, handler.getKeyBySlot(1));
        assertEquals(c, handler.getKeyBySlot(2));
        assertEquals(EmptyStackKey.INSTANCE, handler.getKeyBySlot(3));
    }

    @Test
    void unorderedDrainAndRefillInSameTxPreservesTimestamps()
    {
        AtomicInteger onChangeCount = new AtomicInteger();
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

        TestStackKey a = TestStackKey.of("quartz");
        Tx.commitVoid(tx -> handler.insert(a, 10L, tx));
        assertEquals(1010L, handler.getCreationTime(a));
        assertEquals(1010L, handler.getLastModifiedTime(a));

        // 1) 同事务 10 -> 0 -> 4：保留原 creationTime，更新 lastModifiedTime
        onChangeCount.set(0);
        Tx.commitVoid(tx -> {
            assertEquals(10L, handler.extract(a, 10L, false, tx).amount());
            assertEquals(4L, handler.insert(a, 4L, tx));
        });
        assertEquals(1, onChangeCount.get());
        assertEquals(1010L, handler.getCreationTime(a));
        assertEquals(1020L, handler.getLastModifiedTime(a));

        // 2) 同事务 4 -> 0 -> 4：原 creationTime 与 lastModifiedTime 均保留，且零变更通知
        onChangeCount.set(0);
        Tx.commitVoid(tx -> {
            assertEquals(4L, handler.extract(a, 4L, false, tx).amount());
            assertEquals(4L, handler.insert(a, 4L, tx));
        });
        assertEquals(0, onChangeCount.get());
        assertEquals(1010L, handler.getCreationTime(a));
        assertEquals(1020L, handler.getLastModifiedTime(a));
    }

    @Test
    void largeSameFuzzyGroupClearAndRollbackRemainLinearAndPreserveOrder()
    {
        UnorderedStackHandlerRemoveZero handler = new UnorderedStackHandlerRemoveZero(
                AbstractUnorderedStackHandler.UiTimestampPolicy.NONE);
        final int count = 10_000;
        TestStackKey[] keys = new TestStackKey[count];
        Tx.commitVoid(tx -> {
            for (int i = 0; i < count; i++)
            {
                keys[i] = TestStackKey.of("enchanted_book", "v" + i);
                handler.insert(keys[i], 10L, tx);
            }
        });

        long startNs = System.nanoTime();
        // 1) 模拟从中间连续移除多个变体并回滚
        try (Tx sim = Tx.openRoot())
        {
            handler.extract(keys[5_000], 10L, false, sim);
            handler.extract(keys[0], 10L, false, sim);
            handler.extract(keys[9_999], 10L, false, sim);
            handler.extract(keys[5_001], 10L, false, sim);
        }
        // 2) 模拟清空 10000 个同组变体并回滚（O(V)，不再是 O(V^2)）
        try (Tx clearSim = Tx.openRoot())
        {
            handler.clearStorage(clearSim);
            assertTrue(handler.isEmpty());
        }
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;

        assertEquals(count, handler.getSlots());
        List<KeyAmount> matches = handler.getFuzzyMatches(keys[0]);
        assertEquals(count, matches.size());
        assertEquals(keys[0], matches.get(0).key());
        assertEquals(keys[5_000], matches.get(5_000).key());
        assertEquals(keys[9_999], matches.get(9_999).key());
        assertTrue(elapsedMs < 1_000L, "Expected O(V) clear/rollback for 10k same-group variants, took " + elapsedMs + " ms");
    }

    @Test
    void directSetBypassesLimitsSupportsSilentNonTxAndBlocksDuringActiveTx()
    {
        AtomicInteger onChangeCount = new AtomicInteger();
        AtomicInteger anyCount = new AtomicInteger();
        List<String> deltas = new ArrayList<>();

        UnorderedStackHandlerRemoveZero handler = new UnorderedStackHandlerRemoveZero(
                AbstractUnorderedStackHandler.UiTimestampPolicy.NONE, 10L, 1)
        {
            @Override
            public void onChange()
            {
                onChangeCount.incrementAndGet();
                super.onChange();
            }
        };
        Object owner = new Object();
        handler.subscribeAny(owner, anyCount::incrementAndGet);
        handler.subscribeDelta(owner, (k, ins, changed, nowAmt) -> deltas.add((ins ? "+" : "-") + changed + "=>" + nowAmt + ":" + k));

        TestStackKey a = TestStackKey.of("direct_a");
        TestStackKey b = TestStackKey.of("direct_b");

        // 1) 非事务 notify=false：不受 slotCapacity(10) 与 slotMaxSize(1) 限制，且不触发任何事件
        assertEquals(50L, handler.setAmountByKey(a, 50L, false));
        assertEquals(80L, handler.setAmountByKey(b, 80L, false));
        assertEquals(50L, handler.getAmountByKey(a));
        assertEquals(80L, handler.getAmountByKey(b));
        assertEquals(2, handler.getSlots());
        assertEquals(0, onChangeCount.get());
        assertEquals(0, anyCount.get());
        assertTrue(deltas.isEmpty());

        // 2) 非事务 notify=true：触发增量事件（携带 changedAmount 与 newAmount），不误触 anyListener
        assertEquals(30L, handler.setAmountByKey(a, 30L, true));
        assertEquals(1, onChangeCount.get());
        assertEquals(0, anyCount.get());
        assertEquals(List.of("-20=>30:" + a), deltas);

        // 3) 事务版 setAmountByKey 同样不受容量与种类上限限制，且可回滚
        deltas.clear();
        TestStackKey c = TestStackKey.of("direct_c");
        try (Tx sim = Tx.openRoot())
        {
            assertEquals(999L, handler.setAmountByKey(c, 999L, sim));
            assertEquals(999L, handler.getAmountByKey(c));
            // 活跃未提交事务期间禁止非事务直写
            assertThrows(IllegalStateException.class, () -> handler.setAmountByKey(a, 1L, false));
            assertThrows(IllegalStateException.class, () -> handler.setStackDirectly(0, a, 1L, false));
        }
        assertFalse(handler.hasStack(c));
        assertEquals(30L, handler.getAmountByKey(a));
        assertTrue(deltas.isEmpty());

        // 4) 有序 StackHandler 非事务直写 notify 开关与活跃事务防护
        AtomicInteger orderedChanges = new AtomicInteger();
        StackHandler ordered = new StackHandler(2)
        {
            @Override
            public void onChange()
            {
                orderedChanges.incrementAndGet();
            }
        };
        ordered.setStackDirectly(0, a, 500L, false);
        assertEquals(0, orderedChanges.get());
        assertEquals(500L, ordered.getAmountBySlot(0));
        ordered.setStackDirectly(1, b, 200L, true);
        assertEquals(1, orderedChanges.get());
        try (Tx tx = Tx.openRoot())
        {
            ordered.setStackDirectly(0, a, 10L, tx);
            assertThrows(IllegalStateException.class, () -> ordered.setStackDirectly(0, a, 1L, false));
        }
        assertEquals(500L, ordered.getAmountBySlot(0));
    }

    @Test
    void emptyKeyRejectedAndCrossKeyDirectReplaceNotifiesAtomically()
    {
        // 1) REMOVE_ON_ZERO 与 KEEP_ZERO 均拒绝将 EmptyStackKey 写入存储
        UnorderedStackHandlerKeepZero keepZero = new UnorderedStackHandlerKeepZero(
                AbstractUnorderedStackHandler.UiTimestampPolicy.NONE);
        TestStackKey a = TestStackKey.of("cross_a");
        TestStackKey b = TestStackKey.of("cross_b");
        keepZero.setAmountByKey(a, 10L, false);
        assertEquals(0L, keepZero.setAmountByKey(EmptyStackKey.INSTANCE, 10L, false));
        assertEquals(0L, Tx.runLong(false, tx -> keepZero.setAmountByKey(EmptyStackKey.INSTANCE, 10L, tx)));
        keepZero.setStackDirectly(0, EmptyStackKey.INSTANCE, 0L, false);
        assertFalse(keepZero.hasStack(EmptyStackKey.INSTANCE));
        assertEquals(1, keepZero.getSlots());

        // 2) 非事务跨键替换：只触发 1 次 onChange，且首条 delta 触发时新键已经落盘（无半应用中间态）
        AtomicInteger onChangeCount = new AtomicInteger();
        List<String> deltas = new ArrayList<>();
        UnorderedStackHandlerRemoveZero handler = new UnorderedStackHandlerRemoveZero(
                AbstractUnorderedStackHandler.UiTimestampPolicy.NONE)
        {
            @Override
            public void onChange()
            {
                onChangeCount.incrementAndGet();
                super.onChange();
            }
        };
        handler.setAmountByKey(a, 10L, false);
        Object owner = new Object();
        handler.subscribeDelta(owner, (k, ins, changed, nowAmt) -> {
            assertEquals(25L, handler.getAmountByKey(b), "发出首条 delta 时新键应已完成落盘");
            deltas.add((ins ? "+" : "-") + changed + "=>" + nowAmt + ":" + k);
        });

        handler.setStackDirectly(0, b, 25L, true);
        assertEquals(1, onChangeCount.get());
        assertEquals(List.of("-10=>0:" + a, "+25=>25:" + b), deltas);

        // 3) 空存储执行 clearStorage(tx) 后同样拦截同事务内的非事务直写
        UnorderedStackHandlerRemoveZero emptyHandler = new UnorderedStackHandlerRemoveZero(
                AbstractUnorderedStackHandler.UiTimestampPolicy.NONE);
        try (Tx tx = Tx.openRoot())
        {
            emptyHandler.clearStorage(tx);
            assertThrows(IllegalStateException.class, () -> emptyHandler.setAmountByKey(a, 1L, false));
        }
    }
}
