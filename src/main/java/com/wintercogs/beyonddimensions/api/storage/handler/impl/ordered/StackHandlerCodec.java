package com.wintercogs.beyonddimensions.api.storage.handler.impl.ordered;

import com.mojang.serialization.*;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.wintercogs.beyonddimensions.BeyondDimensions;
import com.wintercogs.beyonddimensions.api.storage.key.ErrorData;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;

import java.util.ArrayList;
import java.util.stream.Stream;

/**
 * {@link StackHandler} 的 Codec 与 NBT 编解码器（写入新格式，读取兼容旧版 {@code Stacks}）。
 */
final class StackHandlerCodec
{
    private StackHandlerCodec()
    {
    }

    private static final MapCodec<StackHandler> NEW_FMT = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    KeyAmount.CODEC.listOf().fieldOf("stacks")
                            .forGetter(StackHandler::snapshotSlots)
            ).apply(instance, StackHandler::new)
    );

    static final MapCodec<StackHandler> TYPE_CODEC = new MapCodec<>()
    {
        private static final String K_NEW_STACKS = "stacks";
        private static final String K_OLD_STACKS = "Stacks";
        private static final String K_TYPED = "TypedStack";

        @Override
        public <T> DataResult<StackHandler> decode(DynamicOps<T> ops, MapLike<T> input)
        {
            final T kNewStacks = ops.createString(K_NEW_STACKS);
            final T kOldStacks = ops.createString(K_OLD_STACKS);
            final T kTyped = ops.createString(K_TYPED);

            if (input.get(kNewStacks) != null)
            {
                return NEW_FMT.decode(ops, input);
            }

            final T oldNode = input.get(kOldStacks);
            if (oldNode == null)
            {
                return NEW_FMT.decode(ops, input);
            }

            return ops.getStream(oldNode).flatMap((Stream<T> stream) -> {
                ArrayList<KeyAmount> out = new ArrayList<>();

                stream.forEach(elem -> {
                    var entryML = ops.getMap(elem).result().orElse(null);
                    if (entryML == null)
                    {
                        out.add(new KeyAmount(EmptyStackKey.INSTANCE, 0L));
                        return;
                    }

                    T typedNode = entryML.get(kTyped);
                    if (typedNode == null || ops.getMap(typedNode).result().isEmpty())
                    {
                        out.add(new KeyAmount(EmptyStackKey.INSTANCE, 0L));
                        return;
                    }

                    KeyAmount ka = KeyAmount.CODEC.decode(ops, typedNode)
                            .map(com.mojang.datafixers.util.Pair::getFirst)
                            .resultOrPartial(err -> BeyondDimensions.LOGGER.warn(
                                    "Failed to decode old Stacks -> KeyAmount (from TypedStack): {}", err))
                            .orElse(new KeyAmount(EmptyStackKey.INSTANCE, 0L));
                    out.add(ka);
                });

                return DataResult.success(new StackHandler(out));
            });
        }

        @Override
        public <T> RecordBuilder<T> encode(StackHandler value, DynamicOps<T> ops, RecordBuilder<T> prefix)
        {
            return NEW_FMT.encode(value, ops, prefix);
        }

        @Override
        public <T> Stream<T> keys(DynamicOps<T> ops)
        {
            return Stream.of(ops.createString(K_NEW_STACKS));
        }
    };

    static final Codec<StackHandler> CODEC = TYPE_CODEC.codec();

    static CompoundTag serializeNBT(OrderedSlotTable table, HolderLookup.Provider provider)
    {
        RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, provider);
        ListTag stacks = new ListTag();
        for (int i = 0; i < table.size; i++)
        {
            IStackKey<?> key = table.keys[i];
            ErrorData.Saved saved = ErrorData.encodeForSave(key, ops, table.loadedKeys.get(key));
            CompoundTag entry = new CompoundTag();
            if (saved == null)
            {
                entry.put("key", IStackKey.CODEC.encodeStart(ops, EmptyStackKey.INSTANCE).getOrThrow());
                entry.putLong("amount", 0L);
            }
            else
            {
                if (saved.encoded()) table.loadedKeys.remove(key);
                entry.put("key", saved.tag());
                entry.putLong("amount", table.amounts[i]);
            }
            stacks.add(entry);
        }
        CompoundTag tag = new CompoundTag();
        tag.put("stacks", stacks);
        return tag;
    }

    static void deserializeNBT(OrderedSlotTable table, HolderLookup.Provider provider, CompoundTag tag)
    {
        table.resetAll();
        table.loadedKeys.clear();
        RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, provider);
        try (ErrorData.Report ignored = ErrorData.report("device storage"))
        {
            if (!tag.contains("stacks", Tag.TAG_LIST))
            {
                StackHandler decoded = CODEC.parse(ops, tag).getOrThrow(IllegalStateException::new);
                for (int i = 0; i < Math.min(table.size, decoded.getSlots()); i++)
                {
                    table.replaceSlot(i, decoded.getKeyBySlot(i), decoded.getAmountBySlot(i));
                }
                return;
            }
            ListTag stacks = tag.getList("stacks", Tag.TAG_COMPOUND);
            for (int i = 0; i < Math.min(table.size, stacks.size()); i++)
            {
                CompoundTag entry = stacks.getCompound(i);
                try
                {
                    KeyAmount slot = KeyAmount.CODEC.parse(ops, entry).getOrThrow();
                    table.replaceSlot(i, slot.key(), slot.amount());
                    Tag raw = entry.get("key");
                    if (raw != null && !slot.key().isEmpty()) table.loadedKeys.put(slot.key(), raw);
                }
                catch (Throwable e)
                {
                    BeyondDimensions.LOGGER.warn("Skipped device storage slot {}: {}", i, e.toString());
                }
            }
        }
    }
}
