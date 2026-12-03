package com.wintercogs.beyonddimensions.tx;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.dimensionnet.rule.ExtractPlan;
import com.wintercogs.beyonddimensions.api.dimensionnet.rule.InsertPlan;
import com.wintercogs.beyonddimensions.api.dimensionnet.rule.UnifiedStorageRules;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.ordered.StackHandler;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.util.ResourceTransfer;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class UnifiedStorageRulesTxTest
{
    private final List<ResourceLocation> registeredInsertRules = new ArrayList<>();
    private final List<ResourceLocation> registeredExtractRules = new ArrayList<>();

    @BeforeAll
    static void registerKeys()
    {
        TestStackKey.ensureRegistered();
    }

    @AfterEach
    void cleanupRules()
    {
        registeredInsertRules.forEach(UnifiedStorageRules::removeInsert);
        registeredExtractRules.forEach(UnifiedStorageRules::removeExtract);
        registeredInsertRules.clear();
        registeredExtractRules.clear();
    }

    private void addInsertRule(ResourceLocation id, IStackKey<?> key, com.wintercogs.beyonddimensions.api.dimensionnet.rule.InsertRule rule)
    {
        UnifiedStorageRules.insert(id, key, rule);
        registeredInsertRules.add(id);
    }

    private void addExtractRule(ResourceLocation id, IStackKey<?> key, com.wintercogs.beyonddimensions.api.dimensionnet.rule.ExtractRule rule)
    {
        UnifiedStorageRules.extract(id, key, rule);
        registeredExtractRules.add(id);
    }

    @Test
    void ruleConversionBinaryFitDeferredEffectAndNestedRollback()
    {
        DimensionsNet net = new DimensionsNet(true);
        UnifiedStorage storage = net.getUnifiedStorage();
        storage.setSlotCapacity(10L);

        TestStackKey ore = TestStackKey.of("ore");
        TestStackKey ingot = TestStackKey.of("ingot");
        TestStackKey slag = TestStackKey.of("slag");
        TestStackKey bonus = TestStackKey.of("bonus");

        AtomicInteger effectRuns = new AtomicInteger();
        ResourceLocation ruleId = ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "ore_smelt");
        addInsertRule(ruleId, ore, req -> InsertPlan.convert()
                .add(ingot, 3L)
                .add(slag, 1L)
                .onCommit((r, done) -> {
                    effectRuns.incrementAndGet();
                    // 根提交后执行 Effect 时，可自由开启新事务操作存储
                    Tx.commitVoid(t -> storage.insert(bonus, done, t));
                }));

        // 1. 模拟插入 7 个 ore：每个转换为 3 ingot + 1 slag，容量只够接收 3 个 ore
        long simInserted = Tx.runLong(true, tx -> storage.insert(ore, 7L, tx));
        assertEquals(3L, simInserted);
        assertTrue(storage.isEmpty(), "模拟回滚后存储必须保持为空");
        assertEquals(0, effectRuns.get(), "模拟回滚后 StorageEffect 绝不能运行");

        // 2. 嵌套子事务提交但外层回滚：所有产物与 Effect 必须全部撤销
        try (Tx outer = Tx.openRoot())
        {
            try (Tx inner = outer.openNested())
            {
                long inserted = storage.insert(ore, 7L, inner);
                assertEquals(3L, inserted);
                assertEquals(9L, storage.getStackByKey(ingot).amount());
                assertEquals(3L, storage.getStackByKey(slag).amount());
                inner.commit();
            }
            assertEquals(0, effectRuns.get(), "外层未提交前 Effect 不可运行");
            // outer 不提交 -> 整体回滚
        }
        assertTrue(storage.isEmpty());
        assertEquals(0, effectRuns.get());

        // 3. 根事务提交：应成功接收 3 个 ore -> 9 ingot + 3 slag，且 Effect 追加 3 bonus
        long committedInserted = Tx.runLong(false, tx -> storage.insert(ore, 7L, tx));
        assertEquals(3L, committedInserted);
        assertEquals(0L, storage.getStackByKey(ore).amount());
        assertEquals(9L, storage.getStackByKey(ingot).amount());
        assertEquals(3L, storage.getStackByKey(slag).amount());
        assertEquals(3L, storage.getStackByKey(bonus).amount());
        assertEquals(1, effectRuns.get());
    }

    @Test
    void conversionAcceptsEverySmallerRequestAfterSimulation()
    {
        TestStackKey input = TestStackKey.of("conversion_input");
        TestStackKey output = TestStackKey.of("conversion_output");
        TestStackKey cost = TestStackKey.of("conversion_cost");
        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "per_item_conversion"), input,
                req -> InsertPlan.convert().add(output, 3L).take(cost, 2L));

        for (long amount : new long[] {1L, 2L, 3L})
        {
            UnifiedStorage storage = new DimensionsNet(true).getUnifiedStorage();
            storage.setSlotCapacity(10L);
            Tx.commitVoid(tx -> storage.insert(cost, 8L, tx));

            // 模拟最多接收 3 个；实际请求其中任意更小数量都必须完整接收，且按实际数量扣费
            long simInserted = Tx.runLong(true, tx -> storage.insert(input, 7L, tx));
            assertEquals(3L, simInserted);
            assertEquals(8L, storage.getStackByKey(cost).amount());
            assertTrue(storage.getStackByKey(output).isEmpty());

            long inserted = Tx.runLong(false, tx -> storage.insert(input, amount, tx));
            assertEquals(amount, inserted);
            assertEquals(3L * amount, storage.getStackByKey(output).amount());
            assertEquals(8L - 2L * amount, storage.getStackByKey(cost).amount());
            assertEquals(0L, storage.getStackByKey(input).amount());
        }
    }

    @Test
    void extractRuleWithTaxAndAtomicTransferAvoidsRestoreLoop()
    {
        DimensionsNet net = new DimensionsNet(true);
        UnifiedStorage storage = net.getUnifiedStorage();
        StackHandler target = new StackHandler(1); // 仅 1 格，最大堆叠 10

        TestStackKey gem = TestStackKey.of("gem", 10L);
        TestStackKey tax = TestStackKey.of("tax");
        AtomicInteger reinsertRuleHits = new AtomicInteger();

        Tx.commitVoid(tx -> {
            storage.insert(gem, 30L, tx);
            storage.insert(tax, 100L, tx);
        });

        // 提取 1 个 gem 需额外扣除 2 个 tax
        addExtractRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "gem_tax"), gem,
                req -> ExtractPlan.allow().take(tax, 2L));
        // 若被误触发“先扣再插回”，这个插入规则会立刻记数
        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "gem_watch"), gem,
                req -> {
                    reinsertRuleHits.incrementAndGet();
                    return InsertPlan.store();
                });

        // 试图搬运 25 个 gem，但 target 只能装 10 个
        KeyAmount moved = Tx.commit(tx -> ResourceTransfer.move(storage, target, gem, 25L, false, tx));

        assertEquals(10L, moved.amount());
        assertEquals(10L, target.getStackBySlot(0).amount());
        assertEquals(20L, storage.getStackByKey(gem).amount());
        assertEquals(80L, storage.getStackByKey(tax).amount(), "只应按实际转出的 10 个 gem 扣 20 个 tax");
        assertEquals(0, reinsertRuleHits.get(), "嵌套事务回滚重试，不应触发源端插入规则");
    }

    @Test
    void mutatingStorageInsideRulePlanIsRejectedCleanly()
    {
        DimensionsNet net = new DimensionsNet(true);
        UnifiedStorage storage = net.getUnifiedStorage();
        TestStackKey bad = TestStackKey.of("bad");
        TestStackKey side = TestStackKey.of("side");

        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "illegal_plan"), bad, req -> {
            // 违规在 plan 期间直接修改存储
            Tx.commitVoid(tx -> storage.insert(side, 1L, tx));
            return InsertPlan.store();
        });

        // StorageTransaction 会捕获 RuntimeException 并作废本次操作
        long inserted = Tx.runLong(false, tx -> storage.insert(bad, 5L, tx));
        assertEquals(0L, inserted);
        assertTrue(storage.isEmpty());
    }

    @Test
    void multiStepChainAndDiamondSharedLimitAndEffects()
    {
        DimensionsNet net = new DimensionsNet(true);
        UnifiedStorage storage = net.getUnifiedStorage();

        TestStackKey a = TestStackKey.of("chain_a");
        TestStackKey b = TestStackKey.of("chain_b");
        TestStackKey c = TestStackKey.of("chain_c");
        TestStackKey d = TestStackKey.of("chain_d");
        TestStackKey shared = TestStackKey.of("chain_shared");
        TestStackKey energy = TestStackKey.of("chain_energy");

        Tx.commitVoid(tx -> storage.insert(energy, 1050L, tx));

        List<String> effectLog = new ArrayList<>();

        // A -> 2 B + 1 C, 扣 10 energy
        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "chain_a_rule"), a,
                req -> InsertPlan.convert()
                        .add(b, 2L)
                        .add(c, 1L)
                        .take(energy, 10L)
                        .onCommit((r, done) -> effectLog.add("A:" + done)));
        // B -> 1 shared + 3 D
        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "chain_b_rule"), b,
                req -> InsertPlan.convert()
                        .add(shared, 1L)
                        .add(d, 3L)
                        .onCommit((r, done) -> effectLog.add("B:" + done)));
        // C -> 2 shared
        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "chain_c_rule"), c,
                req -> InsertPlan.convert()
                        .add(shared, 2L)
                        .onCommit((r, done) -> effectLog.add("C:" + done)));
        // shared 单次流经本规则最多 12 个；A 每 1 单位产生 (2*1 + 1*2) = 4 个 shared -> 最多 3 个 A
        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "chain_shared_limit"), shared,
                req -> InsertPlan.store().limit(12L));
        // energy 至少保留 1000 -> 可扣 50 -> 最多 5 个 A；受 shared 上限收紧到 3 个 A
        addExtractRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "chain_energy_reserve"), energy,
                req -> ExtractPlan.allow().keepAtLeast(req.key(), 1000L));

        long simInserted = Tx.runLong(true, tx -> storage.insert(a, 10L, tx));
        assertEquals(3L, simInserted);
        assertEquals(1050L, storage.getStackByKey(energy).amount());
        assertTrue(effectLog.isEmpty());

        long inserted = Tx.runLong(false, tx -> storage.insert(a, 10L, tx));
        assertEquals(3L, inserted);
        assertEquals(0L, storage.getStackByKey(a).amount());
        assertEquals(0L, storage.getStackByKey(b).amount());
        assertEquals(0L, storage.getStackByKey(c).amount());
        assertEquals(12L, storage.getStackByKey(shared).amount());
        assertEquals(18L, storage.getStackByKey(d).amount());
        assertEquals(1020L, storage.getStackByKey(energy).amount());
        assertEquals(List.of("B:6", "C:3", "A:3"), effectLog);
    }

    @Test
    void slotMaxSizeDoesNotBreakMonotonicityWhenTakeEmptiesExistingKey()
    {
        TestStackKey x = TestStackKey.of("slot_x");
        TestStackKey a = TestStackKey.of("slot_a");
        TestStackKey b = TestStackKey.of("slot_b");
        TestStackKey c = TestStackKey.of("slot_c");

        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "swap_slot_rule"), x,
                req -> InsertPlan.convert().take(a, 1L).add(c, 1L));

        // 种类已满（2/2）：即使请求 10 恰好能把 a 扣空，也不能借同次操作释槽挤入新键 c，1..10 一致拒绝
        for (long reqAmount : new long[] {1L, 5L, 9L, 10L})
        {
            UnifiedStorage storage = new DimensionsNet(true).getUnifiedStorage();
            storage.setSlotMaxSize(2);
            Tx.commitVoid(tx -> {
                storage.insert(a, 10L, tx);
                storage.insert(b, 10L, tx);
            });

            long inserted = Tx.runLong(false, tx -> storage.insert(x, reqAmount, tx));
            assertEquals(0L, inserted, "种类已满时请求 " + reqAmount + " 应保持单调一致地拒收");
            assertEquals(10L, storage.getStackByKey(a).amount());
            assertEquals(0L, storage.getStackByKey(c).amount());
        }
    }

    @Test
    void planningReadsInitialSnapshotAndPreventsIntermediateUnlock()
    {
        TestStackKey x = TestStackKey.of("snap_x");
        TestStackKey a = TestStackKey.of("snap_a");
        TestStackKey b = TestStackKey.of("snap_b");

        // 规则 1：每个 x 拆成 1 a + 1 b
        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "snap_unpack"), x,
                req -> InsertPlan.convert().add(a, 1L).add(b, 1L));
        // 规则 2：无论通过 stored(a) 还是绕路通过 net().getUnifiedStorage() 读，都应只看到初始值 5，不会因 k=5 临时涨到 10 而解锁
        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "snap_gate_b"), b,
                req -> {
                    long viaStored = req.stored(a);
                    long viaNet = req.net().getUnifiedStorage().getAmountByKey(a);
                    assertEquals(viaStored, viaNet);
                    return viaNet >= 10L ? InsertPlan.store() : InsertPlan.reject();
                });

        UnifiedStorage storage = new DimensionsNet(true).getUnifiedStorage();
        Tx.commitVoid(tx -> storage.insert(a, 5L, tx));

        for (long reqAmount : new long[] {1L, 4L, 5L, 10L})
        {
            long inserted = Tx.runLong(false, tx -> storage.insert(x, reqAmount, tx));
            assertEquals(0L, inserted);
            assertEquals(5L, storage.getStackByKey(a).amount());
            assertEquals(0L, storage.getStackByKey(b).amount());
        }
    }

    @Test
    void capStoredAndKeepAtLeastApplyToTotalOperationDeltaAndStayMonotonic()
    {
        TestStackKey e = TestStackKey.of("redline_e");

        // 规则 1：keepsInput 存 1 个 e（绕过规则 2），同时 add(e, 1) 走规则 2
        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "redline_dup"), e,
                req -> InsertPlan.store().add(e, 1L));
        // 规则 2：声明 e 的最终存量上限为 100（应约束整次操作对 e 的总写入 2k，而非仅流经规则 2 的 1k）
        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "redline_cap"), e,
                req -> InsertPlan.store().capStored(req.key(), 100L));
        // 提取保底 95：即使存在先加后减的规则，也不能借本批增量凑保底
        addExtractRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "redline_floor"), e,
                req -> ExtractPlan.allow().keepAtLeast(req.key(), 95L));

        UnifiedStorage storage = new DimensionsNet(true).getUnifiedStorage();
        Tx.commitVoid(tx -> storage.setAmountByKey(e, 90L, tx));

        // 初始 90，每 1 单位净写入 2 个 e，封顶 100 -> 最多接收 5 个
        long simInserted = Tx.runLong(true, tx -> storage.insert(e, 10L, tx));
        assertEquals(5L, simInserted);

        // 对 1..5 每一个更小请求都必须完整接收且保持单调连续
        for (long amount = 1L; amount <= 5L; amount++)
        {
            long reqAmount = amount;
            UnifiedStorage copy = new DimensionsNet(true).getUnifiedStorage();
            Tx.commitVoid(tx -> copy.setAmountByKey(e, 90L, tx));
            long inserted = Tx.runLong(false, tx -> copy.insert(e, reqAmount, tx));
            assertEquals(reqAmount, inserted);
            assertEquals(90L + 2L * reqAmount, copy.getStackByKey(e).amount());
        }

        // 存满 100 后提取：保底 95，最多交出 5 个，且 1..5 全部足量交出
        Tx.commitVoid(tx -> storage.setAmountByKey(e, 100L, tx));
        KeyAmount simExtracted = Tx.simulate(tx -> storage.extract(e, 20L, false, tx));
        assertEquals(5L, simExtracted.amount());
        for (long amount = 1L; amount <= 5L; amount++)
        {
            long reqAmount = amount;
            UnifiedStorage copy = new DimensionsNet(true).getUnifiedStorage();
            Tx.commitVoid(tx -> copy.setAmountByKey(e, 100L, tx));
            KeyAmount got = Tx.commit(tx -> copy.extract(e, reqAmount, false, tx));
            assertEquals(reqAmount, got.amount());
            assertEquals(100L - reqAmount, copy.getStackByKey(e).amount());
        }
    }

    @Test
    void bidirectionalSameKeyWithKeepAtLeastCannotBypassReserve()
    {
        TestStackKey x = TestStackKey.of("bidir_x");

        // 每存 1 个 x：存 1 + add 1（总增 2）再 take 1（触发保底 1000）
        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "bidir_insert"), x,
                req -> InsertPlan.store().add(x, 1L).take(x, 1L));
        addExtractRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "bidir_keep"), x,
                req -> ExtractPlan.allow().keepAtLeast(req.key(), 1000L));

        UnifiedStorage storage = new DimensionsNet(true).getUnifiedStorage();
        Tx.commitVoid(tx -> storage.setAmountByKey(x, 995L, tx));

        // 初始 995 < 保底 1000：无论请求 1、4、5、6 都一致拒收，不再出现“存 5 成功、存 4 失败”
        for (long reqAmount : new long[] {1L, 4L, 5L, 6L})
        {
            long inserted = Tx.runLong(false, tx -> storage.insert(x, reqAmount, tx));
            assertEquals(0L, inserted);
            assertEquals(995L, storage.getStackByKey(x).amount());
        }

        // 初始 1005 > 保底 1000：可用扣减量 5 -> 最多 5，且 1..5 全部可完整接收（净 +amount）
        Tx.commitVoid(tx -> storage.setAmountByKey(x, 1005L, tx));
        assertEquals(5L, Tx.runLong(true, tx -> storage.insert(x, 10L, tx)));
        for (long amount = 1L; amount <= 5L; amount++)
        {
            long reqAmount = amount;
            UnifiedStorage copy = new DimensionsNet(true).getUnifiedStorage();
            Tx.commitVoid(tx -> copy.setAmountByKey(x, 1005L, tx));
            long inserted = Tx.runLong(false, tx -> copy.insert(x, reqAmount, tx));
            assertEquals(reqAmount, inserted);
            assertEquals(1005L + reqAmount, copy.getStackByKey(x).amount());
        }
    }

    @Test
    void emptyUnifiedStorageIgnoresDirectWrites()
    {
        UnifiedStorage empty = UnifiedStorage.getEmpty();
        TestStackKey a = TestStackKey.of("empty_a");

        empty.setSlotCapacity(1000L);
        empty.setSlotMaxSize(100);
        assertEquals(0L, empty.getSlotCapacity());
        assertEquals(0, empty.getSlotMaxSize());

        assertEquals(0L, Tx.runLong(false, tx -> empty.insert(a, 10L, tx)));
        assertEquals(0L, empty.setAmountByKey(a, 100L, false));
        assertEquals(0L, empty.setAmountByKey(a, 100L, true));
        assertEquals(0L, Tx.runLong(false, tx -> empty.setAmountByKey(a, 100L, tx)));
        empty.setStackDirectly(0, a, 100L, false);
        Tx.commitVoid(tx -> empty.setStackDirectly(0, a, 100L, tx));

        assertTrue(empty.isEmpty());
        assertEquals(0L, empty.getAmountByKey(a));
    }

    @Test
    void overSlotMaxSizeStillAllowsInsertingExistingKeyThroughRules()
    {
        TestStackKey a = TestStackKey.of("over_a");
        TestStackKey b = TestStackKey.of("over_b");
        TestStackKey c = TestStackKey.of("over_c");
        TestStackKey d = TestStackKey.of("over_d");

        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "over_allow_a"), a,
                req -> InsertPlan.store());
        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "over_allow_d"), d,
                req -> InsertPlan.store());

        UnifiedStorage storage = new DimensionsNet(true).getUnifiedStorage();
        storage.setSlotMaxSize(2);
        // 模拟合网或无限制直写后，当前种类数 3 > slotMaxSize 2
        storage.setAmountByKey(a, 10L, false);
        storage.setAmountByKey(b, 10L, false);
        storage.setAmountByKey(c, 10L, false);
        assertEquals(3, storage.getSlots());

        // 已存在键 a 经规则存入应放行（newKeyCount == 0）
        long insertedA = Tx.runLong(false, tx -> storage.insert(a, 5L, tx));
        assertEquals(5L, insertedA);
        assertEquals(15L, storage.getAmountByKey(a));

        // 不存在的新键 d 经规则存入仍应被 slotMaxSize 拒收
        long insertedD = Tx.runLong(false, tx -> storage.insert(d, 5L, tx));
        assertEquals(0L, insertedD);
        assertFalse(storage.hasStack(d));
    }

    @Test
    void mutatingConfigDuringRulePlanIsRejectedCleanly()
    {
        UnifiedStorage storage = new DimensionsNet(true).getUnifiedStorage();
        TestStackKey badCap = TestStackKey.of("bad_cap");
        TestStackKey badMax = TestStackKey.of("bad_max");

        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "illegal_cap"), badCap, req -> {
            storage.setSlotCapacity(10L);
            return InsertPlan.store();
        });
        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "illegal_max"), badMax, req -> {
            storage.setSlotMaxSize(1);
            return InsertPlan.store();
        });

        assertEquals(0L, Tx.runLong(false, tx -> storage.insert(badCap, 5L, tx)));
        assertEquals(0L, Tx.runLong(false, tx -> storage.insert(badMax, 5L, tx)));
        assertEquals(Long.MAX_VALUE, storage.getSlotCapacity());
        assertEquals(Integer.MAX_VALUE, storage.getSlotMaxSize());
    }

    @Test
    void capStoredAndKeepAtLeastCanTargetConvertOutputsAndTakeCostsDirectly()
    {
        TestStackKey bucket = TestStackKey.of("cap_water_bucket");
        TestStackKey water = TestStackKey.of("cap_water");
        TestStackKey emptyBucket = TestStackKey.of("cap_empty_bucket");
        TestStackKey item = TestStackKey.of("keep_item");
        TestStackKey energy = TestStackKey.of("keep_energy");

        // 转换规则直接限制产物 water 最多存到 3500，同时不限制直接存入 water
        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "unpack_bucket_capped"), bucket,
                req -> InsertPlan.convert()
                        .add(water, 1000L)
                        .add(emptyBucket, 1L)
                        .capStored(water, 3500L));
        // 提取规则直接限制伴随扣料 energy 至少保留 500
        addExtractRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "extract_keep_energy"), item,
                req -> ExtractPlan.allow()
                        .take(energy, 100L)
                        .keepAtLeast(energy, 500L));

        UnifiedStorage storage = new DimensionsNet(true).getUnifiedStorage();
        Tx.commitVoid(tx -> {
            storage.insert(water, 1000L, tx);
            storage.insert(item, 10L, tx);
            storage.insert(energy, 750L, tx);
        });

        // water 已有 1000，capStored(water, 3500) 余量 2500 -> 最多拆 2 个水桶（+2000 water, +2 emptyBucket）
        long bucketInserted = Tx.runLong(false, tx -> storage.insert(bucket, 5L, tx));
        assertEquals(2L, bucketInserted);
        assertEquals(3000L, storage.getAmountByKey(water));
        assertEquals(2L, storage.getAmountByKey(emptyBucket));
        // 直接存入 water 不受水桶规则的局部 capStored 限制
        assertEquals(5000L, Tx.runLong(false, tx -> storage.insert(water, 5000L, tx)));
        assertEquals(8000L, storage.getAmountByKey(water));

        // energy 已有 750，keepAtLeast(energy, 500) 可扣 250 -> 每提取 1 个 item 扣 100 -> 最多取 2 个 item
        KeyAmount gotItem = Tx.commit(tx -> storage.extract(item, 5L, false, tx));
        assertEquals(2L, gotItem.amount());
        assertEquals(8L, storage.getAmountByKey(item));
        assertEquals(550L, storage.getAmountByKey(energy));

        // InsertPlan.keepAtLeast：存入 diamond 每颗扣 100 energy，且保留至少 400 energy -> 可扣 150 -> 最多存 1 颗
        TestStackKey diamond = TestStackKey.of("keep_insert_diamond");
        addInsertRule(ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "insert_keep_energy"), diamond,
                req -> InsertPlan.store().take(energy, 100L).keepAtLeast(energy, 400L));
        long diamondInserted = Tx.runLong(false, tx -> storage.insert(diamond, 5L, tx));
        assertEquals(1L, diamondInserted);
        assertEquals(1L, storage.getAmountByKey(diamond));
        assertEquals(450L, storage.getAmountByKey(energy));
    }
}
