package com.wintercogs.beyonddimensions.api.dimensionnet.rule;

import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 规则给出的计划：按每 1 个请求资源描述网络的变化。每个请求资源及其附加变化必须能完整处理。
 */
public abstract sealed class StoragePlan permits InsertPlan, ExtractPlan
{
    /**
     * 每单位让网络加入（add 为真）或扣除的一份资源
     */
    public record Change(@NotNull IStackKey<?> key, long amount, boolean add)
    {
    }

    private final boolean rejected;
    private long limit = -1L;
    private Map<IStackKey<?>, Long> minRemainingFloors;
    private final List<Change> changes = new ArrayList<>();
    private final List<StorageEffect> effects = new ArrayList<>();

    StoragePlan(boolean rejected)
    {
        this.rejected = rejected;
    }

    void addChange(IStackKey<?> key, long amount, boolean add)
    {
        Objects.requireNonNull(key);
        if (key.isEmpty() || amount <= 0L)
            throw new IllegalArgumentException("A plan change needs a resource and a positive amount, got " + amount + " of " + key);
        changes.add(new Change(key, amount, add));
    }

    void setLimit(long max)
    {
        long clamped = Math.max(0L, max);
        limit = (limit < 0L) ? clamped : Math.min(limit, clamped);
    }

    void addMinRemainingFloor(IStackKey<?> key, long min)
    {
        Objects.requireNonNull(key);
        if (key.isEmpty())
            throw new IllegalArgumentException("keepAtLeast requires a non-empty resource key");
        long clamped = Math.max(0L, min);
        if (clamped == 0L)
            return;
        if (minRemainingFloors == null)
        {
            minRemainingFloors = new LinkedHashMap<>(2);
        }
        minRemainingFloors.merge(key, clamped, Math::max);
    }

    void addEffect(StorageEffect effect)
    {
        effects.add(Objects.requireNonNull(effect));
    }

    /**
     * 是否整个拒绝
     */
    public boolean rejected()
    {
        return rejected;
    }

    /**
     * 单次操作流经本条规则的最多处理数量，负数表示不限
     */
    public long limit()
    {
        return limit;
    }

    /**
     * 本计划声明的各资源最低保留数量
     */
    public Map<IStackKey<?>, Long> minRemainingFloors()
    {
        return minRemainingFloors == null ? Collections.emptyMap() : Collections.unmodifiableMap(minRemainingFloors);
    }

    /**
     * 每单位的附加变化，按加入计划的顺序
     */
    public List<Change> changes()
    {
        return Collections.unmodifiableList(changes);
    }

    /**
     * 提交后执行的效果
     */
    public List<StorageEffect> effects()
    {
        return Collections.unmodifiableList(effects);
    }
}
