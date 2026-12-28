package com.wintercogs.beyonddimensions.util;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Decoder;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.Encoder;
import com.wintercogs.beyonddimensions.api.ids.BDConstants;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;

/**
 * 把旧版本写下的物品数据转换到当前版本。物品 id 与组件的格式随游戏版本变化，原版只转换它认识的位置，
 * 本模组的网络、机器槽位、过滤和工作台里的物品在这里交给原版的数据修复器
 */
public final class LegacyItemData
{
    /**
     * 1.21.1 的数据版本
     */
    public static final int VERSION_1_21_1 = 3955;

    private static final String DATA_VERSION = "data_version";

    /**
     * 物品组件里的槽位列表，每个槽位记下数据版本
     */
    public static final Codec<List<KeyAmount>> SLOTS = versioned(KeyAmount.CODEC, (slot, version) ->
            slot instanceof CompoundTag tag ? updateSlot(tag, version) : slot).listOf();

    private LegacyItemData()
    {
    }

    public static int currentVersion()
    {
        return SharedConstants.getCurrentVersion().dataVersion().version();
    }

    /**
     * 没有记录版本的数据按哪个版本处理。旧数据与新数据的写法可能都能解析，只能依据世界的来历判断：
     * 由 1.21.1 升级来的世界里，26.4 写下的数据都带有版本，没有版本的就来自 1.21.1
     */
    public static int unrecordedVersion()
    {
        return SaveOrigin.ofWorld() == SaveOrigin.IMPORTED ? VERSION_1_21_1 : currentVersion();
    }

    /**
     * 写入时附上数据版本、读取时先用 update 转换到当前版本的 codec。codec 写出的必须是键值结构
     *
     * @param update 转换原始数据，可以直接修改传入的 NBT
     */
    public static <E> Codec<E> versioned(Codec<E> codec, BiFunction<Tag, Integer, Tag> update)
    {
        return Codec.of(new Encoder<E>()
        {
            @Override
            public <T> DataResult<T> encode(E input, DynamicOps<T> ops, T prefix)
            {
                // 空物品写成空的键值结构，附上版本后就读不出来了
                return codec.encode(input, ops, prefix).map(result -> result.equals(ops.emptyMap()) ? result : ops.set(result, DATA_VERSION, ops.createInt(currentVersion())));
            }
        }, new Decoder<E>()
        {
            @Override
            public <T> DataResult<Pair<E, T>> decode(DynamicOps<T> ops, T input)
            {
                int version = ops.get(input, DATA_VERSION).flatMap(ops::getNumberValue).result().map(Number::intValue).orElseGet(LegacyItemData::unrecordedVersion);
                if (version >= currentVersion())
                    return codec.decode(ops, input);
                Tag raw = ops.convertTo(NbtOps.INSTANCE, input).copy();
                return codec.decode(ops, NbtOps.INSTANCE.convertTo(ops, update.apply(raw, version)));
            }
        });
    }

    /**
     * 转换一个 {@code {id, count, components}} 写法的物品堆叠；不是物品堆叠或转换不了时原样返回
     */
    public static Tag updateStack(Tag stack, int version)
    {
        if (version >= currentVersion() || !(stack instanceof CompoundTag tag) || !tag.contains("id"))
            return stack;
        try
        {
            return DataFixers.getDataFixer().update(References.ITEM_STACK, new Dynamic<>(NbtOps.INSTANCE, stack),
                    version, currentVersion()).getValue();
        }
        catch (RuntimeException e)
        {
            // 由调用方按原样解析，解析不了时会封装成错误数据
            return stack;
        }
    }

    /**
     * 转换一个物品资源键；其他类型的资源键原样返回
     */
    public static Tag updateKey(Tag key, int version)
    {
        if (!(key instanceof CompoundTag tag) || !tag.contains("item")
                || !tag.getStringOr("type", "").equals(ItemStackKey.ID.toString()))
            return key;

        CompoundTag stack = new CompoundTag();
        stack.put("id", tag.get("item"));
        stack.putInt("count", 1);
        if (tag.contains("components"))
            stack.put("components", tag.get("components").copy());
        if (!(updateStack(stack, version) instanceof CompoundTag updated) || !updated.contains("id"))
            return key;

        CompoundTag result = tag.copy();
        result.put("item", updated.get("id"));
        if (updated.contains("components"))
            result.put("components", updated.get("components"));
        else
            result.remove("components");
        return result;
    }

    /**
     * 记下存储处理器 NBT 的数据版本，供 {@link #updateStorage} 读取
     */
    public static void markVersion(CompoundTag handler, int version)
    {
        handler.putInt(DATA_VERSION, version);
    }

    /**
     * 把存储处理器 NBT 的全部槽位转换到当前版本，直接修改 {@code handler}
     */
    public static void updateStorage(CompoundTag handler)
    {
        int version = handler.getIntOr(DATA_VERSION, unrecordedVersion());
        if (version >= currentVersion())
            return;
        markVersion(handler, currentVersion());

        // 0.5 以前的列表名是大写的 Stacks
        ListTag slots = handler.getListOrEmpty(handler.getListOrEmpty("stacks").isEmpty() ? "Stacks" : "stacks");
        if (slots.isEmpty())
            return;
        ListTag updated = new ListTag();
        for (Tag slot : slots)
            updated.add(slot instanceof CompoundTag tag ? updateSlot(tag, version) : slot);
        handler.remove("Stacks");
        handler.put("stacks", updated);
    }

    /**
     * 转换一个 {@code {key, amount}} 槽位。更早的写法也先改成这种写法：
     * 0.5 以前是 {@code {Type, TypedStack: {Amount, Stack: 完整堆叠}}}，空槽位的 TypedStack 是一个数字
     */
    private static CompoundTag updateSlot(CompoundTag slot, int version)
    {
        CompoundTag key = slot.getCompoundOrEmpty("key").copy();
        if (slot.contains("TypedStack"))
        {
            key = slot.getCompoundOrEmpty("TypedStack").copy();
            key.putString("type", key.isEmpty() ? EmptyStackKey.ID.toString() : slot.getStringOr("Type", key.getStringOr("Type", "")));
        }
        if (key.isEmpty())
            return slot;

        // 资源 id 的字段名就是类型名：item、fluid、chemical
        String type = key.getStringOr("type", "");
        String field = type.substring(type.lastIndexOf('/') + 1);
        if (!slot.contains("TypedStack") && (key.contains(field) || !type.startsWith(BDConstants.MODID + ":")))
        {
            slot.put("key", updateKey(key, version));
            return slot;
        }

        CompoundTag stack = key.getCompoundOrEmpty(key.contains("internal_stack") ? "internal_stack" : "Stack");
        long amount = firstLong(slot, "amount", "Amount").or(() -> firstLong(stack, "count", "Count", "amount", "Amount")).orElse(0L);
        // 数量曾经写在键里
        if (!slot.contains("amount") && !slot.contains("Amount"))
            amount = firstLong(key, "amount", "Amount").orElse(amount);

        if (!key.contains(field) && !field.isEmpty())
        {
            move(key, StringUtils.capitalize(field), key, field);
            move(key, "Components", key, "components");
            move(stack, "id", key, field);
            move(stack, "components", key, "components");
        }
        for (String old : List.of("Type", "Amount", "amount", "Stack", "internal_stack"))
            key.remove(old);

        CompoundTag result = new CompoundTag();
        result.put("key", updateKey(key, version));
        result.putLong("amount", amount);
        return result;
    }

    private static Optional<Long> firstLong(CompoundTag tag, String... names)
    {
        return Arrays.stream(names).flatMap(name -> tag.getLong(name).stream()).findFirst();
    }

    private static void move(CompoundTag from, String name, CompoundTag to, String newName)
    {
        Tag value = from.get(name);
        if (value == null)
            return;
        from.remove(name);
        to.put(newName, value);
    }
}
