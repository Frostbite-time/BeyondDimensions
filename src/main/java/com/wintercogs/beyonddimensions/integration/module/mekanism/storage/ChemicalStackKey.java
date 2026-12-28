package com.wintercogs.beyonddimensions.integration.module.mekanism.storage;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.wintercogs.beyonddimensions.BeyondDimensions;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.IStackRender;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.integration.OtherModIds;
import com.wintercogs.beyonddimensions.util.BDMath;
import com.wintercogs.beyonddimensions.util.RegistryAccessResolver;
import mekanism.api.MekanismRegistries;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalIds;
import mekanism.api.chemical.ChemicalInstance;
import mekanism.api.chemical.ChemicalResource;
import mekanism.api.chemical.ChemicalStack;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.stream.Stream;

/**
 * Mekanism 的化学品。26.4 起化学品是数据包注册表，每个世界、每一端各有一份，
 * 所以相等与哈希只看注册名，不看 Holder 或 Chemical 实例；空键不带 Holder
 */
public final class ChemicalStackKey implements IStackKey<ChemicalStack>
{
    public static final Identifier ID = BeyondDimensions.makeId("stack_type/chemical");
    public static final ChemicalStackKey EMPTY = new ChemicalStackKey((Holder<Chemical>) null);

    private static final long CUSTOM_MAX_STACK_SIZE = Long.MAX_VALUE;

    /**
     * 写成 {"chemical": "<注册名>"}；未注册的化学品解析失败，由 IStackKey.CODEC 封装成错误数据
     */
    public static final MapCodec<ChemicalStackKey> TYPE_CODEC = ChemicalInstance.CHEMICAL_HOLDER_CODEC
            .fieldOf("chemical").xmap(ChemicalStackKey::new, key -> key.chemical);

    public static final Codec<ChemicalStackKey> CODEC = TYPE_CODEC.codec();

    // 唯一实际存储，空键为 null
    private final @Nullable Holder<Chemical> chemical;

    // 对外缓存
    private ChemicalStack serverCache = ChemicalStack.EMPTY;
    private ChemicalStack clientCache = ChemicalStack.EMPTY;

    public ChemicalStackKey(ChemicalStack stack)
    {
        this(stack.isEmpty() ? null : stack.typeHolder());
    }

    private ChemicalStackKey(@Nullable Holder<Chemical> chemical)
    {
        this.chemical = chemical == null || chemical.is(ChemicalIds.EMPTY) ? null : chemical;
    }

    private @Nullable ResourceKey<Chemical> registryName()
    {
        return chemical == null ? null : chemical.unwrapKey().orElse(null);
    }

    // ===== IStackKey 的实现 =====

    @Override
    public Identifier getTypeId()
    {
        return ID;
    }

    @Override
    public MapCodec<ChemicalStackKey> codec()
    {
        return TYPE_CODEC;
    }

    @Override
    public @Nullable KeyAmount fromStackObject(Object stack)
    {
        if (stack instanceof ChemicalStack chemicalStack)
            return new KeyAmount(new ChemicalStackKey(chemicalStack), chemicalStack.amount());
        return null;
    }

    @Override
    public @Nullable ChemicalStackKey fromSourceObject(Object key, DataComponentPatch ignored)
    {
        if (key instanceof ChemicalResource resource)
            return resource.isEmpty() ? EMPTY : new ChemicalStackKey(resource.typeHolder());
        if (key instanceof Holder<?> holder && holder.unwrapKey().filter(name -> name.isFor(MekanismRegistries.Keys.CHEMICAL)).isPresent())
        {
            @SuppressWarnings("unchecked")
            Holder<Chemical> chemicalHolder = (Holder<Chemical>) holder;
            return new ChemicalStackKey(chemicalHolder);
        }
        if (key instanceof Chemical value)
        {
            HolderLookup.Provider registries = RegistryAccessResolver.resolve();
            if (registries == null)
                return null;
            return registries.lookup(MekanismRegistries.Keys.CHEMICAL)
                    .flatMap(chemicals -> chemicals.listElements().filter(holder -> holder.value() == value).findFirst())
                    .map(ChemicalStackKey::new)
                    .orElse(null);
        }
        return null;
    }

    @Override
    public ChemicalStack getReadOnlyStack()
    {
        if (chemical == null)
            return ChemicalStack.EMPTY;
        // 外界可能把缓存的数量改成 0，那时重新创建
        if (serverCache.isEmpty())
            serverCache = new ChemicalStack(chemical, 1);
        serverCache.setAmount(1);
        return serverCache;
    }

    @Override
    public Class<ChemicalStack> getStackClass()
    {
        return ChemicalStack.class;
    }

    /**
     * 化学品本身；空键没有对应的化学品，返回类型 id
     */
    @Override
    public @NotNull Object getSource()
    {
        return chemical == null ? ID : chemical.value();
    }

    @Override
    public Class<?> getSourceClass()
    {
        return Chemical.class;
    }

    @Override
    public String getModId()
    {
        ResourceKey<Chemical> name = registryName();
        return name == null ? OtherModIds.MEKANISM : name.identifier().getNamespace();
    }

    @Override
    public Identifier getSourceId()
    {
        ResourceKey<Chemical> name = registryName();
        return name == null ? getTypeId() : name.identifier();
    }

    @Override
    public boolean isEmpty()
    {
        return chemical == null;
    }

    @Override
    public ChemicalStackKey getEmpty()
    {
        return ChemicalStackKey.EMPTY;
    }

    @Override
    public ChemicalStack getEmptyStack()
    {
        return ChemicalStack.EMPTY;
    }

    @Override
    public ChemicalStack copyStack()
    {
        return copyStackWithCount(1);
    }

    @Override
    public ChemicalStack copyStackWithCount(long count)
    {
        return chemical == null ? ChemicalStack.EMPTY : new ChemicalStack(chemical, BDMath.clampLongToInt(count));
    }

    @Override
    public long getVanillaMaxStackSize()
    {
        return Math.min(64_000L, getCustomMaxStackSize());
    }

    @Override
    public long getCustomMaxStackSize()
    {
        return CUSTOM_MAX_STACK_SIZE;
    }

    @Override
    public boolean hasTag(TagKey<?> tagKey)
    {
        if (tagKey == null || chemical == null || !tagKey.isFor(MekanismRegistries.Keys.CHEMICAL)) return false;
        @SuppressWarnings("unchecked")
        TagKey<Chemical> chemicalTag = (TagKey<Chemical>) tagKey;
        return chemical.is(chemicalTag);
    }

    @Override
    public Stream<? extends TagKey<?>> getTags()
    {
        return chemical == null ? Stream.empty() : chemical.tags();
    }

    @Override
    public boolean isSame(IStackKey<?> other)
    {
        return equals(other);
    }

    @Override
    public boolean isSameTypeSameComponents(IStackKey<?> other)
    {
        // 化学品没有组件
        return equals(other);
    }

    /**
     * 与 {@link #isSame} 一致，按注册名分组
     */
    @Override
    public Object fuzzyGroup()
    {
        return getSourceId();
    }

    @Override
    public void serialize(RegistryFriendlyByteBuf buf)
    {
        buf.writeBoolean(chemical != null);
        if (chemical != null)
            ChemicalInstance.CHEMICAL_HOLDER_STREAM_CODEC.encode(buf, chemical);
    }

    @Override
    public @NotNull ChemicalStackKey deserialize(RegistryFriendlyByteBuf buf)
    {
        return buf.readBoolean() ? new ChemicalStackKey(ChemicalInstance.CHEMICAL_HOLDER_STREAM_CODEC.decode(buf)) : EMPTY;
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.Provider levelRegistryAccess)
    {
        if (chemical == null)
            return new CompoundTag();
        var ops = levelRegistryAccess.createSerializationContext(NbtOps.INSTANCE);
        return CODEC.encodeStart(ops, this)
                .resultOrPartial(err -> BeyondDimensions.LOGGER.warn("ChemicalStackKey codec serialization error: {}", err))
                .filter(CompoundTag.class::isInstance)
                .map(CompoundTag.class::cast)
                .orElseGet(CompoundTag::new);
    }

    @Override
    public @NotNull ChemicalStackKey deserializeNBT(CompoundTag nbt, HolderLookup.Provider levelRegistryAccess)
    {
        if (nbt.isEmpty())
            return EMPTY;
        var ops = levelRegistryAccess.createSerializationContext(NbtOps.INSTANCE);
        return CODEC.parse(ops, nbt)
                .resultOrPartial(err -> BeyondDimensions.LOGGER.warn(
                        "ChemicalStackKey codec deserialization error: {} | Keys={}", err, nbt.keySet()))
                .orElse(EMPTY);
    }

    // —— 渲染支持 —— //
    @Override
    public @NotNull IStackRender getRender()
    {
        return ChemicalStackKeyRender.INSTANCE;
    }

    @Override
    public @NotNull ChemicalStack getRenderStack()
    {
        if (chemical == null)
            return ChemicalStack.EMPTY;
        if (clientCache.isEmpty())
            clientCache = new ChemicalStack(chemical, 1);
        clientCache.setAmount(1);
        return clientCache;
    }

    // —— 相等与哈希 —— //

    @Override
    public boolean equals(Object other)
    {
        if (this == other) return true;
        // 注册名是驻留的，同名即同一实例
        return other instanceof ChemicalStackKey key && registryName() == key.registryName();
    }

    @Override
    public int hashCode()
    {
        ResourceKey<Chemical> name = registryName();
        return name == null ? 0 : name.identifier().hashCode();
    }

    // 日志与错误数据里用来说明是哪种资源
    @Override
    public String toString()
    {
        return getSourceId().toString();
    }
}
