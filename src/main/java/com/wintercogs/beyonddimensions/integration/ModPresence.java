package com.wintercogs.beyonddimensions.integration;

import net.neoforged.fml.ModList;

public final class ModPresence
{
    private ModPresence()
    {
    }

    /**
     * 目标模组已安装，且对应的 BD 联动开关未被启动配置关闭。
     */
    public static boolean isLoaded(String modId)
    {
        return isRawLoaded(modId) && IntegrationSwitches.isEnabled(modId);
    }

    /**
     * 仅检查目标模组本身是否已安装，忽略 BD 的联动开关（适用于纯 UI 避让等不加载目标模组类的场景）。
     */
    public static boolean isRawLoaded(String modId)
    {
        return ModList.get().isLoaded(modId);
    }
}
