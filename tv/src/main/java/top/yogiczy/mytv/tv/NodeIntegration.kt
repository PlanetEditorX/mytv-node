package top.yogiczy.mytv.tv

import com.mytvnode.node.NodeConfig
import com.mytvnode.node.NodePort
import com.mytvnode.node.NodeRuntime
import com.mytvnode.node.NodeServerService
import com.mytvnode.node.NodeStatus
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSourceList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourceList
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.tv.ui.utils.Configs

/**
 * 内嵌聚合服务的接入层。
 *
 * 做三件事：
 *  1. 仲裁本机服务端口（同机 Docker 版占着 1905 时自动让位）
 *  2. 把本机服务输出的 M3U / EPG 注册成默认订阅源（用户无感，开箱即播）
 *  3. 拉起 Node 常驻服务
 *
 * 必须在 AppData.init() 之后调用（依赖 SP 初始化）。
 */
object NodeIntegration {

    /** 上游占位源，用于判断用户是不是「还没配过源」 */
    private const val PLACEHOLDER_HOST = "1.2.3.4"

    /** 旧版内置源名称：内置本来就是本机，去掉冗余后缀需要迁移存量配置 */
    private const val LEGACY_SOURCE_NAME = "内置聚合源（本机）"
    private const val LEGACY_EPG_NAME = "内置节目单（本机）"

    fun bootstrap(context: android.content.Context) {
        // :node 进程里也会走 Application.onCreate，不能重复拉起
        if (!NodeStatus.isMainProcess) return

        // ViewModel 侧（抓源进度、隐藏规则提示）没有 Context，这里注入一次数据目录入口
        runCatching { NodeRuntime.attach(context) }

        // 端口要在注入订阅源之前定下来，否则拼出来的 M3U 地址指向错误的端口
        runCatching { NodeStatus.applyPort(NodePort.resolve(context, force = false)) }
            .onFailure { android.util.Log.e("NodeIntegration", "仲裁端口失败", it) }

        // 兼容模式决定订阅地址带不带 ?relay=，同样要在拼地址之前就位
        NodeStatus.m3uQuery = Configs.subscriptionCompatMode.query

        // 出站代理先落到服务端配置里：服务只在启动时读一次 system-config.json
        runCatching { applyProxy(context) }
            .onFailure { android.util.Log.e("NodeIntegration", "应用代理配置失败", it) }

        runCatching { seedSources() }
            .onFailure { android.util.Log.e("NodeIntegration", "注入内置源失败", it) }

        if (NodeStatus.enabled(context)) {
            NodeServerService.start(context)
        }
    }

    /**
     * 把 App 里配的代理写进聚合服务的 `system-config.json`。
     *
     * 空值不写：那种情况下服务端「设置 → 网络代理」里填过的东西保持原样，
     * 只有用户在 App 里显式填了值才覆盖。改完必须重启服务才生效。
     */
    fun applyProxy(context: android.content.Context): Boolean {
        val proxy = Configs.nodeProxyUrl.trim()

        if (proxy.isNotEmpty()) {
            val changed = NodeConfig.writeProxy(context, proxy)
            Configs.nodeProxyApplied = true
            return changed
        }

        // 输入框是空的，有两种情况要分开处理：
        //  - 从没设过：不碰服务端，否则会把管理台里手填的代理删掉
        //  - App 设过、现在被清空：必须真的把 proxy 删掉，否则「清空」等于没做
        if (!Configs.nodeProxyApplied) return false
        Configs.nodeProxyApplied = false
        return NodeConfig.writeProxy(context, "")
    }

    /**
     * 切换订阅兼容模式后重排订阅地址。
     *
     * 只改本机 M3U 地址的查询串（`?relay=` 由上游解释），订阅列表与当前源跟着换一次；
     * 频道内容本身不变，但已经拉下来的清单是旧地址，调用方应触发一次重新加载。
     */
    fun applyCompatMode(mode: Configs.SubscriptionCompatMode) {
        if (!NodeStatus.isMainProcess) return
        NodeStatus.m3uQuery = mode.query
        runCatching { seedSources() }
            .onFailure { android.util.Log.e("NodeIntegration", "切换兼容模式后更新订阅源失败", it) }
    }


    /**
     * 重新对齐订阅源地址。
     *
     * 服务进程可能在运行中换了端口（上一轮 EADDRINUSE 后让位），主进程必须跟着改，
     * 否则订阅还指着旧端口，播不出来。拉频道前调一次，成本是一次小文件读。
     */
    fun refreshSources() {
        if (!NodeStatus.isMainProcess) return
        // AppData.init 之前调用会抛未初始化异常，直接当作「还不用对齐」处理
        val filesDir = runCatching { Globals.fileDir }.getOrNull() ?: return
        val cached = NodePort.cachedPortIn(filesDir) ?: return
        if (cached == NodeStatus.port) return

        NodeStatus.applyPort(cached)
        runCatching { seedSources() }
            .onFailure { android.util.Log.e("NodeIntegration", "端口变更后更新订阅源失败", it) }
    }

    /**
     * 注入内置源，只在缺失时添加，不覆盖用户已有的源。
     * 若当前源还是上游占位源（说明用户从未配置），自动切到内置源。
     */
    fun seedSources() {
        val m3uUrl = NodeStatus.M3U_URL
        val epgUrl = NodeStatus.EPG_URL
        val builtin = IptvSource(name = NodeStatus.SOURCE_NAME, url = m3uUrl)

        // 清掉本机服务在旧端口上留下的地址，避免端口切换后列表里堆一堆失效源；
        // 顺便把旧版「内置聚合源（本机）」统一改名为「内置聚合源」。
        val list = Configs.iptvSourceList
            .filterNot { isOwnM3u(it.url) && it.url != m3uUrl }
            .map { source ->
                if (isOwnM3u(source.url)) source.copy(name = NodeStatus.SOURCE_NAME) else source
            }
        if (list.none { it.url == m3uUrl }) {
            Configs.iptvSourceList = IptvSourceList(list + builtin)
        } else if (list != Configs.iptvSourceList) {
            Configs.iptvSourceList = IptvSourceList(list)
        }

        val current = Configs.iptvSourceCurrent
        val untouched = current.url.isBlank() || current.url.contains(PLACEHOLDER_HOST)
        when {
            untouched || (isOwnM3u(current.url) && current.url != m3uUrl) ->
                Configs.iptvSourceCurrent = builtin

            isOwnM3u(current.url) && current.name != NodeStatus.SOURCE_NAME ->
                Configs.iptvSourceCurrent = current.copy(name = NodeStatus.SOURCE_NAME)
        }

        val epgList = Configs.epgSourceList
            .filterNot { isOwnEpg(it.url) && it.url != epgUrl }
            .map { source ->
                if (isOwnEpg(source.url)) source.copy(name = NodeStatus.EPG_NAME) else source
            }
        val builtinEpg = EpgSource(name = NodeStatus.EPG_NAME, url = epgUrl)
        if (epgList.none { it.url == epgUrl }) {
            Configs.epgSourceList = EpgSourceList(epgList + builtinEpg)
        } else if (epgList != Configs.epgSourceList) {
            Configs.epgSourceList = EpgSourceList(epgList)
        }

        // 节目单也跟着走内置：上游默认指向 live.fanmingming.com，连不上要白等 10 秒；
        // 而聚合服务本身就产出等价的全量 EPG，直接本机拿，零外网依赖。
        // 只在首次迁移、或当前指向的是本服务旧端口时才改，避免覆盖用户手选的节目单。
        val epgCurrent = Configs.epgSourceCurrent
        val epgUntouched = epgCurrent.url.isBlank() || isUpstreamDefaultEpg(epgCurrent.url)
        val ownEpgStale = isOwnEpg(epgCurrent.url) && epgCurrent.url != epgUrl
        if ((epgUntouched && !Configs.epgBuiltinMigrated) || ownEpgStale) {
            Configs.epgSourceCurrent = builtinEpg
            Configs.epgBuiltinMigrated = true
        } else if (isOwnEpg(epgCurrent.url) && epgCurrent.name != NodeStatus.EPG_NAME) {
            Configs.epgSourceCurrent = epgCurrent.copy(name = NodeStatus.EPG_NAME)
        }

        migrateLegacySourceRefs()
    }

    /** 旧名「内置聚合源（本机）」在聚合白名单/源优先级里可能被引用，改名时一并替换 */
    private fun migrateLegacySourceRefs() {
        val aggregateNames = Configs.iptvAggregateSourceNames
        if (LEGACY_SOURCE_NAME in aggregateNames) {
            Configs.iptvAggregateSourceNames = aggregateNames
                .map { if (it == LEGACY_SOURCE_NAME) NodeStatus.SOURCE_NAME else it }
                .toSet()
        }

        val priority = Configs.iptvSourcePriority
        if (LEGACY_SOURCE_NAME in priority.names) {
            Configs.iptvSourcePriority = priority.copy(
                names = priority.names.map {
                    if (it == LEGACY_SOURCE_NAME) NodeStatus.SOURCE_NAME else it
                }
            )
        }
    }

    /** 上游内置的默认节目单地址，用来判断用户是否从未配置过节目单 */
    private fun isUpstreamDefaultEpg(url: String) =
        url.contains("live.fanmingming.com/e.xml")

    /** 本机 M3U（可能带 `?relay=` 兼容参数，所以不能只看 endsWith） */
    private fun isOwnM3u(url: String) =
        url.startsWith("http://127.0.0.1:") && url.contains("/interface.m3u")

    private fun isOwnEpg(url: String) =
        url.startsWith("http://127.0.0.1:") && url.contains("/playback.xml")
}
