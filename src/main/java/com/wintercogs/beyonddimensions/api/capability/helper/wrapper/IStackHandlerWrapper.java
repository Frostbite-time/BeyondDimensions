package com.wintercogs.beyonddimensions.api.capability.helper.wrapper;

import com.wintercogs.beyonddimensions.api.storage.handler.IStackHandler;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/**
 * 为类似IItemHandler类所做的包装，用来动态的包装来自其他模组的handler。以便模组可以用通用的交互逻辑访问其他模组的存储。
 */
public interface IStackHandlerWrapper<T>
{

    /**
     * 处理器类型表示
     */
    ResourceLocation getTypeId();

    /**
     * 获取容器的槽位总数
     */
    int getSlots();

    /**
     * 获取对应槽位的堆叠
     *
     * @param slot 槽位索引
     * @return 堆叠
     */
    T getStackInSlot(int slot);

    /**
     * 获取指定槽位的容量
     *
     * @param slot 槽位索引
     * @return 槽位容量
     */
    long getCapacity(int slot);

    /**
     * 指定的堆叠是否允许被插入槽位
     * <p>
     * 此接口用于读取其他模组的内容，因此不要用{@link IStackHandler#isStackValid(int, IStackKey)}的描述来看待
     *
     * @param slot  槽位索引
     * @param stack 指定的堆叠
     * @return 真则为允许
     */
    boolean isStackValid(int slot, T stack);

    /**
     * 向指定的槽位插入指定的堆叠，返回实际插入量。
     *
     * @param slot  槽位索引
     * @param stack 指定堆叠
     * @param sim   是否为模拟操作
     * @return 理论/实际插入量（{@code 0} 表示未插入）
     */
    long insert(int slot, T stack, boolean sim);

    /**
     * 向容器内插入指定的堆叠，返回实际插入量。
     * <p>
     * <b>模拟精度说明：</b>真实执行（{@code sim == false}）可正常使用；但对于底层不提供整容器模拟原语的能力接口
     * （如 {@code IItemHandler}），包装实现只能逐槽调用单槽模拟并累加结果。当目标容器存在跨槽共享容量池、总重上限或其他全局约束时，
     * {@code sim == true} 可能高估实际可接收量（即返回的理论插入量偏高）。调用方不应假设真实执行一定能接收全部模拟量，
     * 必须以真实写入返回值为准并妥善处理未写入部分。
     *
     * @param stack 指定堆叠
     * @param sim   是否为模拟操作
     * @return 理论/实际插入量（部分容器在 {@code sim == true} 时可能偏高）
     * @deprecated 此方法仍会长期保留，此处标注 {@code @Deprecated} 仅用于提示编译器发出警告：
     * {@code sim == true} 在极少数跨槽共享容量/约束的容器上模拟插入量可能偏高；真实执行（{@code sim == false}）不受此影响，
     * 调用方需以真实写入返回值为准并妥善处理未写入部分。
     */
    @Deprecated
    long insert(T stack, boolean sim);

    /**
     * 从指定的槽位，提取指定数量的堆叠，返回提取量
     *
     * @param slot   槽位索引
     * @param amount 指定数量
     * @param sim    是否为模拟操作
     * @return 理论提取量
     */
    long extract(int slot, long amount, boolean sim);

    /**
     * 提取指定的堆叠，返回提取量。
     * <p>
     * <b>模拟精度说明：</b>真实执行（{@code sim == false}）可正常使用；但对于底层不提供整容器模拟原语的能力接口
     * （如 {@code IItemHandler}），包装实现只能逐槽调用单槽模拟并累加结果。当源容器在多个槽位持有同种资源且存在跨槽共享提取配额、
     * 保底保留量或映射同一底层库存时，{@code sim == true} 可能高估实际可提取量。调用方应优先考虑按槽位提取
     * {@link #extract(int, long, boolean)}，或在真实执行时以实际返回值为准。
     *
     * @param stack 指定的堆叠
     * @param sim   是否为模拟操作
     * @return 理论提取量（部分容器在 {@code sim == true} 时可能偏高）
     * @deprecated 此方法仍会长期保留，此处标注 {@code @Deprecated} 仅用于提示编译器发出警告：
     * {@code sim == true} 在极少数存在跨槽共享提取约束的容器上模拟提取量可能偏高；真实执行（{@code sim == false}）不受此影响，
     * 可按槽操作时建议优先使用 {@link #extract(int, long, boolean)}。
     */
    @Deprecated
    long extract(T stack, boolean sim);

    // TODO 后续将物品容器与方块容器能力分开

    /**
     * 获取对应的物品容器，仅当包装下的容器为物品类容器时，才返回非空
     */
    default Optional<ItemStack> getContainer()
    {
        return Optional.empty();
    }
}
