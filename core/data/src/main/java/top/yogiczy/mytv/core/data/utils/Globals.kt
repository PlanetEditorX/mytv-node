package top.yogiczy.mytv.core.data.utils

import android.content.Context
import android.content.res.Resources
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 全局变量
 */
object Globals {
    lateinit var appContext: Context

    lateinit var cacheDir: File

    lateinit var fileDir: File
    lateinit var nativeLibraryDir: File

    lateinit var resources: Resources

    lateinit var deviceName: String
    var deviceId: String = "Unknown"

    /**
     * GitHub 加速前缀，空串 = 直连。
     *
     * 放在 core 是因为发行版解析器在这里（不能反向依赖 tv 模块的 Configs）；
     * 用户改配置时由 `Configs` 同步过来。
     */
    @Volatile
    var githubProxy: String = ""

    /**
     * 点播出站代理（http://host:port 或 socks5h://host:port），空 = 直连。
     * 只给需要绕境的片源（如 girigiri）用，避免影响直播。
     */
    @Volatile
    var vodProxyUrl: String = ""

    val json = Json {
        encodeDefaults = true
        explicitNulls = true
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
}