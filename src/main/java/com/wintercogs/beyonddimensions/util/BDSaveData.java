package com.wintercogs.beyonddimensions.util;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.wintercogs.beyonddimensions.api.storage.key.ErrorData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.ValueInput;

import java.util.List;

/**
 * 从 {@link ValueInput} 取出 NBT：存储处理器与机器设置仍以 {@link CompoundTag} 读写
 */
public final class BDSaveData
{
    private static final MapCodec<CompoundTag> WHOLE = MapCodec.assumeMapUnsafe(CompoundTag.CODEC);

    /**
     * 读不出或写不出的堆叠换成错误数据，留在原来的位置
     */
    public static final Codec<ItemStack> STACK_OR_ERROR = Codec.of(BDSaveData::encodeStack, Codec.withAlternative(
            Codec.withAlternative(ItemStack.OPTIONAL_CODEC, Codec.PASSTHROUGH.flatXmap(BDSaveData::parseOldStack, stack -> DataResult.error(() -> "Read only"))),
            Codec.PASSTHROUGH.xmap(unreadable -> ErrorData.wrapStack(unreadable.convert(NbtOps.INSTANCE).getValue()), stack -> new Dynamic<>(NbtOps.INSTANCE))));

    private BDSaveData()
    {
    }

    // 读不出时按 1.21.1 的数据再试一次
    private static <T> DataResult<ItemStack> parseOldStack(Dynamic<T> stack)
    {
        Tag raw = stack.convert(NbtOps.INSTANCE).getValue();
        Tag updated = LegacyItemData.updateStack(raw, LegacyItemData.VERSION_1_21_1);
        return ItemStack.OPTIONAL_CODEC.parse(stack.getOps(), NbtOps.INSTANCE.convertTo(stack.getOps(), updated));
    }

    private static <T> DataResult<T> encodeStack(ItemStack stack, DynamicOps<T> ops, T prefix)
    {
        String reason;
        try
        {
            DataResult<T> result = ItemStack.OPTIONAL_CODEC.encode(stack, ops, prefix);
            if (result.isSuccess())
                return result;
            reason = result.error().map(DataResult.Error::message).orElse("unknown");
        }
        catch (RuntimeException e)
        {
            reason = e.toString();
        }
        return ItemStack.OPTIONAL_CODEC.encode(ErrorData.wrapUnsaved(stack, reason), ops, prefix);
    }

    /**
     * key 下的 NBT，没有时为空的 NBT
     */
    public static CompoundTag compound(ValueInput input, String key)
    {
        return input.read(key, CompoundTag.CODEC).orElseGet(CompoundTag::new);
    }

    /**
     * input 是否为 1.21.1 写下的方块实体。只有那时的方块实体 id 带这个后缀，见 BDBlockEntities 里的别名
     */
    public static boolean isMachineFrom1211(ValueInput input)
    {
        return input.getStringOr("id", "").endsWith("_block_entity");
    }

    /**
     * key 下的存储处理器 NBT；1.21.1 写下的机器记下数据版本，读取时据此转换
     */
    public static CompoundTag storage(ValueInput input, String key)
    {
        CompoundTag storage = compound(input, key);
        if (isMachineFrom1211(input))
            LegacyItemData.markVersion(storage, LegacyItemData.VERSION_1_21_1);
        return storage;
    }

    /**
     * key 下的物品堆叠列表，写入时的数据版本为 version；读不出的堆叠换成错误数据
     */
    public static List<ItemStack> stacks(ValueInput input, String key, int version)
    {
        var ops = RegistryOps.create(NbtOps.INSTANCE, input.lookup());
        return whole(input).getListOrEmpty(key).stream()
                .map(stack -> STACK_OR_ERROR.parse(ops, LegacyItemData.updateStack(stack, version)).result().orElse(ItemStack.EMPTY))
                .toList();
    }

    /**
     * input 的全部内容
     */
    public static CompoundTag whole(ValueInput input)
    {
        return input.read(WHOLE).orElseGet(CompoundTag::new);
    }
}
