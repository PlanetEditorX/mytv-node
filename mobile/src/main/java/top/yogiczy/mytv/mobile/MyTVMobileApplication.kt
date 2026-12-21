package top.yogiczy.mytv.mobile

import android.app.Application
import com.mytvnode.node.NodePort
import com.mytvnode.node.NodeRuntime
import com.mytvnode.node.NodeServerService
import com.mytvnode.node.NodeStatus
import top.yogiczy.mytv.core.data.AppData

/**
 * 手机版 Application。
 *
 * 与 TV 版共用同一套 core:data 与内嵌 node 聚合服务：
 * 启动时初始化数据目录 → 仲裁 node 端口 → 把订阅地址切到「兼容（.m3u8 后缀）」模式
 * （手机侧用 Media3 播放，裸标识地址它认不出来）→ 拉起 :node 常驻服务。
 */
class MyTVMobileApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        AppData.init(this)

        runCatching { NodeRuntime.attach(this) }
        runCatching { NodeStatus.applyPort(NodePort.resolve(this, force = false)) }

        NodeStatus.m3uQuery = RELAY_QUERY

        if (NodeStatus.enabled(this)) {
            runCatching { NodeServerService.start(this) }
        }
    }

    companion object {
        /** 手机版固定走 `?relay=1`：清单直出且地址带 .m3u8，Media3 可直接起播 */
        const val RELAY_QUERY = "?relay=1"
    }
}
