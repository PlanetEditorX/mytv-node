package top.yogiczy.mytv.tv

import com.mytvnode.node.NodeServerService
import com.mytvnode.node.NodeStatus
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSourceList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourceList
import top.yogiczy.mytv.tv.ui.utils.Configs

/**
 * 内嵌聚合服务的接入层。
 *
 * 做两件事：
 *  1. 把本机服务输出的 M3U / EPG 注册成默认订阅源（用户无感，开箱即播）
 *  2. 拉起 Node 常驻服务
 *
 * 必须在 AppData.init() 之后调用（依赖 SP 初始化）。
 */
object NodeIntegration {

    /** 上游占位源，用于判断用户是不是「还没配过源」 */
    private const val PLACEHOLDER_HOST = "1.2.3.4"

    fun bootstrap(context: android.content.Context) {
        // :node 进程里也会走 Application.onCreate，不能重复拉起
        if (!NodeStatus.isMainProcess) return

        runCatching { seedSources() }
            .onFailure { android.util.Log.e("NodeIntegration", "注入内置源失败", it) }

        if (NodeStatus.enabled(context)) {
            NodeServerService.start(context)
        }
    }

    /**
     * 注入内置源，只在缺失时添加，不覆盖用户已有的源。
     * 若当前源还是上游占位源（说明用户从未配置），自动切到内置源。
     */
    fun seedSources() {
        val builtin = IptvSource(name = NodeStatus.SOURCE_NAME, url = NodeStatus.M3U_URL)

        val list = Configs.iptvSourceList
        if (list.none { it.url == NodeStatus.M3U_URL }) {
            Configs.iptvSourceList = IptvSourceList(list + builtin)
        }

        val current = Configs.iptvSourceCurrent
        val untouched = current.url.isBlank() || current.url.contains(PLACEHOLDER_HOST)
        if (untouched) {
            Configs.iptvSourceCurrent = builtin
        }

        val epgList = Configs.epgSourceList
        if (epgList.none { it.url == NodeStatus.EPG_URL }) {
            Configs.epgSourceList =
                EpgSourceList(epgList + EpgSource(name = NodeStatus.EPG_NAME, url = NodeStatus.EPG_URL))
        }
    }
}
