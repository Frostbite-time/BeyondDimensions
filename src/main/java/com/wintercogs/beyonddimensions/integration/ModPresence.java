package com.wintercogs.beyonddimensions.integration;

import net.minecraftforge.fml.ModList;
import org.apache.maven.artifact.versioning.InvalidVersionSpecificationException;
import org.apache.maven.artifact.versioning.VersionRange;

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

    /**
     * 模组已加载、未被启动开关关闭且版本在 versionRange（Maven 写法）内；范围为空时只看是否加载并启用
     */
    public static boolean isLoaded(String modId, String versionRange)
    {
        if (!isLoaded(modId))
            return false;
        if (versionRange.isEmpty())
            return true;
        VersionRange range;
        try
        {
            range = VersionRange.createFromVersionSpec(versionRange);
        }
        catch (InvalidVersionSpecificationException e)
        {
            throw new IllegalArgumentException("Invalid version range for " + modId + ": " + versionRange, e);
        }
        return ModList.get().getModContainerById(modId)
                .map(mod -> range.containsVersion(mod.getModInfo().getVersion()))
                .orElse(false);
    }
}
