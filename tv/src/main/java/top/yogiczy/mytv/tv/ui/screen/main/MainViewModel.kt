package top.yogiczy.mytv.tv.ui.screen.main

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.mytvnode.node.NodePlaylistRules
import com.mytvnode.node.NodeRuntime
import com.mytvnode.node.NodeStatus
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavoriteList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLineList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.match
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourceList
import top.yogiczy.mytv.core.data.network.HttpException
import top.yogiczy.mytv.core.data.repositories.epg.EpgAggregator
import top.yogiczy.mytv.core.data.repositories.epg.EpgRepository
import top.yogiczy.mytv.tv.ai.EpgHealth
import top.yogiczy.mytv.core.data.repositories.iptv.IptvRepository
import top.yogiczy.mytv.core.data.utils.AggregateChannelProcessor
import top.yogiczy.mytv.core.data.utils.ChannelAlias
import top.yogiczy.mytv.core.data.utils.ChannelLineOrdering
import top.yogiczy.mytv.core.data.utils.ChannelUtil
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.tv.NodeIntegration
import top.yogiczy.mytv.tv.sync.CloudSync
import top.yogiczy.mytv.tv.sync.CloudSyncData
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.material.SnackbarType
import top.yogiczy.mytv.tv.ui.utils.Configs
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Calendar

class MainViewModel : ViewModel() {
    private val log = Logger.create("MainViewModel")

    private val _uiState = MutableStateFlow<MainUiState>(MainUiState.Loading())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    /**
     * 「隐藏规则生效」的一次性提示。
     *
     * 聚合源首轮抓完四五百条，规则一挂上去只剩两百多个台，用户第一反应是「坏了」。
     * 这里把「少了多少、为什么少」摊开讲一次；同一条规则只提一次，规则条数变了才再提。
     */
    private val _nodeRuleHint = MutableStateFlow<String?>(null)
    val nodeRuleHint: StateFlow<String?> = _nodeRuleHint.asStateFlow()

    fun consumeNodeRuleHint() {
        _nodeRuleHint.value = null
    }

    private var _lastJob: Job? = null

    var needRefresh: () -> Unit = {}

    init {
        viewModelScope.launch {
            pullCloudSyncData()
            init()
            _lastJob?.join()
            refreshOtherIptvSource()
        }
    }

    fun init() {
        _lastJob?.cancel()
        _lastJob = viewModelScope.launch {
            ChannelAlias.refresh()
            awaitBuiltinSource()
            refreshChannel()
            refreshEpg()
            mergeEpgMetadata()
        }
    }

    /**
     * 当前直播源是内置聚合源时，先等本机 Node 服务就绪。
     *
     * 首次启动要解包服务源码并完成首轮抓源（1-3 分钟），这段等待如果直接
     * 走拉取会立刻失败、用户只看到「加载失败」，所以在拉取前挡住。
     * 等待期间用户手动换源就立即放行，不阻塞自定义源的使用。
     */
    private suspend fun awaitBuiltinSource() {
        // 服务进程可能因为端口冲突让过位，先把订阅地址对齐再判断
        runCatching { NodeIntegration.refreshSources() }

        if (Configs.iptvSourceCurrent.url != NodeStatus.M3U_URL) return

        var waitedMs = 0
        var lastText = ""
        while (waitedMs < 240_000) {
            if (Configs.iptvSourceCurrent.url != NodeStatus.M3U_URL) return
            // NodeStatus 是「进程内」状态，UI 进程读不到 :node 进程置的就绪标记，
            // 唯一可靠的判断是直接问服务：端口通了、频道表也生成好了才算就绪
            if (builtinM3uReady()) return
            // 服务进程可能刚换了端口，每轮重对齐一次（没变化时只是一次小文件读）
            runCatching { NodeIntegration.refreshSources() }
            // 文案没变就不重建状态对象，避免等待期间无意义的重组
            val text = builtinWaitingText(waitedMs.toLong())
            if (text != lastText) {
                lastText = text
                _uiState.value = MainUiState.Loading(text)
            }
            delay(2000)
            waitedMs += 2000
        }
    }

    /**
     * 首轮抓源的等待文案。
     *
     * 原来是「内置聚合服务首次抓源中，约 2 分钟…」一路到底——用户看不出是在抓源、
     * 卡死，还是压根起不来。服务现在会上报进度，这里直接翻译成一句话。
     */
    private suspend fun builtinWaitingText(waitedMs: Long): String {
        val progress = withContext(Dispatchers.IO) {
            runCatching { NodeRuntime.readProgress() }.getOrNull()
        }

        if (progress != null && progress.isFailed) {
            return "内置聚合服务抓源失败：${progress.detail.ifBlank { "详见运行日志" }}"
        }

        if (progress == null || progress.stage == "boot") {
            return if (waitedMs < 15_000) "正在启动内置聚合服务…"
            else "内置聚合服务首次抓源中，约 2 分钟…"
        }

        val roundSec = progress.roundElapsedMs() / 1000
        return when (progress.stage) {
            "fetch" -> "抓取直播源：${progress.detail.ifBlank { "网络抓取中" }}（已 ${roundSec} 秒）"
            "build" -> buildString {
                append("生成播放列表")
                if (progress.groups > 0) append("：${progress.groups} 个分组")
                append("（已 ${roundSec} 秒）")
            }
            "ready" -> "播放列表已生成，正在加载…"
            else -> progress.detail.ifBlank { "正在启动内置聚合服务…" }
        }
    }

    /** 端口已监听、频道表已生成才算真就绪 */
    private suspend fun builtinM3uReady(): Boolean {
        // 不要用 HTTP 请求来探测：32 位进程堆上限只有 256MB，
        // 反复建连接读响应体会让堆一路涨到 OOM（实测 2 秒涨 24MB，直接撑爆）。
        // 频道表就在本进程可读的数据目录里，读文件几乎零分配。
        val filesDir = runCatching { Globals.fileDir }.getOrNull() ?: return false
        val table = File(File(filesDir, "iptv-data"), "interface.txt")
        if (!table.isFile || table.length() < 1024) return false
        return portAlive()
    }

    private suspend fun portAlive(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use { it.connect(InetSocketAddress("127.0.0.1", NodeStatus.port), 1200) }
            true
        }.getOrDefault(false)
    }

    private suspend fun pullCloudSyncData() {
        if (!Configs.cloudSyncAutoPull) return

        _uiState.value = MainUiState.Loading("拉取云端数据")
        runCatching {
            val syncData = CloudSync.pull()

            if (syncData != CloudSyncData.EMPTY) {
                syncData.apply()
                needRefresh()
            }
        }
    }

    /**
     * 聚合模式：把勾选的直播源全部抓一遍，按标准频道名合并线路、过滤出勾选频道，
     * 再重建成「央视 / 卫视 / 其他」三组。源自带分组在这里被完全忽略。
     *
     * 单个源抓取失败不影响其它源——聚合模式的价值就是把多个源的线路汇到一起，
     * 不能因为其中一个源挂了就整页失败。全部源都失败时才抛错走重试。
     */
    private suspend fun loadAggregateChannels(): ChannelGroupList = withContext(Dispatchers.IO) {
        val allSources = Configs.iptvSourceList
        val selectedNames = Configs.iptvAggregateSourceNames
        val sources = if (selectedNames.isEmpty()) allSources
        else allSources.filter { it.name in selectedNames }

        val usable = Configs.orderedSources(
            IptvSourceList(sources.ifEmpty { listOf(Configs.iptvSourceCurrent) }.toList())
        )
        _uiState.value = MainUiState.Loading("聚合 ${usable.size} 个直播源…")

        val results = usable.map { source ->
            async {
                source.name to runCatching {
                    IptvRepository(source).getChannelGroupList(Configs.iptvSourceCacheTime)
                }.getOrNull()
            }
        }.awaitAll().mapNotNull { (name, list) -> list?.let { name to it } }

        if (results.isEmpty()) {
            throw IllegalStateException("聚合失败：所有直播源都不可用")
        }

        AggregateChannelProcessor.merge(
            sourceLists = results.map { it.second },
            selectedChannels = Configs.iptvAggregateChannels,
            groupOf = { name -> Configs.aggregateGroupOf(name).label },
            presetOrder = Configs.aggregateChannelOrder(),
            sourceNames = results.map { it.first },
        )
    }

    private suspend fun refreshChannel() {
        // 全新安装不再预置任何源：先明确告诉用户去加自己的订阅地址，别假装在抓源
        if (!hasConfiguredSource()) {
            _uiState.value = MainUiState.Error(NEED_SOURCE_TEXT, needSource = true)
            return
        }

        _uiState.value = MainUiState.Loading("加载直播源")

        flow {
            emit(
                if (Configs.iptvAggregateMode) loadAggregateChannels()
                else IptvRepository(Configs.iptvSourceCurrent)
                    .getChannelGroupList(Configs.iptvSourceCacheTime)
            )
        }
            .retryWhen { e, attempt ->
                if (attempt >= Constants.NETWORK_RETRY_COUNT) return@retryWhen false
                if (e !is HttpException) return@retryWhen false

                _uiState.value =
                    MainUiState.Loading("加载直播源(${attempt + 1}/${Constants.NETWORK_RETRY_COUNT})...")
                delay(Constants.NETWORK_RETRY_INTERVAL)
                true
            }
            .catch {
                _uiState.value = MainUiState.Error(it.message)
            }
            // 聚合模式已按标准频道名合并过线路，不要再走一遍相似合并（会重复弹提示）；
            // 显示哪些频道由勾选清单控制，隐藏规则在聚合模式下也不生效。
            .map { if (Configs.iptvAggregateMode) it else mergeSimilarChannel(it) }
            .map { hybridChannel(it) }
            .map { groupList ->
                ChannelLineOrdering.reorderGroupList(
                    groupList = groupList,
                    orderOf = { Configs.iptvChannelLineOrderOf(it) },
                    sourcePriority = Configs.iptvSourcePriority,
                )
            }
            .map { groupList ->
                // 隐藏频道对界面生效，但设置页要能看到「被隐藏的那些台」才能取消隐藏，
                // 所以同时把隐藏前的全量留一份在状态里
                val visibleGroupList = if (Configs.iptvAggregateMode) groupList else hideChannels(groupList)
                _uiState.value = MainUiState.Ready(
                    channelGroupList = visibleGroupList,
                    rawChannelGroupList = groupList,
                    filteredChannelGroupList = withContext(Dispatchers.Default) {
                        ChannelGroupList(visibleGroupList.filter { it.name !in Configs.iptvChannelGroupHiddenList })
                            .withMetadata()
                    }
                )
                emitNodeRuleHint(visibleGroupList.channelList.size)
                visibleGroupList
            }
            .map { refreshChannelFavoriteList(Configs.iptvSourceCurrent, it) }
            .collect()
    }

    /** 可用的内容来源：用户自有源，或已导入的聚合引擎（引擎本身也是一种源） */
    private fun hasConfiguredSource(): Boolean =
        NodeIntegration.engineInstalled() ||
            NodeIntegration.hasOwnSources() ||
            isUserSource(Configs.iptvSourceCurrent.url)

    private fun isUserSource(url: String): Boolean =
        url.isNotBlank() && url != NodeStatus.M3U_URL && !url.contains("1.2.3.4")

    /**
     * 抓源完成时说明一句「频道为什么变少了」。
     *
     * 只在用内置聚合源、确实配了隐藏规则、且规则条数跟上次提示过的不一样时才提。
     * 条数没变就不重复念——每次开机都弹一遍等于没弹。
     *
     * @param shownCount 界面上实际显示的频道数（已过隐藏规则 / 相似合并 / 本 App 自己的隐藏）
     */
    private suspend fun emitNodeRuleHint(shownCount: Int) {
        if (Configs.iptvAggregateMode) return
        if (Configs.iptvSourceCurrent.url != NodeStatus.M3U_URL) return

        val hint = withContext(Dispatchers.IO) {
            runCatching {
                val rules = NodePlaylistRules.readCounts()
                if (rules.isEmpty) return@runCatching null
                if (rules.signature == NodePlaylistRules.lastHintedSignature()) return@runCatching null

                val raw = NodeRuntime.countChannels()
                NodePlaylistRules.markHinted(rules.signature)

                val head = if (raw > shownCount) "原始清单 $raw 条，显示 $shownCount 个频道"
                else "显示 $shownCount 个频道"
                "$head · 隐藏规则已应用：${rules.describe()}"
            }.getOrNull()
        }

        if (hint != null) _nodeRuleHint.value = hint
    }

    /**
     * 按名称隐藏频道。
     *
     * 规则三种写法：
     *  - `re:正则`  —— 正则匹配（设置页勾选生成的是下面两种，正则留给高级用法）
     *  - `=频道名`  —— 精确匹配，设置页勾选隐藏时写入的就是这种
     *  - 其它       —— 包含匹配，用于手填的粗筛关键词
     *
     * 正则编译失败一律退化为包含判断，用户手写的 `CCTV-1` 之类不该让规则整条失效。
     * 聚合源动辄上千个频道，逐个取消收藏不现实，这里在建列表时直接剔掉，
     * 列表、搜索、收藏入口一起干净。
     */
    private suspend fun hideChannels(channelGroupList: ChannelGroupList): ChannelGroupList =
        withContext(Dispatchers.Default) {
            val rules = Configs.iptvChannelHiddenList.map { it.trim() }.filter { it.isNotEmpty() }
            if (rules.isEmpty()) return@withContext channelGroupList

            val matchers = rules.map { rule ->
                when {
                    rule.startsWith("re:", ignoreCase = true) -> {
                        val regex = runCatching { Regex(rule.substring(3)) }.getOrNull()
                        if (regex != null) ({ name: String -> regex.containsMatchIn(name) })
                        else ({ name: String -> name.contains(rule.substring(3), true) })
                    }

                    rule.startsWith("=") -> {
                        val exact = rule.substring(1)
                        ({ name: String -> name.equals(exact, ignoreCase = true) })
                    }

                    else -> ({ name: String -> name.contains(rule, ignoreCase = true) })
                }
            }

            ChannelGroupList(
                channelGroupList
                    .map { group ->
                        group.copy(
                            channelList = ChannelList(
                                group.channelList.filterNot { channel ->
                                    matchers.any { it(channel.name) }
                                }
                            )
                        )
                    }
                    .filter { it.channelList.isNotEmpty() }
            )
        }

    private suspend fun mergeSimilarChannel(channelGroupList: ChannelGroupList): ChannelGroupList =
        withContext(Dispatchers.Default) {
            if (!Configs.iptvSimilarChannelMerge) return@withContext channelGroupList

            _uiState.value = MainUiState.Loading("合并相似频道")

            return@withContext ChannelGroupList(channelGroupList.map { group ->
                group.copy(
                    channelList = ChannelList(group.channelList
                        .groupBy { channel -> channel.standardName }
                        .map { (standardName, similarChannels) ->
                            if (similarChannels.size == 1) {
                                similarChannels.first()
                            } else {
                                val firstChannel = similarChannels.first()
                                val mergedLineList = similarChannels
                                    .asSequence()
                                    .flatMap { channel ->
                                        channel.lineList.asSequence().map { line ->
                                            line.copy(name = channel.name)
                                        }
                                    }
                                    .distinctBy { it.url }
                                    .toList()

                                firstChannel.copy(
                                    name = standardName,
                                    lineList = ChannelLineList(mergedLineList)
                                )
                            }
                        }
                    )
                )
            })
        }

    private suspend fun hybridChannel(channelGroupList: ChannelGroupList) =
        withContext(Dispatchers.Default) {
            if (Configs.iptvHybridMode != Configs.IptvHybridMode.DISABLE) {
                _uiState.value = MainUiState.Loading("自动添加网页源")
            }

            return@withContext when (Configs.iptvHybridMode) {
                Configs.IptvHybridMode.DISABLE -> channelGroupList
                Configs.IptvHybridMode.IPTV_FIRST -> {
                    ChannelGroupList(channelGroupList.map { group ->
                        group.copy(channelList = ChannelList(group.channelList.map { channel ->
                            channel.copy(
                                lineList = ChannelLineList(
                                    channel.lineList + ChannelUtil.getHybridWebViewLines(channel.epgName)
                                )
                            )
                        }))
                    })
                }

                Configs.IptvHybridMode.HYBRID_FIRST -> {
                    ChannelGroupList(channelGroupList.map { group ->
                        group.copy(channelList = ChannelList(group.channelList.map { channel ->
                            channel.copy(
                                lineList = ChannelLineList(
                                    ChannelUtil.getHybridWebViewLines(channel.epgName) + channel.lineList
                                )
                            )
                        }))
                    })
                }
            }
        }

    private suspend fun refreshEpg() {
        if (!Configs.epgEnable) return

        // 时间闸门只管「要不要联网刷新」，不管「要不要加载」。
        // 原来 0:00—2:00 直接 return：凌晨开机（尤其全新安装）一条节目单都不加载，
        // 界面上全是兜底的「00:00 — 23:59 精彩节目」。现在缓存照读，没缓存才抓一次。
        val beforeThreshold =
            Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < Configs.epgRefreshTimeThreshold
        if (beforeThreshold) {
            val threshold = Configs.epgRefreshTimeThreshold.toString().padStart(2, '0') + ":00"
            log.i("当前时间未到${threshold}，只读已有节目单缓存，不联网刷新")
        }

        if (_uiState.value is MainUiState.Ready) {
            EpgList.clearCache()
            val channelGroupList = (_uiState.value as MainUiState.Ready).channelGroupList

            flow {
                val epgSource = Configs.epgSourceFollowIptv
                    .takeIf { it }
                    ?.let {
                        val iptvRepository = IptvRepository(Configs.iptvSourceCurrent)
                        iptvRepository.getEpgUrl()?.let { epgUrl ->
                            EpgSource(
                                name = Configs.iptvSourceCurrent.name,
                                url = epgUrl,
                            )
                        }
                    } ?: Configs.epgSourceCurrent

                val sources =
                    (listOf(epgSource) + Configs.epgSourceList)
                        .filter { it.url.isNotBlank() }
                        .distinctBy { it.url }
                val result = EpgAggregator.load(
                    sources = sources,
                    allowRefresh = !beforeThreshold,
                    shiftMode = Configs.epgTimeShiftMode,
                )
                EpgHealth.update(result)
                emit(result.epgList)
            }
                .retryWhen { e, attempt ->
                    if (attempt >= Constants.NETWORK_RETRY_COUNT) return@retryWhen false
                    if (e !is HttpException) return@retryWhen false

                    delay(Constants.NETWORK_RETRY_INTERVAL)
                    true
                }
                .catch {
                    emit(EpgList())
                    Snackbar.show("节目单获取失败，请检查网络连接", type = SnackbarType.ERROR)
                }
                .map { epgList ->
                    withContext(Dispatchers.Default) {
                        val wanted = (channelGroupList.channelList + Configs.iptvChannelFavoriteList.map { it.channel })
                            .map { it.epgName }
                            .toSet()

                        // 这里也要归一化比较：节目单侧是原始台名（`CCTV1综合`），
                        // 频道侧 epgName 是标准名（`CCTV1`），精确比较会把整份节目单筛成空。
                        EpgList(epgList.filter { epg ->
                            epg.channelList.any { name ->
                                name in wanted || ChannelAlias.standardChannelName(name) in wanted
                            }
                        })
                    }
                }
                .map { epgList ->
                    _uiState.value = (_uiState.value as MainUiState.Ready).copy(epgList = epgList)
                }
                .collect()
        }
    }

    private suspend fun mergeEpgMetadata() = withContext(Dispatchers.Default) {
        if (_uiState.value is MainUiState.Ready) {
            val channelGroupList = (_uiState.value as MainUiState.Ready).channelGroupList
            val epgList = (_uiState.value as MainUiState.Ready).epgList

            if (epgList.all { epg -> epg.logo == null }) return@withContext

            _uiState.value = (_uiState.value as MainUiState.Ready).copy(
                channelGroupList = ChannelGroupList(channelGroupList.map { group ->
                    group.copy(channelList = ChannelList(group.channelList.map { channel ->
                        channel.copy(
                            logo = epgList.match(channel)?.logo ?: channel.logo
                        )
                    }))
                }),
                epgList = epgList,
            )
        }
    }

    private suspend fun refreshOtherIptvSource() {
        val needRefreshNames = Configs.iptvChannelFavoriteList.map { it.iptvSourceName }.distinct()
            .filter { it != Configs.iptvSourceCurrent.name }

        Configs.iptvSourceList
            .filter { it.name in needRefreshNames }
            .forEach { iptvSource ->
                runCatching {
                    val channelGroupList =
                        IptvRepository(iptvSource).getChannelGroupList(Configs.iptvSourceCacheTime)

                    refreshChannelFavoriteList(iptvSource, channelGroupList)
                }
            }
    }

    private suspend fun refreshChannelFavoriteList(
        iptvSource: IptvSource,
        channelGroupList: ChannelGroupList,
    ) = withContext(Dispatchers.Default) {
        Configs.iptvChannelFavoriteList =
            ChannelFavoriteList(Configs.iptvChannelFavoriteList.map { channelFavorite ->
                if (iptvSource.name != channelFavorite.iptvSourceName) return@map channelFavorite

                val newChannel = channelGroupList
                    .firstOrNull { group -> group.name == channelFavorite.groupName }?.channelList
                    ?.firstOrNull { channel -> channel.name == channelFavorite.channel.name }

                channelFavorite.copy(channel = newChannel ?: channelFavorite.channel)
            })
        needRefresh()
    }

    companion object {
        var instance: MainViewModel? = null

        /** 首次启动 / 清空所有源后的空态文案 */
        const val NEED_SOURCE_TEXT =
            "尚未添加直播源：长按 OK 或按菜单键进入设置。可添加自己的订阅地址，或在 应用 → 聚合服务状态 里导入聚合引擎"
    }
}

sealed interface MainUiState {
    data class Loading(val message: String? = null) : MainUiState

    /**
     * @param needSource true 表示根本还没配源（不是加载失败），设置页引导用
     */
    data class Error(val message: String? = null, val needSource: Boolean = false) : MainUiState
    data class Ready(
        val channelGroupList: ChannelGroupList = ChannelGroupList(),

        /** 隐藏频道之前的全量列表，设置页「隐藏频道」用它做勾选 */
        val rawChannelGroupList: ChannelGroupList = ChannelGroupList(),
        val filteredChannelGroupList: ChannelGroupList = ChannelGroupList(),
        val epgList: EpgList = EpgList(),
    ) : MainUiState
}

val mainVM: MainViewModel
    @Composable get() = MainViewModel.instance ?: viewModel<MainViewModel>().also {
        MainViewModel.instance = it
    }