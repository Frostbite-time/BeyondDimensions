package com.wintercogs.beyonddimensions.tx;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.IStackRender;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.StackKeyRegistry;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EnergyStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.render.EmptyStackKeyRender;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.stream.Stream;

/**
 * 供纯 JVM 单元测试使用的不可变资源键，支持精确匹配、模糊分组与完整 NBT Codec 往返测试。
 */
final class TestStackKey implements IStackKey<String>
{
    static final ResourceLocation TYPE_ID = ResourceLocation.fromNamespaceAndPath("beyonddimensions_test", "stack_type/mock");

    static final MapCodec<TestStackKey> MAP_CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
            Codec.STRING.fieldOf("group").forGetter(k -> k.group),
            Codec.STRING.fieldOf("variant").forGetter(k -> k.variant),
            Codec.LONG.optionalFieldOf("max", 64L).forGetter(k -> k.maxStack)
    ).apply(inst, TestStackKey::new));

    static final TestStackKey PROTOTYPE = new TestStackKey("proto", "0", 64L);

    private static volatile boolean registered = false;

    static synchronized void ensureRegistered()
    {
        if (registered) return;
        tryRegister(EmptyStackKey.INSTANCE);
        tryRegister(EnergyStackKey.INSTANCE);
        tryRegister(PROTOTYPE);
        registered = true;
    }

    private static void tryRegister(IStackKey<?> key)
    {
        try
        {
            StackKeyRegistry.registerType(key);
        }
        catch (IllegalStateException ignored)
        {
            // 已注册则跳过
        }
    }

    private final String group;
    private final String variant;
    private final long maxStack;

    TestStackKey(String group, String variant, long maxStack)
    {
        this.group = Objects.requireNonNull(group);
        this.variant = Objects.requireNonNull(variant);
        this.maxStack = maxStack;
    }

    static TestStackKey of(String id)
    {
        return new TestStackKey(id, "default", 64L);
    }

    static TestStackKey of(String group, String variant)
    {
        return new TestStackKey(group, variant, 64L);
    }

    static TestStackKey of(String id, long maxStack)
    {
        return new TestStackKey(id, "default", maxStack);
    }

    static TestStackKey of(String group, String variant, long maxStack)
    {
        return new TestStackKey(group, variant, maxStack);
    }

    @Override
    public ResourceLocation getTypeId()
    {
        return TYPE_ID;
    }

    @Override
    public MapCodec<? extends IStackKey<String>> codec()
    {
        return MAP_CODEC;
    }

    @Override
    public @Nullable KeyAmount fromStackObject(Object stack)
    {
        if (!(stack instanceof String s) || s.isEmpty())
            return null;
        int colon = s.indexOf(':');
        int cross = s.lastIndexOf('x');
        if (colon <= 0 || cross <= colon + 1 || cross == s.length() - 1)
            return null;
        String g = s.substring(0, colon);
        String v = s.substring(colon + 1, cross);
        long count;
        try
        {
            count = Long.parseLong(s.substring(cross + 1));
        }
        catch (NumberFormatException ex)
        {
            return null;
        }
        long max = (this.group.equals(g) && this.variant.equals(v)) ? this.maxStack : 64L;
        return new KeyAmount(new TestStackKey(g, v, max), count);
    }

    @Override
    public @Nullable IStackKey<String> fromSourceObject(Object key, DataComponentPatch dataComponentPatch)
    {
        return null;
    }

    @Override
    public String getReadOnlyStack()
    {
        return group + ":" + variant;
    }

    @Override
    public Class<String> getStackClass()
    {
        return String.class;
    }

    @Override
    public @NotNull Object getSource()
    {
        return group;
    }

    @Override
    public Class<?> getSourceClass()
    {
        return String.class;
    }

    @Override
    public String getModId()
    {
        return "beyonddimensions_test";
    }

    @Override
    public boolean isEmpty()
    {
        return false;
    }

    @Override
    public IStackKey<String> getEmpty()
    {
        return PROTOTYPE;
    }

    @Override
    public String getEmptyStack()
    {
        return "";
    }

    @Override
    public String copyStack()
    {
        return getReadOnlyStack();
    }

    @Override
    public String copyStackWithCount(long count)
    {
        return getReadOnlyStack() + "x" + count;
    }

    @Override
    public long getVanillaMaxStackSize()
    {
        return maxStack;
    }

    @Override
    public long getCustomMaxStackSize()
    {
        return maxStack;
    }

    @Override
    public boolean hasTag(TagKey<?> tagKey)
    {
        return false;
    }

    @Override
    public Stream<? extends TagKey<?>> getTags()
    {
        return Stream.empty();
    }

    @Override
    public boolean isSame(IStackKey<?> other)
    {
        return other instanceof TestStackKey o && this.group.equals(o.group);
    }

    @Override
    public boolean isSameTypeSameComponents(IStackKey<?> other)
    {
        return equals(other);
    }

    @Override
    public void serialize(RegistryFriendlyByteBuf buf)
    {
    }

    @Override
    public @NotNull IStackKey<String> deserialize(RegistryFriendlyByteBuf buf)
    {
        return this;
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.Provider levelRegistryAccess)
    {
        CompoundTag tag = new CompoundTag();
        tag.putString("group", group);
        tag.putString("variant", variant);
        tag.putLong("max", maxStack);
        return tag;
    }

    @Override
    public @NotNull IStackKey<String> deserializeNBT(CompoundTag nbt, HolderLookup.Provider levelRegistryAccess)
    {
        return new TestStackKey(nbt.getString("group"), nbt.getString("variant"), nbt.contains("max") ? nbt.getLong("max") : 64L);
    }

    @Override
    public @NotNull IStackRender getRender()
    {
        return EmptyStackKeyRender.INSTANCE;
    }

    @Override
    public @NotNull String getRenderStack()
    {
        return getReadOnlyStack();
    }

    @Override
    public boolean equals(Object o)
    {
        if (this == o) return true;
        if (!(o instanceof TestStackKey that)) return false;
        return maxStack == that.maxStack && group.equals(that.group) && variant.equals(that.variant);
    }

    @Override
    public int hashCode()
    {
        return Objects.hash(group, variant, maxStack);
    }

    @Override
    public String toString()
    {
        return "TestKey(" + group + ":" + variant + ")";
    }
}
