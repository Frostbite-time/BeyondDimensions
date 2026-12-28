package com.wintercogs.beyonddimensions.util;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;

import java.util.UUID;

public class PlayerNameHelper
{
    public static final String UNKNOWN_PLAYER = "Unknown";

    /**
     * 根据uuid查询玩家名称
     * <p>优先查询在线玩家数据</p>
     * <p>其次是缓存数据</p>
     *
     * @param uuid         玩家id
     * @param infoProvider 提供数据的服务器
     * @return 玩家名称
     */
    public static String getPlayerNameByUUID(UUID uuid, MinecraftServer infoProvider)
    {

        // 在线查询
        ServerPlayer onlinePlayer = infoProvider.getPlayerList().getPlayer(uuid);
        if (onlinePlayer != null)
        {
            return onlinePlayer.getGameProfile().name();
        }

        // 缓存查询
        // profileResolver 会在当前线程联网查询，这里只读本地的 usercache.json
        return infoProvider.services().nameToIdCache().get(uuid).map(NameAndId::name).orElse(UNKNOWN_PLAYER);
    }
}
