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
        KeyAmount simLeft = Tx.simulate(tx -> storage.insert(ore, 7L, tx));
        assertEquals(4L, simLeft.amount());
        assertTrue(storage.isEmpty(), "模拟回滚后存储必须保持为空");
        assertEquals(0, effectRuns.get(), "模拟回滚后 StorageEffect 绝不能运行");

        // 2. 嵌套子事务提交但外层回滚：所有产物与 Effect 必须全部撤销
        try (Tx outer = Tx.openRoot())
        {
            try (Tx inner = outer.openNested())
            {
                KeyAmount left = storage.insert(ore, 7L, inner);
                assertEquals(4L, left.amount());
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
        KeyAmount committedLeft = Tx.commit(tx -> storage.insert(ore, 7L, tx));
        assertEquals(4L, committedLeft.amount());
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
            KeyAmount simLeft = Tx.simulate(tx -> storage.insert(input, 7L, tx));
            assertEquals(4L, simLeft.amount());
            assertEquals(8L, storage.getStackByKey(cost).amount());
            assertTrue(storage.getStackByKey(output).isEmpty());

            KeyAmount left = Tx.commit(tx -> storage.insert(input, amount, tx));
            assertEquals(0L, left.amount());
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
        KeyAmount left = Tx.commit(tx -> storage.insert(bad, 5L, tx));
        assertEquals(5L, left.amount());
        assertTrue(storage.isEmpty());
    }
}
