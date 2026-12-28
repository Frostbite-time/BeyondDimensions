package com.wintercogs.beyonddimensions.util;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

import java.util.function.Function;

/**
 * 当前世界与 1.21.1 的关系。旧数据本身不一定带有版本，所有“这份数据是谁写的”的判断都依据它。
 * 由 NetRegistryIndex 判定并保存，在读取任何区块与玩家之前设置
 */
public enum SaveOrigin implements StringRepresentable
{
    /**
     * 只由 26.x 写过
     */
    CURRENT("current"),
    /**
     * 直接由 1.21.1 升级而来，旧网络已按原编号导入
     */
    IMPORTED("imported"),
    /**
     * 1.21.1 之后先用其他 26.x 打开过：旧网络没有导入，同一个编号可能先后属于两个网络
     */
    MIXED("mixed");

    public static final EnumCodec<SaveOrigin> CODEC = StringRepresentable.fromEnum(SaveOrigin::values);

    /**
     * 物品绑定的网络编号，写成 {@code {id: 编号}}；其他版本写的是单独的数字，由此认出绑定的来历
     */
    public static final Codec<Integer> BOUND_NET_ID = Codec.either(Codec.INT.fieldOf("id").codec(), Codec.INT)
            .xmap(saved -> saved.map(Function.identity(), SaveOrigin::boundByOtherVersion), Either::left);

    // 区块在工作线程上读取
    private static volatile SaveOrigin world = CURRENT;

    private final String name;

    SaveOrigin(String name)
    {
        this.name = name;
    }

    public static SaveOrigin ofWorld()
    {
        return world;
    }

    public static void setWorld(SaveOrigin origin)
    {
        world = origin;
    }

    // 混合的世界里旧编号可能指向别人的网络，需要玩家重新绑定
    private static int boundByOtherVersion(int netId)
    {
        return world == MIXED ? -1 : netId;
    }

    @Override
    public String getSerializedName()
    {
        return name;
    }
}
