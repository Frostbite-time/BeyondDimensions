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
    public static final Codec<ItemStack> STACK_OR_ERROR = Codec.of(BDSaveData::encodeStack, Codec.withAlternative(ItemStack.OPTIONAL_CODEC,
            Codec.PASSTHROUGH.xmap(unreadable -> ErrorData.wrapStack(unreadable.convert(NbtOps.INSTANCE).getValue()), stack -> new Dynamic<>(NbtOps.INSTANCE))));

    private BDSaveData()
    {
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
     * key 下的物品堆叠列表；读不出的堆叠换成错误数据
     */
    public static List<ItemStack> stacks(ValueInput input, String key)
    {
        var ops = RegistryOps.create(NbtOps.INSTANCE, input.lookup());
        return whole(input).getListOrEmpty(key).stream()
                .map(stack -> STACK_OR_ERROR.parse(ops, stack).result().orElse(ItemStack.EMPTY))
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
