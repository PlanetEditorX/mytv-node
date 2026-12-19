package top.yogiczy.mytv.tv

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import top.yogiczy.mytv.core.data.entities.vod.BUILTIN_VOD_CMS_SOURCES
import top.yogiczy.mytv.core.data.network.AppProxy
import top.yogiczy.mytv.core.data.repositories.vod.VodCatalog
import top.yogiczy.mytv.tv.dlna.DlnaCastState
import top.yogiczy.mytv.tv.dlna.DlnaRenderer
import top.yogiczy.mytv.tv.ui.App
import top.yogiczy.mytv.tv.ui.screen.casting.CastingScreen
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.utlis.HttpServer
import kotlin.system.exitProcess

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        VodCatalog.cacheTtlMs = Configs.vodCacheTtlHours * 60L * 60L * 1000L
        AppProxy.configure(Configs.globalProxyUrl, Configs.globalProxyRules)
        VodCatalog.cmsSourcesProvider = {
            val custom = (
                Configs.vodSourceList.toList() +
                    listOfNotNull(
                        Configs.vodSourceCurrent.takeIf {
                            it.directApi.isNotBlank() || it.url.isNotBlank()
                        },
                    )
                ).distinctBy { it.key }
            val direct = custom.filter { it.directApi.isNotBlank() }
            val configs = custom.filter { it.directApi.isBlank() }
            (
                direct +
                    BUILTIN_VOD_CMS_SOURCES.filter { it.name !in Configs.vodBuiltinDisabled } +
                    configs
                ).distinctBy { it.key }
        }

        setContent {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, window.decorView).let { insetsController ->
                insetsController.hide(WindowInsetsCompat.Type.statusBars())
                insetsController.hide(WindowInsetsCompat.Type.navigationBars())
                insetsController.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }

            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

            MyTvTheme {
                val castingUrl by DlnaCastState.activeUrl.collectAsState()
                if (castingUrl != null) {
                    CastingScreen()
                } else {
                    App(
                        onBackPressed = {
                            finish()
                            exitProcess(0)
                        },
                    )
                }
            }
        }

        HttpServer.startService(applicationContext)
        DlnaRenderer.start(applicationContext)
    }

    override fun onDestroy() {
        DlnaRenderer.stop()
        HttpServer.stopService(applicationContext)
        super.onDestroy()
    }
}
