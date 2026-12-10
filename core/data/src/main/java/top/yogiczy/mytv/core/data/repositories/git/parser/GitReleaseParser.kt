package top.yogiczy.mytv.core.data.repositories.git.parser

import android.os.Build
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yogiczy.mytv.core.data.entities.git.GitRelease

/**
 * 从发行版 assets 里挑出适合本机 ABI 的安装包地址，挑不到返回 null。
 *
 * 两个历史坑都在这里堵住：
 * 1. 不能用 `assets[0]`：release 只带源码（没传 APK）时 assets 为空，原来会抛
 *    `IndexOutOfBoundsException`，把"版本比出来了但没包"误报成"检查更新失败"。
 *    版本能比、包没有，是两件事，要分开表达。
 * 2. 不能盲取第一个 asset：v1.0.1 的 assets 顺序里 254MB 的 `all` 通用包排第一，
 *    armv7a/arm64 设备会拉错包。按 [Build.SUPPORTED_ABIS] 顺序匹配文件名里的 ABI 字段
 *    （64 位设备先 arm64-v8a、再 armeabi-v7a），都没有才退到 universal/all 通用包，
 *    最后才兜底第一个——兼容不按本项目命名规则发包的 fork。
 *
 * [supportedAbis] 留出注入口，方便 JVM 单测（本地单测里 Build 是 mock，访问会抛异常）。
 */
internal fun JsonObject.assetDownloadUrl(
    supportedAbis: Array<String> = runCatching { Build.SUPPORTED_ABIS }.getOrDefault(emptyArray()),
): String? {
    // (文件名, 下载地址)：后面 ABI / universal 匹配都只看文件名，避免 URL 里的路径段干扰。
    val allCandidates: List<Pair<String, String>> = this["assets"]
        ?.jsonArray
        ?.mapNotNull { asset ->
            val url = asset.jsonObject["browser_download_url"]
                ?.jsonPrimitive
                ?.content
                ?.takeIf { it.isNotBlank() }
            url?.let { it.substringAfterLast('/') to it }
        }
        ?: emptyList()

    if (allCandidates.isEmpty()) return null

    // 0) 先按发行版自己的 tag_name 过滤：重打 tag 时 Release 里可能同时躺着旧版本命名的 APK，
    //    只按 ABI 匹配会挑中旧包（1.0.1 的 Release 里第一个 armeabi-v7a 曾是 1.0.0 的包）。
    //    这是客户端侧兜底：就算 CI 清理 asset 失败，也绝不会装错版本陷入更新死循环。
    //    找不到任何同版本 asset 时退回全集，兼容不把版本号写进文件名的 fork。
    val version = this["tag_name"]
        ?.jsonPrimitive
        ?.content
        ?.removePrefix("v")
        ?.takeIf { it.isNotBlank() }
    val candidates = if (version == null) {
        allCandidates
    } else {
        allCandidates.filter { (name, _) -> name.contains(version, ignoreCase = true) }
            .ifEmpty { allCandidates }
    }

    // 1) 按设备支持的 ABI 优先匹配；SUPPORTED_ABIS 本身已按优先级排序（64 位机 arm64 在前）。
    for (abi in supportedAbis) {
        candidates.firstOrNull { (name, _) ->
            name.contains(abi, ignoreCase = true)
        }?.let { return it.second }
    }

    // 2) 没有对应 ABI 分包时退到通用包（本项目命名是 `-all-`，也兼容 `universal`）。
    candidates.firstOrNull { (name, _) ->
        name.contains("universal", ignoreCase = true) || name.contains("-all-", ignoreCase = true)
    }?.let { return it.second }

    // 3) 别的 fork 命名不遵循本项目规则时，保持旧行为兜底，别把能装的包弄丢了。
    return candidates.firstOrNull()?.second
}

/**
 * git发行版解析接口
 */
interface GitReleaseParser {
    /**
     * 是否支持该格式
     */
    fun isSupport(url: String): Boolean

    /**
     * 解析数据
     */
    suspend fun parse(data: String): GitRelease

    companion object {
        val instances = listOf(
            GithubGitReleaseParser(),
            GiteeGitReleaseParser(),
            CustomGitReleaseParser(),
            DefaultGitReleaseParser(),
        )
    }
}