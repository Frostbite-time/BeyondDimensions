package com.wintercogs.beyonddimensions.tx;

import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.api.storage.tx.TxContext;
import com.wintercogs.beyonddimensions.api.storage.tx.TxParticipant;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class TxTest
{
    private static final class IntJournal implements TxParticipant
    {
        int value = 0;
        final List<Integer> undo = new ArrayList<>();
        final AtomicInteger rootCommitCalls = new AtomicInteger();

        void set(int next, TxContext tx)
        {
            tx.enlist(this);
            undo.add(value);
            value = next;
        }

        @Override
        public int savepoint()
        {
            return undo.size();
        }

        @Override
        public void rollback(int mark)
        {
            for (int i = undo.size() - 1; i >= mark; i--)
            {
                value = undo.remove(i);
            }
        }

        @Override
        public void commitRoot()
        {
            undo.clear();
            rootCommitCalls.incrementAndGet();
        }
    }

    @Test
    void rootCommitAndAbort()
    {
        IntJournal p = new IntJournal();

        try (Tx tx = Tx.openRoot())
        {
            p.set(10, tx);
            p.set(25, tx);
            assertEquals(25, p.value);
            // 未 commit 自动回滚
        }
        assertEquals(0, p.value);
        assertEquals(0, p.rootCommitCalls.get());
        assertFalse(Tx.isActive());

        try (Tx tx = Tx.openRoot())
        {
            p.set(42, tx);
            tx.commit();
        }
        assertEquals(42, p.value);
        assertEquals(1, p.rootCommitCalls.get());
        assertFalse(Tx.isActive());
    }

    @Test
    void threeLevelNestedSavepointMergeAndSingleCommitRoot()
    {
        IntJournal p = new IntJournal();
        IntJournal q = new IntJournal();

        try (Tx root = Tx.openRoot())
        {
            p.set(1, root);

            try (Tx mid = root.openNested())
            {
                // mid 不触碰 p，只有 leaf 触碰 p 和 q
                try (Tx leaf = mid.openNested())
                {
                    p.set(2, leaf);
                    q.set(100, leaf);
                    leaf.commit();
                }
                assertEquals(2, p.value);
                assertEquals(100, q.value);
                // mid 不提交：必须精确回滚 leaf 对 p(->1) 和 q(->0) 的改动，保留 root 的 p=1
            }
            assertEquals(1, p.value);
            assertEquals(0, q.value);

            try (Tx mid2 = root.openNested())
            {
                try (Tx leaf2 = mid2.openNested())
                {
                    p.set(7, leaf2);
                    q.set(99, leaf2);
                    leaf2.commit();
                }
                mid2.commit();
            }
            assertEquals(7, p.value);
            assertEquals(99, q.value);
            assertEquals(0, p.rootCommitCalls.get());
            assertEquals(0, q.rootCommitCalls.get());

            root.commit();
        }

        assertEquals(7, p.value);
        assertEquals(99, q.value);
        // 即使跨多层重复登记，commitRoot 严格只触发一次
        assertEquals(1, p.rootCommitCalls.get());
        assertEquals(1, q.rootCommitCalls.get());
        assertFalse(Tx.isActive());
    }

    @Test
    void deferredEffectsRunAfterRootCommitAndAllowNewRootTransaction()
    {
        IntJournal p = new IntJournal();
        List<String> order = new ArrayList<>();

        TxParticipant tracker = new TxParticipant()
        {
            @Override
            public int savepoint()
            {
                return 0;
            }

            @Override
            public void rollback(int mark)
            {
            }

            @Override
            public void commitRoot()
            {
                order.add("commitRoot");
            }
        };

        try (Tx root = Tx.openRoot())
        {
            root.enlist(tracker);
            root.deferEffect(() -> order.add("effect-root"));

            try (Tx aborted = root.openNested())
            {
                aborted.deferEffect(() -> order.add("effect-aborted"));
            }

            try (Tx committed = root.openNested())
            {
                committed.deferEffect(() -> {
                    order.add("effect-child");
                    assertFalse(Tx.isActive(), "deferEffect 执行时根事务应已退出活跃态");
                    try (Tx followUp = Tx.openRoot())
                    {
                        p.set(777, followUp);
                        followUp.commit();
                    }
                });
                committed.commit();
            }

            assertTrue(order.isEmpty());
            root.commit();
        }

        assertEquals(List.of("commitRoot", "effect-root", "effect-child"), order);
        assertEquals(777, p.value);
        assertFalse(Tx.isActive());
    }

    @Test
    void lifecycleGuardsAndExceptionRollback()
    {
        IntJournal p = new IntJournal();

        assertThrows(IllegalStateException.class, () -> {
            try (Tx root = Tx.openRoot())
            {
                Tx.openRoot(); // 禁止在活跃事务内再开根事务
            }
        });
        assertFalse(Tx.isActive());

        // 异常抛出时自动回滚并清理线程栈
        assertThrows(RuntimeException.class, () -> {
            try (Tx root = Tx.openRoot())
            {
                p.set(123, root);
                throw new RuntimeException("boom");
            }
        });
        assertEquals(0, p.value);
        assertFalse(Tx.isActive());

        // 子事务未关闭时尝试提交父事务必须抛异常
        try (Tx root = Tx.openRoot())
        {
            Tx child = root.openNested();
            assertThrows(IllegalStateException.class, root::commit);
            child.close();
        }
        assertFalse(Tx.isActive());

        // openOrNested 可安全嵌套
        int result = Tx.runInt(false, outer -> {
            p.set(10, outer);
            int sim = Tx.runInt(true, inner -> {
                p.set(999, inner);
                return p.value;
            });
            assertEquals(999, sim);
            assertEquals(10, p.value);
            return p.value;
        });
        assertEquals(10, result);
        assertEquals(10, p.value);
        assertEquals(1, p.rootCommitCalls.get());
    }

    @Test
    void closingCommittedTxDoesNotAbortSubsequentRootOrNestedTx()
    {
        IntJournal p = new IntJournal();

        // 1) 同深度先 commit 再在 try 块结束前开启新根事务：旧句柄自动 close() 不得误伤新事务
        Tx next;
        try (Tx first = Tx.openRoot())
        {
            p.set(10, first);
            first.commit();

            next = Tx.openRoot();
            p.set(42, next);
        }
        assertTrue(next.isOpen(), "first 自动 close() 不应关闭后续开启的 next");
        assertEquals(42, p.value);
        try (Tx ignored = next)
        {
            next.commit();
        }
        assertFalse(next.isOpen());
        assertEquals(42, p.value);
        assertEquals(2, p.rootCommitCalls.get());
        assertFalse(Tx.isActive());

        // 2) 嵌套事务同深度同样隔离
        try (Tx root = Tx.openRoot())
        {
            Tx nextChild;
            try (Tx firstChild = root.openNested())
            {
                p.set(100, firstChild);
                firstChild.commit();

                nextChild = root.openNested();
                p.set(200, nextChild);
            }
            assertTrue(nextChild.isOpen());
            assertEquals(200, p.value);
            nextChild.commit();
            nextChild.close();
            root.commit();
        }
        assertEquals(200, p.value);
        assertFalse(Tx.isActive());
    }
}
