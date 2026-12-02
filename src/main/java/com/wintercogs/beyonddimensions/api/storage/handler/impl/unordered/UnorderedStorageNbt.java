package com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered;

import com.mojang.serialization.DynamicOps;
import com.wintercogs.beyonddimensions.BeyondDimensions;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered.AbstractUnorderedStackHandler.UiTimestampPolicy;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered.AbstractUnorderedStackHandler.ZeroPolicy;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.unordered.UnorderedStorageTable.Entry;
import com.wintercogs.beyonddimensions.api.storage.key.ErrorData;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;

/**
 * 无序存储的 NBT 序列化器：维护按注册表代次失效的编码缓存，并兼容新旧两代存档格式。
 */
final class UnorderedStorageNbt
{
    private HolderLookup.Provider encodedProvider;
    private int encodedGeneration = 1;

    CompoundTag serialize(AbstractUnorderedStackHandler owner, UnorderedStorageTable table, HolderLookup.Provider provider)
    {
        CompoundTag tag = new CompoundTag();
        tag.putLong("slotCapacity", owner.getSlotCapacity());
        tag.putInt("slotMaxSize", owner.getSlotMaxSize());

        ListTag stacksTag = new ListTag();
        final boolean writeZero = (owner.getZeroPolicy() == ZeroPolicy.KEEP_ZERO);
        final DynamicOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, provider);

        if (encodedProvider != provider)
        {
            encodedProvider = provider;
            if (++encodedGeneration == 0)
            {
                for (int i = 0; i < table.slotIndex.size(); i++)
                {
                    Entry e = table.slotIndex.get(i);
                    e.encodedTag = null;
                    e.encodedGeneration = 0;
                }
                encodedGeneration = 1;
            }
        }

        for (int i = 0; i < table.slotIndex.size(); i++)
        {
            Entry entry = table.slotIndex.get(i);
            IStackKey<?> key = entry.key;
            long value = entry.amount;
            if (key == null || key.isEmpty()) continue;
            if (!writeZero && value <= 0L) continue;

            CompoundTag ct = (entry.encodedGeneration == encodedGeneration) ? entry.encodedTag : null;
            if (ct == null)
            {
                ErrorData.Saved saved = ErrorData.encodeForSave(key, ops, entry.loadedTag);
                if (saved == null) continue;
                if (!(saved.tag() instanceof CompoundTag encodedTag))
                {
                    BeyondDimensions.LOGGER.warn("Encoded IStackKey is not a CompoundTag: {} | key={}",
                            saved.tag().getClass().getName(), key);
                    continue;
                }
                if (saved.encoded()) entry.loadedTag = null;
                ct = encodedTag;
                entry.encodedTag = ct;
                entry.encodedGeneration = encodedGeneration;
            }

            CompoundTag stackTag = new CompoundTag();
            stackTag.put("key", ct);
            stackTag.putLong("amount", value);
            stacksTag.add(stackTag);
        }

        tag.put("stacks", stacksTag);
        return tag;
    }

    void deserialize(AbstractUnorderedStackHandler owner, UnorderedStorageTable table, HolderLookup.Provider provider, CompoundTag tag)
    {
        try (ErrorData.Report ignored = ErrorData.report("storage"))
        {
            readEntries(owner, table, provider, tag);
        }
    }

    private void readEntries(AbstractUnorderedStackHandler owner, UnorderedStorageTable table, HolderLookup.Provider provider, CompoundTag tag)
    {
        table.resetAll();

        long loadedCapacity = tag.contains("slotCapacity", Tag.TAG_LONG) ? tag.getLong("slotCapacity") : Long.MAX_VALUE;
        int loadedMaxSize = tag.contains("slotMaxSize", Tag.TAG_INT) ? tag.getInt("slotMaxSize") : Integer.MAX_VALUE;
        owner.initCapacityConfig(loadedCapacity, loadedMaxSize);

        final DynamicOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, provider);

        // 1) 新格式：stacks
        ListTag stacksNew = tag.getList("stacks", Tag.TAG_COMPOUND);
        if (!stacksNew.isEmpty())
        {
            for (int i = 0; i < stacksNew.size(); i++)
            {
                Tag el = stacksNew.get(i);
                if (!(el instanceof CompoundTag stackTag)) continue;

                long amount = readAmountCompat(stackTag);
                Tag keyTag = stackTag.get("key");
                if (keyTag == null) continue;

                try
                {
                    IStackKey.CODEC.parse(ops, keyTag)
                            .resultOrPartial(err -> BeyondDimensions.LOGGER.warn("Failed to decode IStackKey: {}", err))
                            .ifPresent(key -> acceptLoaded(owner, table, key, amount, keyTag));
                }
                catch (Throwable t)
                {
                    BeyondDimensions.LOGGER.warn("Error while decoding new-format entry {}: {}", i, t.toString());
                }
            }
            return;
        }

        // 2) 旧格式：Stacks
        ListTag stacksOld = tag.getList("Stacks", Tag.TAG_COMPOUND);
        for (int i = 0; i < stacksOld.size(); i++)
        {
            Tag el = stacksOld.get(i);
            if (!(el instanceof CompoundTag entry)) continue;

            String typeStr = entry.getString("Type");
            if (typeStr.isEmpty())
            {
                BeyondDimensions.LOGGER.warn("Skipped an old-format entry without Type (index={})", i);
                continue;
            }

            CompoundTag typed = entry.getCompound("TypedStack");
            if (typed.isEmpty())
            {
                BeyondDimensions.LOGGER.warn("Skipped an old-format entry without TypedStack (index={})", i);
                continue;
            }

            CompoundTag compatKey = typed.copy();
            compatKey.putString("type", typeStr);

            long amount = readAmountCompat(typed);
            try
            {
                IStackKey.CODEC.parse(ops, compatKey)
                        .resultOrPartial(err -> BeyondDimensions.LOGGER.warn("Failed to decode old-format IStackKey: {} | type={}", err, typeStr))
                        .ifPresent(key -> acceptLoaded(owner, table, key, amount, compatKey));
            }
            catch (Throwable t)
            {
                BeyondDimensions.LOGGER.warn("Error while decoding an old-format entry (index={} type={}): {}", i, typeStr, t.toString());
            }
        }
    }

    private void acceptLoaded(AbstractUnorderedStackHandler owner, UnorderedStorageTable table, IStackKey<?> key, long amount, Tag raw)
    {
        if (key == null || key.isEmpty()) return;

        if (amount <= 0L)
        {
            if (owner.getZeroPolicy() == ZeroPolicy.KEEP_ZERO && table.getRaw(key) == null)
            {
                owner.setAmountByKey(key, 0L, false);
            }
        }
        else
        {
            long current = owner.getAmountByKey(key);
            long next = current + amount;
            if (next < 0L) next = Long.MAX_VALUE;
            owner.setAmountByKey(key, next, false);
        }

        Entry entry = table.getIndexed(key);
        if (entry != null)
        {
            entry.loadedTag = raw;
            if (owner.getUiTimestampPolicy() == UiTimestampPolicy.AUTO)
            {
                long now = owner.nowMillis();
                entry.creationTime = now;
                entry.lastModifiedTime = now;
            }
        }
    }

    private static long readAmountCompat(CompoundTag holder)
    {
        if (holder.contains("amount", Tag.TAG_LONG)) return holder.getLong("amount");
        if (holder.contains("Amount", Tag.TAG_LONG)) return holder.getLong("Amount");

        if (holder.contains("Stack", Tag.TAG_COMPOUND))
        {
            CompoundTag inner = holder.getCompound("Stack");
            if (inner.contains("count", Tag.TAG_INT)) return inner.getInt("count");
            if (inner.contains("Count", Tag.TAG_INT)) return inner.getInt("Count");
            if (inner.contains("amount", Tag.TAG_INT)) return inner.getInt("amount");
            if (inner.contains("Amount", Tag.TAG_INT)) return inner.getInt("Amount");
            if (inner.contains("amount", Tag.TAG_LONG)) return inner.getLong("amount");
            if (inner.contains("Amount", Tag.TAG_LONG)) return inner.getLong("Amount");
        }
        return 0L;
    }
}
