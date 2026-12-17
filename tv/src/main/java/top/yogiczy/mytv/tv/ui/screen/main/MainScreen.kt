package top.yogiczy.mytv.tv.ui.screen.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavorite
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavoriteList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.chanelGroup
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.tv.BuildConfig
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.material.SnackbarType
import top.yogiczy.mytv.tv.ui.rememberDoubleBackPressedExitState
import top.yogiczy.mytv.tv.ui.screen.Screens
import top.yogiczy.mytv.tv.ui.screen.about.AboutScreen
import top.yogiczy.mytv.tv.ui.screen.agreement.AgreementScreen
import top.yogiczy.mytv.tv.ui.screen.channels.ChannelsScreen
import top.yogiczy.mytv.tv.ui.screen.favorites.FavoritesScreen
import top.yogiczy.mytv.tv.ui.screen.home.HomeScreen
import top.yogiczy.mytv.tv.ui.screen.loading.LoadingScreen
import top.yogiczy.mytv.tv.ui.screen.push.PushScreen
import top.yogiczy.mytv.tv.ui.screen.search.SearchScreen
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsScreen
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.screen.update.UpdateScreen
import top.yogiczy.mytv.tv.ui.screen.update.UpdateViewModel
import top.yogiczy.mytv.tv.ui.screen.update.updateVM
import top.yogiczy.mytv.tv.ui.screen.vod.VodDetailScreen
import top.yogiczy.mytv.tv.ui.screen.vod.VodHistoryScreen
import top.yogiczy.mytv.tv.ui.screen.vod.VodPlaySession
import top.yogiczy.mytv.tv.ui.screen.vod.VodPlayerScreen
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.navigateSingleTop
import java.io.File

@Composable
fun MainScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    updateViewModel: UpdateViewModel = updateVM,
    mainViewModel: MainViewModel = mainVM,
    onBackPressed: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()
    val uiState by mainViewModel.uiState.collectAsState()
    val nodeRuleHint by mainViewModel.nodeRuleHint.collectAsState()

    // 频道数比原始清单少一大截时说明一次原因（隐藏规则），说完就消费掉，同一条规则不重复弹。
    // 这句话比其他提示长得多（原始数 / 显示数 / 三类规则），留 12 秒才够看完。
    LaunchedEffect(nodeRuleHint) {
        val hint = nodeRuleHint ?: return@LaunchedEffect
        Snackbar.show(hint, duration = 12000)
        mainViewModel.consumeNodeRuleHint()
    }

    mainViewModel.needRefresh = { settingsViewModel.refresh() }

    val channelGroupListProvider = {
        (uiState as? MainUiState.Ready)?.channelGroupList ?: ChannelGroupList()
    }
    val rawChannelGroupListProvider = {
        (uiState as? MainUiState.Ready)?.rawChannelGroupList ?: ChannelGroupList()
    }
    val filteredChannelGroupListProvider = {
        (uiState as? MainUiState.Ready)?.filteredChannelGroupList ?: ChannelGroupList()
    }
    val epgListProvider = { (uiState as? MainUiState.Ready)?.epgList ?: EpgList() }
    val favoriteChannelListProvider = {
        ChannelList(settingsViewModel.iptvChannelFavoriteList.map { it.channel.copy(index = -1) })
    }

    val navController = rememberNavController()

    fun onChannelSelected(channel: Channel) {
        settingsViewModel.iptvChannelLastPlay = channel
        navController.navigateSingleTop(Screens.Live())
    }

    fun onChannelFavoriteToggle(channel: Channel) {
        if (!settingsViewModel.iptvChannelFavoriteEnable) return


        if (settingsViewModel.iptvChannelFavoriteList.any { it.channel == channel }) {
            settingsViewModel.iptvChannelFavoriteList =
                ChannelFavoriteList(settingsViewModel.iptvChannelFavoriteList.filter {
                    it.channel != channel
                })

            Snackbar.show("取消收藏：${channel.name}")
        } else {
            val favoriteChannel = ChannelFavorite(
                channel = channel,
                iptvSourceName = settingsViewModel.iptvSourceCurrent.name,
                groupName = filteredChannelGroupListProvider().chanelGroup(channel).name,
            )

            settingsViewModel.iptvChannelFavoriteList =
                ChannelFavoriteList(settingsViewModel.iptvChannelFavoriteList + favoriteChannel)

            Snackbar.show("已收藏：${channel.name}")
        }
    }

    fun onChannelFavoriteClear() {
        if (!settingsViewModel.iptvChannelFavoriteEnable) return

        settingsViewModel.iptvChannelFavoriteList = ChannelFavoriteList()
        Snackbar.show("已清空所有收藏")
    }

    fun checkUpdate(quiet: Boolean = true) {
        // 没配更新源时，启动流程里连请求都不该发；手动点时说明一句就够，不要假装「已是最新」。
        // 读 Configs 而不是 ViewModel 字段：启动那一刻 refresh() 未必已经跑完。
        if (Configs.updateReleaseBaseUrl.isBlank()) {
            if (!quiet) Snackbar.show("未配置更新源，可在手机的进阶设置页里填")
            return
        }

        coroutineScope.launch {
            if (!quiet) Snackbar.show("正在检查更新...", leadingLoading = true, duration = 5000)

            delay(3000)
            updateViewModel.checkUpdate(BuildConfig.VERSION_NAME)

            if (!quiet) {
                if (updateViewModel.isUpdateAvailable) Snackbar.show("发现新版本: v${updateViewModel.latestRelease.version}")
                else Snackbar.show("当前已是最新版本")
            }

            if (!updateViewModel.isUpdateAvailable) return@launch
            val version = updateViewModel.latestRelease.version
            if (settingsViewModel.appLastLatestVersion == version) return@launch

            // 自动更新：下载完成后进更新页，由更新页统一的 LaunchedEffect 处理安装权限/安装。
            // 下载失败不写 appLastLatestVersion，下次启动还能重试同一个版本。
            if (settingsViewModel.updateAuto && updateViewModel.latestRelease.downloadUrl.isNotBlank()) {
                val downloaded = withContext(Dispatchers.IO) {
                    updateViewModel.downloadAndUpdate(File(Globals.cacheDir, "latest.apk"))
                    updateViewModel.updateDownloaded
                }
                if (downloaded) {
                    settingsViewModel.appLastLatestVersion = version
                    navController.navigateSingleTop(Screens.Update())
                } else {
                    Snackbar.show("自动更新下载失败，可在设置-更新页手动重试", type = SnackbarType.ERROR)
                }
                return@launch
            }

            settingsViewModel.appLastLatestVersion = version
            if (settingsViewModel.updateForceRemind) {
                navController.navigateSingleTop(Screens.Update())
            } else {
                if (quiet) Snackbar.show("发现新版本: v$version")
            }
        }
    }

    /** 设置-更新页「立即更新」按钮：检查 → 下载 → 进更新页弹安装，绕开 appLastLatestVersion 去重。 */
    fun updateNow() {
        if (Configs.updateReleaseBaseUrl.isBlank()) {
            Snackbar.show("未配置更新源，可在手机的进阶设置页里填")
            return
        }

        coroutineScope.launch {
            Snackbar.show("正在检查更新...", leadingLoading = true, duration = 5000)
            updateViewModel.checkUpdate(BuildConfig.VERSION_NAME)

            if (!updateViewModel.isUpdateAvailable) {
                Snackbar.show("当前已是最新版本")
                return@launch
            }
            if (updateViewModel.latestRelease.downloadUrl.isBlank()) {
                Snackbar.show("该版本未提供适合本机的安装包", type = SnackbarType.ERROR)
                return@launch
            }

            Snackbar.show(
                "发现新版本 v${updateViewModel.latestRelease.version}，开始下载",
                leadingLoading = true,
                duration = 5000,
            )
            withContext(Dispatchers.IO) {
                updateViewModel.downloadAndUpdate(File(Globals.cacheDir, "latest.apk"))
            }
            if (updateViewModel.updateDownloaded) {
                settingsViewModel.appLastLatestVersion = updateViewModel.latestRelease.version
                navController.navigateSingleTop(Screens.Update())
            }
        }
    }

    fun reload() {
        settingsViewModel.refresh()
        mainViewModel.init()
        navController.navigateUp()
        navController.navigateSingleTop(Screens.Loading())
    }

    /** 主页（设置网格）里点内容导航：先退掉主页，再进目标页；直播是首页，退掉主页即回到直播。 */
    fun navigateFromHub(route: String) {
        navController.popBackStack(Screens.Settings(), inclusive = true)
        navController.navigateSingleTop(route)
    }

    NavHost(
        modifier = modifier,
        navController = navController,
        startDestination = if (settingsViewModel.appAgreementAgreed) Screens.Loading() else Screens.Agreement(),
        builder = {
            composable(Screens.Agreement()) {
                AgreementScreen(
                    onAgree = {
                        settingsViewModel.appAgreementAgreed = true
                        navController.navigateSingleTop(Screens.Loading())
                    },
                    onDisagree = onBackPressed,
                    onTouchTested = { settingsViewModel.uiFocusOptimize = false },
                )
            }

            composable(Screens.Loading()) {
                LoadingScreen(
                    mainUiState = uiState,
                    toDashboardScreen = {
                        navController.navigateUp()
                        val start = settingsViewModel.appStartupScreen
                        val route = when (start) {
                            Screens.Live.name -> Screens.Live()
                            "TV", "MOVIE", "ANIME" -> Screens.VodList.withArgs(start)
                            else -> Screens.Home()
                        }
                        navController.navigateSingleTop(route)
                        checkUpdate()
                    },
                    toSettingsScreen = { navController.navigateSingleTop(Screens.Settings()) },
                    onBackPressed = onBackPressed,
                )
            }

            composable(Screens.Home()) {
                HomeScreen(
                    onOpenLive = { navController.navigateSingleTop(Screens.Live()) },
                    onOpenChannels = { navController.navigateSingleTop(Screens.Channels()) },
                    onOpenFavorites = { navController.navigateSingleTop(Screens.Favorites()) },
                    onOpenSearch = { navController.navigateSingleTop(Screens.Search()) },
                    onOpenEpg = { navController.navigateSingleTop(Screens.Live()) },
                    onOpenSettings = { navController.navigateSingleTop(Screens.Settings()) },
                    onOpenVod = { navController.navigateSingleTop(Screens.VodList.withArgs(it.name)) },
                    epgListProvider = epgListProvider,
                    recentChannelsProvider = {
                        settingsViewModel.iptvChannelFavoriteList
                            .map { it.channel }
                            .ifEmpty {
                                listOfNotNull(
                                    settingsViewModel.iptvChannelLastPlay.takeIf { it.name.isNotBlank() },
                                )
                            }
                    },
                    onChannelSelected = { onChannelSelected(it) },
                    onMediaSelected = {
                        navController.navigateSingleTop(
                            Screens.VodDetail.withArgs(it.id, it.type.name)
                        )
                    },
                    historyProvider = { settingsViewModel.vodPlayHistory },
                    onHistorySelected = { history ->
                        val doubanId = history.key.substringAfter(":", "").ifBlank {
                            history.key
                        }
                        if (doubanId.isNotBlank()) {
                            navController.navigateSingleTop(
                                Screens.VodDetail.withArgs(
                                    doubanId,
                                    history.type.ifBlank { VodType.TV.name },
                                )
                            )
                        }
                    },
                    onBackPressed = {
                        if (settingsViewModel.appStartupScreen == Screens.Home.name) {
                            onBackPressed()
                        } else {
                            navController.navigateUp()
                        }
                    },
                )
            }

            composable(
                route = Screens.VodList(),
                arguments = listOf(navArgument("type") { type = NavType.StringType }),
            ) { entry ->
                top.yogiczy.mytv.tv.ui.screen.vod.VodListScreen(
                    typeKey = entry.arguments?.getString("type").orEmpty(),
                    onMediaSelected = { item ->
                        navController.navigateSingleTop(Screens.VodDetail.withArgs(item.id, item.type.name))
                    },
                    onBackPressed = { navController.navigateUp() },
                )
            }

            composable(
                route = Screens.VodDetail(),
                arguments = listOf(
                    navArgument("id") { type = NavType.StringType },
                    navArgument("type") { type = NavType.StringType },
                ),
            ) { entry ->
                VodDetailScreen(
                    id = entry.arguments?.getString("id").orEmpty(),
                    typeKey = entry.arguments?.getString("type").orEmpty(),
                    onPlay = { request ->
                        VodPlaySession.request = request
                        navController.navigateSingleTop(Screens.VodPlayer())
                    },
                    onBackPressed = { navController.navigateUp() },
                )
            }

            composable(Screens.VodPlayer()) {
                VodPlayerScreen(
                    onBackPressed = { navController.navigateUp() },
                )
            }

            composable(Screens.VodHistory()) {
                VodHistoryScreen(
                    onPlay = { history ->
                        VodPlaySession.request = VodPlaySession.fromHistory(history)
                        navController.navigateSingleTop(Screens.VodPlayer())
                    },
                    onBackPressed = { navController.navigateUp() },
                )
            }

            composable(Screens.Live()) {
                val doubleBackPressedExitState = rememberDoubleBackPressedExitState()

                key(settingsViewModel.videoPlayerCore) {
                    top.yogiczy.mytv.tv.ui.screensold.main.components.MainContent(
                        filteredChannelGroupListProvider = filteredChannelGroupListProvider,
                        favoriteChannelListProvider = favoriteChannelListProvider,
                        epgListProvider = epgListProvider,
                        onChannelFavoriteToggle = { onChannelFavoriteToggle(it) },
                        toHomeScreen = {
                            navController.navigateSingleTop(Screens.Home())
                        },
                        toSettingsScreen = {
                            if (it != null) {
                                navController.navigateSingleTop(Screens.Settings.withArgs(it))
                            } else {
                                navController.navigateSingleTop(Screens.Settings())
                            }
                        },
                        onBackPressed = {
                            if (settingsViewModel.appStartupScreen == Screens.Live.name) {
                                onBackPressed()
                            } else {
                                if (doubleBackPressedExitState.allowExit) {
                                    navController.navigateUp()
                                } else {
                                    doubleBackPressedExitState.backPress()
                                    Snackbar.show("再按一次退出直播")
                                }
                            }
                        },
                    )
                }
            }

            composable(Screens.Channels()) {
                ChannelsScreen(
                    channelGroupListProvider = filteredChannelGroupListProvider,
                    onChannelSelected = { onChannelSelected(it) },
                    onChannelFavoriteToggle = { onChannelFavoriteToggle(it) },
                    epgListProvider = epgListProvider,
                    onBackPressed = { navController.navigateUp() },
                )
            }

            composable(Screens.Favorites()) {
                FavoritesScreen(
                    channelFavoriteListProvider = { settingsViewModel.iptvChannelFavoriteList },
                    onChannelSelected = { onChannelSelected(it) },
                    onChannelFavoriteToggle = { onChannelFavoriteToggle(it) },
                    onChannelFavoriteClear = { onChannelFavoriteClear() },
                    epgListProvider = epgListProvider,
                    onBackPressed = { navController.navigateUp() },
                )
            }

            composable(Screens.Search()) {
                SearchScreen(
                    channelGroupListProvider = filteredChannelGroupListProvider,
                    onChannelSelected = { onChannelSelected(it) },
                    onChannelFavoriteToggle = { onChannelFavoriteToggle(it) },
                    epgListProvider = epgListProvider,
                    onBackPressed = { navController.navigateUp() },
                )
            }

            composable(Screens.Push()) {
                PushScreen(
                    onBackPressed = { navController.navigateUp() },
                )
            }

            composable(
                Screens.Settings(),
                arguments = listOf(
                    navArgument(SettingsScreen.START_DESTINATION) { type = NavType.StringType }
                ),
            ) { backStackEntry ->
                SettingsScreen(
                    startDestinationProvider = {
                        val startDestination =
                            backStackEntry.arguments?.getString(SettingsScreen.START_DESTINATION)

                        if (startDestination == "{${SettingsScreen.START_DESTINATION}}") null
                        else startDestination
                    },
                    channelGroupListProvider = channelGroupListProvider,
                    rawChannelGroupListProvider = rawChannelGroupListProvider,
                    toLiveScreen = { navigateFromHub(Screens.Live()) },
                    toChannelsScreen = { navigateFromHub(Screens.Channels()) },
                    toFavoritesScreen = { navigateFromHub(Screens.Favorites()) },
                    toSearchScreen = { navigateFromHub(Screens.Search()) },
                    toPushScreen = { navigateFromHub(Screens.Push()) },
                    onPlayVodHistory = { history ->
                        VodPlaySession.request = VodPlaySession.fromHistory(history)
                        navController.navigateSingleTop(Screens.VodPlayer())
                    },
                    toAboutScreen = { navigateFromHub(Screens.About()) },
                    onCheckUpdate = { checkUpdate(false) },
                    onUpdateNow = { updateNow() },
                    onReload = { reload() },
                    onBackPressed = { navController.navigateUp() },
                )
            }

            composable(Screens.About()) {
                AboutScreen(
                    latestVersionProvider = { updateViewModel.latestRelease.version },
                    toUpdateScreen = { navController.navigateSingleTop(Screens.Update()) },
                    onBackPressed = { navController.navigateUp() },
                )
            }

            composable(Screens.Update()) {
                UpdateScreen(
                    onBackPressed = { navController.navigateUp() },
                )
            }

        },
    )
}