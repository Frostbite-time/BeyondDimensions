package com.wintercogs.beyonddimensions.client.ui.storage

import com.wintercogs.beyonddimensions.Config
import com.wintercogs.beyonddimensions.config.ClientConfigRuntime
import net.minecraft.resources.ResourceLocation

/** 玩家选的工作台与工作区是否展开：所有存储界面共用，写进客户端配置 */
object StorageWorkbenchChoice {
    @JvmStatic
    fun select(id: String) {
        if (id == ClientConfigRuntime.storageWorkbench) return
        ClientConfigRuntime.storageWorkbench = id
        Config.INSTANCE.clientConfig.STORAGE_WORKBENCH.set(id)
        Config.INSTANCE.clientConfig.STORAGE_WORKBENCH.save()
    }

    @JvmStatic
    fun show(shown: Boolean) {
        if (shown == ClientConfigRuntime.storageWorkbenchShown) return
        ClientConfigRuntime.storageWorkbenchShown = shown
        Config.INSTANCE.clientConfig.STORAGE_WORKBENCH_SHOWN.set(shown)
        Config.INSTANCE.clientConfig.STORAGE_WORKBENCH_SHOWN.save()
    }

    /** 配方查看器把配方填进某个工作台后调用：换到它并展开工作区，让玩家看到填好的输入 */
    @JvmStatic
    fun reveal(workbench: ResourceLocation) {
        select(workbench.toString())
        show(true)
    }
}
