package top.yogiczy.mytv.mobile

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.mobile.ui.screens.ChannelsScreen
import top.yogiczy.mytv.mobile.ui.screens.FavoritesScreen
import top.yogiczy.mytv.mobile.ui.screens.PlayerScreen
import top.yogiczy.mytv.mobile.ui.screens.Screens
import top.yogiczy.mytv.mobile.ui.screens.SettingsScreen
import top.yogiczy.mytv.mobile.ui.screens.VodDetailScreen
import top.yogiczy.mytv.mobile.ui.screens.VodHistoryScreen
import top.yogiczy.mytv.mobile.ui.screens.VodPlayerScreen
import top.yogiczy.mytv.mobile.ui.screens.VodScreen
import top.yogiczy.mytv.mobile.ui.screens.VodSearchScreen
import top.yogiczy.mytv.mobile.data.VodSession
import top.yogiczy.mytv.mobile.ui.theme.MyTVTheme

class MainActivity : ComponentActivity() {

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()

        setContent {
            val navController = rememberNavController()
            val navItems = Screens.entries.filter { it.isTabItem }
            val navBackStackEntry by navController.currentBackStackEntryAsState()
            val currentRoute = navBackStackEntry?.destination?.route
            val showBars = currentRoute != Screens.Player() && currentRoute != Screens.VodPlayer()

            MyTVTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize().systemBarsPadding(),
                    topBar = {},
                    bottomBar = {
                        if (showBars) {
                            NavigationBar() {
                                navItems.forEach { screen ->
                                    NavigationBarItem(
                                        icon = {
                                            Icon(
                                                screen.tabIcon ?: Icons.Default.Circle,
                                                contentDescription = screen.label ?: screen.name,
                                            )
                                        },
                                        label = { Text(screen.label ?: screen.name) },
                                        selected = currentRoute == screen(),
                                        onClick = {
                                            navController.navigate(screen()) {
                                                popUpTo(navController.graph.findStartDestination().id) {
                                                    saveState = true
                                                }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    },
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = Screens.Channels(),
                        modifier = Modifier.padding(innerPadding),
                    ) {
                        composable(Screens.Channels()) {
                            ChannelsScreen(
                                title = Constants.APP_TITLE,
                                onPlay = { channel, lineIdx ->
                                    top.yogiczy.mytv.mobile.data.PlayRequest.set(channel, lineIdx)
                                    navController.navigate(Screens.Player())
                                },
                            )
                        }

                        composable(Screens.Favorites()) {
                            FavoritesScreen(
                                onPlay = { channel, lineIdx ->
                                    top.yogiczy.mytv.mobile.data.PlayRequest.set(channel, lineIdx)
                                    navController.navigate(Screens.Player())
                                },
                            )
                        }

                        composable(Screens.Settings()) {
                            SettingsScreen()
                        }

                        composable(Screens.Vod()) {
                            VodScreen(
                                onOpenItem = { item, type ->
                                    VodSession.item = item
                                    VodSession.typeKey = type.name
                                    VodSession.detail = null
                                    VodSession.results = emptyList()
                                    VodSession.startPositionMs = 0L
                                    VodSession.historySourceName = ""
                                    VodSession.historySiteName = ""
                                    navController.navigate(Screens.VodDetail())
                                },
                                onOpenSearch = { navController.navigate(Screens.VodSearch()) },
                                onOpenHistory = { navController.navigate(Screens.VodHistory()) },
                            )
                        }

                        composable(Screens.VodHistory()) {
                            VodHistoryScreen(
                                onOpen = { entry ->
                                    VodSession.item = top.yogiczy.mytv.core.data.entities.vod.VodItem(
                                        id = entry.id,
                                        title = entry.title,
                                        poster = entry.poster,
                                        type = runCatching {
                                            top.yogiczy.mytv.core.data.entities.vod.VodType.valueOf(entry.type)
                                        }.getOrDefault(top.yogiczy.mytv.core.data.entities.vod.VodType.TV),
                                    )
                                    VodSession.typeKey = entry.type
                                    VodSession.detail = null
                                    VodSession.results = emptyList()
                                    VodSession.startPositionMs = 0L
                                    VodSession.historySourceName = ""
                                    VodSession.historySiteName = ""
                                    VodSession.startPositionMs = entry.positionMs
                                    VodSession.episodeIndex = entry.episodeIndex
                                    VodSession.historySourceName = entry.sourceName
                                    VodSession.historySiteName = entry.siteName
                                    navController.navigate(Screens.VodDetail())
                                },
                                onBack = { navController.popBackStack() },
                            )
                        }

                        composable(Screens.VodSearch()) {
                            VodSearchScreen(
                                onOpenItem = { item, type ->
                                    VodSession.item = item
                                    VodSession.typeKey = type.name
                                    VodSession.detail = null
                                    VodSession.results = emptyList()
                                    VodSession.startPositionMs = 0L
                                    VodSession.historySourceName = ""
                                    VodSession.historySiteName = ""
                                    navController.navigate(Screens.VodDetail())
                                },
                                onBack = { navController.popBackStack() },
                            )
                        }

                        composable(Screens.VodDetail()) {
                            VodDetailScreen(
                                onPlay = { navController.navigate(Screens.VodPlayer()) },
                                onBack = { navController.popBackStack() },
                            )
                        }

                        composable(Screens.VodPlayer()) {
                            VodPlayerScreen(onBack = { navController.popBackStack() })
                        }

                        composable(Screens.Player()) {
                            PlayerScreen(onBack = { navController.popBackStack() })
                        }
                    }
                }
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            runCatching {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
