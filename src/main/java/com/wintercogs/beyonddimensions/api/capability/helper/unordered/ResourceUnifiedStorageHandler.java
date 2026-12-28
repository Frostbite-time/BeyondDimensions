package com.wintercogs.beyonddimensions.api.capability.helper.unordered;

import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.util.BDMath;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.TransferPreconditions;
import net.neoforged.neoforge.transfer.resource.Resource;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import org.jetbrains.annotations.NotNull;

/**
 * 将 {@link UnifiedStorage} 中的一类资源暴露为 {@link ResourceHandler}，支持事务回滚。
 * 动态槽位视图：{@link #size()} 随存储内容实时变化，调用方持有的下标可能在两次调用间失效，
 * 因此越界的下标不抛错：读取返回空，插入与提取返回 0
 */
public abstract class ResourceUnifiedStorageHandler<R extends Resource> implements ResourceHandler<@NotNull R>
{
    private final UnifiedStorage storage;
    private final Identifier typeId;
    private final R emptyResource;

    protected ResourceUnifiedStorageHandler(UnifiedStorage storage, Identifier typeId, R emptyResource)
    {
        this.storage = storage;
        this.typeId = typeId;
        this.emptyResource = emptyResource;
    }

    protected abstract IStackKey<?> toKey(R resource);

    /**
     * stack 对应的资源；不是这一类的堆叠时返回空资源
     */
    protected abstract R toResource(Object stack);

    /**
     * 下标处的资源键；越界时返回 null
     */
    private IStackKey<?> keyAt(int index)
    {
        if (index < 0) return null;
        return storage.getBucket(typeId)
                .map(bucket -> index < bucket.size() ? bucket.get(index) : null)
                .orElse(null);
    }

    @Override
    public int size()
    {
        int kinds = storage.getBucket(typeId).map(UnifiedStorage.TypeBucket::size).orElse(0);
        return storage.isFullSlotsSize() ? kinds : kinds + 1;
    }

    @Override
    public R getResource(int index)
    {
        IStackKey<?> key = keyAt(index);
        if (key == null) return emptyResource;

        // 优先使用缓存的堆叠，避免每次读取都复制
        Object cached = storage.getOutStackByKey(key);
        return toResource(cached != null ? cached : key.copyStack());
    }

    @Override
    public long getAmountAsLong(int index)
    {
        IStackKey<?> key = keyAt(index);
        return key == null ? 0L : Math.max(0L, storage.getStackByKey(key).amount());
    }

    @Override
    public long getCapacityAsLong(int index, R resource)
    {
        // 网络里一种资源可以远超一组，不按物品的堆叠上限截断，否则管道会认为已经装满
        return Math.max(0L, storage.getSlotCapacity(0));
    }

    @Override
    public boolean isValid(int index, R resource)
    {
        TransferPreconditions.checkNonEmpty(resource);
        return true;
    }

    @Override
    public int insert(int index, R resource, int amount, @NotNull TransactionContext transaction)
    {
        if (index < 0 || index >= size())
        {
            TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
            return 0;
        }
        return insert(resource, amount, transaction);
    }

    /**
     * 网络按资源存取，不区分下标：默认实现会逐个下标重试，被拒收的资源要重复尝试上万次，存储规则的单次上限也会被绕过
     */
    @Override
    public int insert(R resource, int amount, @NotNull TransactionContext transaction)
    {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        return amount == 0 ? 0 : BDMath.clampLongToInt(storage.insert(toKey(resource), amount, transaction));
    }

    @Override
    public int extract(int index, R resource, int amount, @NotNull TransactionContext transaction)
    {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        IStackKey<?> stored = keyAt(index);
        if (amount == 0 || stored == null) return 0;

        return stored.equals(toKey(resource)) ? BDMath.clampLongToInt(storage.extract(stored, amount, transaction)) : 0;
    }

    @Override
    public int extract(R resource, int amount, @NotNull TransactionContext transaction)
    {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        return amount == 0 ? 0 : BDMath.clampLongToInt(storage.extract(toKey(resource), amount, transaction));
    }
}
