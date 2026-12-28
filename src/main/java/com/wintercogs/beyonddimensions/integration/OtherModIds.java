package com.wintercogs.beyonddimensions.integration;

import java.util.List;

public final class OtherModIds
{
    public static final String MEKANISM = "mekanism";
    public static final String AE2 = "ae2";
    public static final String EMI = "emi";
    public static final String JEI = "jei";
    public static final String JADE = "jade";
    public static final String KUBEJS = "kubejs";
    public static final String POLYMORPH = "polymorph";
    public static final String APPMEK = "appmek";
    public static final String APPFLUX = "appflux";
    public static final String CURIOS = "curios";
    public static final String JE_CHARACTERS = "jecharacters";
    public static final String REFINED_STORAGE = "refinedstorage";
    public static final String RS_MEK_INTEGRATION = "refinedstorage_mekanism_integration";
    public static final String INDUSTRIAL_FOREGOING_SOULS = "industrialforegoingsouls";
    public static final String SOULPLIED_ENERGISTICS = "soulplied_energistics";
    public static final String ARS_NOUVEAU = "ars_nouveau";
    public static final String ARS_ENG = "arseng";
    public static final String BOTANIA = "botania";
    public static final String APPBOT = "appbot";
    public static final String REFINED_TYPES = "refinedtypes";
    public static final String CREATE = "create";

    /**
     * 26.4 上可用的内置联动模块的 modid 列表，用于生成启动配置中的独立开关；其余模组有 26.4 版本后再加回来。
     */
    public static final List<String> ALL_MODULES = List.of(
            AE2,
            MEKANISM,
            CURIOS,
            JEI,
            JADE
    );

    private OtherModIds()
    {
    }
}
