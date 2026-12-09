package top.yogiczy.mytv.core.data.repositories.git.parser

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yogiczy.mytv.core.data.entities.git.GitRelease

/**
 * 取发行版里第一个安装包的下载地址，取不到就返回 null。
 *
 * 不能直接 `assets[0]`：真实场景里 release 只带源码（没上传 APK）时 `assets` 是空数组，
 * 原写法会抛 `IndexOutOfBoundsException`，整个「检查更新」就变成失败——
 * 明明版本号已经拿到了。版本能比、包没有，是两件事，要分开表达。
 */
internal fun JsonObject.assetDownloadUrl(): String? =
    this["assets"]
        ?.jsonArray
        ?.firstOrNull()
        ?.jsonObject
        ?.get("browser_download_url")
        ?.jsonPrimitive
        ?.content
        ?.takeIf { it.isNotBlank() }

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