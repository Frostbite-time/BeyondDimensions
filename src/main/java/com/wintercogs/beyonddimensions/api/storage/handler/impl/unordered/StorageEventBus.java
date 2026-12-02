package com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered;

import com.wintercogs.beyonddimensions.BeyondDimensions;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered.AbstractUnorderedStackHandler.AnyChangeListener;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered.AbstractUnorderedStackHandler.DeltaListener;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered.AbstractUnorderedStackHandler.PentaConsumer;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * 存储实例级事件总线：每个存储实例各自持有独立的订阅表，变更只通知当前实例的订阅者。
 * <p>
 * 支持按宿主弱引用自动回收失效订阅，并提供抑制全量通知的增量广播作用域。
 */
final class StorageEventBus
{
    private static final class OwnerRef extends WeakReference<Object>
    {
        OwnerRef(Object owner, ReferenceQueue<Object> queue)
        {
            super(owner, queue);
        }
    }

    private record Entry<L>(OwnerRef ownerRef, L listener)
    {
    }

    private final CopyOnWriteArrayList<Entry<AnyChangeListener>> anyListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Entry<DeltaListener>> deltaListeners = new CopyOnWriteArrayList<>();
    private final ReferenceQueue<Object> refQueue = new ReferenceQueue<>();
    private int suppressAnyDepth = 0;

    boolean hasAnyListeners()
    {
        return !anyListeners.isEmpty();
    }

    boolean hasDeltaListeners()
    {
        return !deltaListeners.isEmpty();
    }

    AutoCloseable subscribeAny(Object owner, AnyChangeListener listener)
    {
        if (owner == null || listener == null) throw new IllegalArgumentException();
        drainDeadRefs();
        Entry<AnyChangeListener> entry = new Entry<>(new OwnerRef(owner, refQueue), listener);
        anyListeners.add(entry);
        return () -> anyListeners.remove(entry);
    }

    AutoCloseable subscribeDelta(Object owner, DeltaListener listener)
    {
        if (owner == null || listener == null) throw new IllegalArgumentException();
        drainDeadRefs();
        Entry<DeltaListener> entry = new Entry<>(new OwnerRef(owner, refQueue), listener);
        deltaListeners.add(entry);
        return () -> deltaListeners.remove(entry);
    }

    <T> AutoCloseable subscribeAnyWeak(T owner, Consumer<T> onAny)
    {
        if (owner == null || onAny == null) throw new IllegalArgumentException();
        drainDeadRefs();
        OwnerRef ref = new OwnerRef(owner, refQueue);
        Entry<AnyChangeListener> entry = new Entry<>(ref, () -> {
            @SuppressWarnings("unchecked") T target = (T) ref.get();
            if (target != null) onAny.accept(target);
            else drainDeadRefs();
        });
        anyListeners.add(entry);
        return () -> anyListeners.remove(entry);
    }

    <T> AutoCloseable subscribeDeltaWeak(T owner, PentaConsumer<T, IStackKey<?>, Boolean, Long, Long> onDelta)
    {
        if (owner == null || onDelta == null) throw new IllegalArgumentException();
        drainDeadRefs();
        OwnerRef ref = new OwnerRef(owner, refQueue);
        Entry<DeltaListener> entry = new Entry<>(ref, (key, insert, changedAmount, newAmount) -> {
            @SuppressWarnings("unchecked") T target = (T) ref.get();
            if (target != null) onDelta.accept(target, key, insert, changedAmount, newAmount);
            else drainDeadRefs();
        });
        deltaListeners.add(entry);
        return () -> deltaListeners.remove(entry);
    }

    /**
     * 开启全量变更通知抑制作用域（可嵌套）：用于执行 {@code owner.onChange()} 脏标记等副作用，同时避免与增量通知重复触发 {@code anyListeners}。
     */
    void beginSuppressAny()
    {
        suppressAnyDepth++;
    }

    void endSuppressAny()
    {
        suppressAnyDepth = Math.max(0, suppressAnyDepth - 1);
    }

    void fireAny()
    {
        if (suppressAnyDepth > 0 || anyListeners.isEmpty()) return;
        drainDeadRefs();
        for (Entry<AnyChangeListener> entry : anyListeners)
        {
            try
            {
                entry.listener().onAnyChange();
            }
            catch (RuntimeException ex)
            {
                BeyondDimensions.LOGGER.error("Storage any-change listener threw an exception", ex);
            }
        }
    }

    void fireDelta(IStackKey<?> key, boolean insert, long changedAmount, long newAmount)
    {
        if (deltaListeners.isEmpty()) return;
        drainDeadRefs();
        for (Entry<DeltaListener> entry : deltaListeners)
        {
            try
            {
                entry.listener().onDelta(key, insert, changedAmount, newAmount);
            }
            catch (RuntimeException ex)
            {
                BeyondDimensions.LOGGER.error("Storage delta listener threw an exception for key {}", key, ex);
            }
        }
    }

    private void drainDeadRefs()
    {
        OwnerRef first = (OwnerRef) refQueue.poll();
        if (first == null) return;

        OwnerRef second = (OwnerRef) refQueue.poll();
        if (second == null)
        {
            anyListeners.removeIf(e -> e.ownerRef() == first);
            deltaListeners.removeIf(e -> e.ownerRef() == first);
            return;
        }

        ReferenceOpenHashSet<OwnerRef> dead = new ReferenceOpenHashSet<>();
        dead.add(first);
        dead.add(second);
        OwnerRef next;
        while ((next = (OwnerRef) refQueue.poll()) != null)
        {
            dead.add(next);
        }
        anyListeners.removeIf(e -> dead.contains(e.ownerRef()));
        deltaListeners.removeIf(e -> dead.contains(e.ownerRef()));
    }
}
