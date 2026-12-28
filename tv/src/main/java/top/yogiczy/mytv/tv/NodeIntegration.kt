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
 *  2. 按用户配置决定要不要把本机服务输出的 M3U / EPG 注册成订阅源
 *  3. 按需拉起 / 停止 Node 常驻服务
 *
 * 默认不开箱即用：新装机的订阅列表是空的，用户自己添加直播源后才会把本机
 * 服务注册进来并启动。聚合服务只是「把用户自己的源汇总一下」的工具，
 * 不内置任何内容源。
 *
 * 必须在 AppData.init() 之后调用（依赖 SP 初始化）。
 */
object NodeIntegration {

    /** 上游占位源，用于判断用户是不是「还没配过源」 */
    private const val PLACEHOLDER_HOST = "1.2.3.4"

    /** 旧版内置源名称：内置本来就是本机，去掉冗余后缀需要迁移存量配置 */
    private const val LEGACY_SOURCE_NAME = "内置聚合源（本机）"
    private const val LEGACY_EPG_NAME = "内置节目单（本机）"

    private var appContext: android.content.Context? = null

    /** 本进程是否拉起过服务。用来判断「停」有没有必要，避免对没启动过的服务 send stop 弹通知 */
    private var startedInSession = false

    fun bootstrap(context: android.content.Context) {
        // :node 进程里也会走 Application.onCreate，不能重复拉起
        if (!NodeStatus.isMainProcess) return

        appContext = context.applicationContext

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

        // 旧版本 APK 内置的源码在升级后必须清掉：APK 现在只带依赖，源码只能用户导入
        runCatching { com.mytvnode.node.NodeEngine.purgeLegacy(context) }
            .onFailure { android.util.Log.e("NodeIntegration", "清理旧内置引擎失败", it) }

        runCatching { seedSources() }
            .onFailure { android.util.Log.e("NodeIntegration", "同步内置源失败", it) }

        syncService(context)
    }

    /**
     * 是否该运行聚合服务。
     *
     * 引擎是用户自己导入的，导入即视为「用户已配置」：默认就启动；
     * 只有用户在设置里显式关闭才不跑。没导入引擎时永远不拉起 :node。
     */
    fun shouldRun(context: android.content.Context): Boolean {
        if (!com.mytvnode.node.NodeEngine.isInstalled(context)) return false
        return NodeStatus.explicitEnabled(context) ?: true
    }

    /** 用户是否导入过聚合引擎 */
    fun engineInstalled(context: android.content.Context): Boolean =
        com.mytvnode.node.NodeEngine.isInstalled(context)

    /** 无 Context 版本（ViewModel 用；bootstrap 时已注入 Context） */
    fun engineInstalled(): Boolean = appContext?.let { engineInstalled(it) } ?: false

    /** 用户自己的订阅源至少一条（排除本机聚合源、占位源） */
    fun hasOwnSources(): Boolean = Configs.iptvSourceList.any { isUserSource(it.url) }

    private fun isUserSource(url: String): Boolean =
        url.isNotBlank() && !isOwnM3u(url) && !isOwnEpg(url) && !url.contains(PLACEHOLDER_HOST)

    /** 按当前配置启停服务，幂等 */
    fun syncService(context: android.content.Context) {
        if (!NodeStatus.isMainProcess) return
        if (shouldRun(context)) {
            startedInSession = true
            NodeServerService.start(context)
            return
        }
        // 没跑过就别发 stop：ACTION_STOP 走 startService，会把服务拉起来再停，闪一下前台通知
        val explicitOff = NodeStatus.explicitEnabled(context) == false
        if (!startedInSession && !explicitOff && !NodeStatus.lastReady(context)) return
        NodeServerService.stop(context)
        startedInSession = false
    }

    /** 用户在设置页显式开关聚合服务 */
    fun setServiceEnabled(context: android.content.Context, on: Boolean) {
        if (!NodeStatus.isMainProcess) return
        startedInSession = on
        NodeStatus.setEnabled(context, on)
        runCatching { seedSources() }
            .onFailure { android.util.Log.e("NodeIntegration", "切换聚合服务后同步源失败", it) }
    }

    /**
     * 直播间列表变化后调用（新增/删除源、推送、云端恢复）：
     * 重新对齐内置源条目，并按需启停聚合服务。
     */
    fun onSourcesChanged() {
        if (!NodeStatus.isMainProcess) return
        val context = appContext ?: return
        runCatching { seedSources() }
            .onFailure { android.util.Log.e("NodeIntegration", "同步内置源失败", it) }
        runCatching { syncService(context) }
            .onFailure { android.util.Log.e("NodeIntegration", "启停聚合服务失败", it) }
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
     * 同步内置源条目。
     *
     * 只有该跑服务（用户自己配过源，或显式打开开关）时才把本机 M3U / EPG 注册进列表；
     * 否则把旧的内置条目摘掉，并把当前源退回用户自己的源——避免列表里留着指向
     * 未启动服务的死链，也避免把「内置源」当成默认内容。
     * 绝不覆盖用户自己的源，也不把当前源强行切到内置源。
     */
    fun seedSources() {
        val wantBuiltin = appContext?.let { shouldRun(it) } ?: false
        val m3uUrl = NodeStatus.M3U_URL
        val epgUrl = NodeStatus.EPG_URL

        // 先摘掉本机服务在旧端口上留下的地址，避免端口切换后堆一堆失效源
        val list = Configs.iptvSourceList.filterNot { isOwnM3u(it.url) }
        val nextList = if (wantBuiltin) list + IptvSource(NodeStatus.SOURCE_NAME, m3uUrl) else list
        if (nextList != Configs.iptvSourceList.toList()) {
            Configs.iptvSourceList = IptvSourceList(nextList)
        }

        val current = Configs.iptvSourceCurrent
        val currentIsBuiltin = isOwnM3u(current.url)
        val currentUnset = current.url.isBlank() || current.url.contains(PLACEHOLDER_HOST)
        when {
            // 服务不该跑（或换了端口），当前却指向内置源：退回用户自己的源
            currentIsBuiltin && (!wantBuiltin || current.url != m3uUrl) ->
                Configs.iptvSourceCurrent = firstUserSource() ?: IptvSource()

            currentIsBuiltin && current.name != NodeStatus.SOURCE_NAME ->
                Configs.iptvSourceCurrent = current.copy(name = NodeStatus.SOURCE_NAME)

            // 从没配过当前源：优先用户自己的源；只导入了引擎时就直接用本机聚合源
            currentUnset -> {
                val first = firstUserSource()
                if (first != null) {
                    Configs.iptvSourceCurrent = first
                } else if (wantBuiltin) {
                    Configs.iptvSourceCurrent = IptvSource(NodeStatus.SOURCE_NAME, m3uUrl)
                }
            }
        }

        val epgList = Configs.epgSourceList.filterNot { isOwnEpg(it.url) }
        val nextEpgList = if (wantBuiltin) epgList + EpgSource(NodeStatus.EPG_NAME, epgUrl) else epgList
        if (nextEpgList != Configs.epgSourceList.toList()) {
            Configs.epgSourceList = EpgSourceList(nextEpgList)
        }

        val epgCurrent = Configs.epgSourceCurrent
        if (isOwnEpg(epgCurrent.url) && !wantBuiltin) {
            Configs.epgSourceCurrent = EpgSource()
        } else if (isOwnEpg(epgCurrent.url) && epgCurrent.name != NodeStatus.EPG_NAME) {
            Configs.epgSourceCurrent = epgCurrent.copy(name = NodeStatus.EPG_NAME)
        }

        migrateLegacySourceRefs()
    }

    private fun firstUserSource(): IptvSource? =
        Configs.iptvSourceList.firstOrNull { isUserSource(it.url) }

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

    /** 本机 M3U（可能带 `?relay=` 兼容参数，所以不能只看 endsWith） */
    private fun isOwnM3u(url: String) =
        url.startsWith("http://127.0.0.1:") && url.contains("/interface.m3u")

    private fun isOwnEpg(url: String) =
        url.startsWith("http://127.0.0.1:") && url.contains("/playback.xml")
}
