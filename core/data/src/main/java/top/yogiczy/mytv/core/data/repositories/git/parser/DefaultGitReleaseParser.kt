package top.yogiczy.mytv.core.data.repositories.git.parser

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yogiczy.mytv.core.data.entities.git.GitRelease
import top.yogiczy.mytv.core.data.utils.Globals

/**
 * 缺省发行版解析
 *
 * 自建更新源（例如自己丢一个 `tv-stable.json` 到任意静态服务器）不该只认
 * github / gitee / raw.githubusercontent 三家。这里按同一套字段尽力解析一次：
 * 有 `tag_name` 与 `assets[0].browser_download_url` 就当成可用发行版，
 * 缺字段或不合法才退回「不支持当前链接」。
 */
class DefaultGitReleaseParser : GitReleaseParser {
    override fun isSupport(url: String): Boolean {
        return true
    }

    override suspend fun parse(data: String): GitRelease {
        return runCatching {
            val json = Globals.json.parseToJsonElement(data).jsonObject

            GitRelease(
                version = json.getValue("tag_name").jsonPrimitive.content.removePrefix("v"),
                downloadUrl = json.assetDownloadUrl()?.let { Globals.githubProxy + it } ?: "",
                description = json["body"]?.jsonPrimitive?.content ?: "",
            )
        }.getOrElse {
            GitRelease(
                version = "0.0.0",
                downloadUrl = "",
                description = "不支持当前链接",
            )
        }
    }
}
