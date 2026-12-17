package top.yogiczy.mytv.core.data.repositories.vod

import java.net.URLEncoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yogiczy.mytv.core.data.entities.vod.VodDetail
import top.yogiczy.mytv.core.data.entities.vod.VodItem
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.network.request
import top.yogiczy.mytv.core.data.utils.Loggable

/**
 * 豆瓣移动端推荐/搜索/详情。
 *
 * 接口非官方，字段随上游变化，解析全部按「缺了就空」处理，不因单个字段缺失整页失败。
 */
object DoubanRepository : Loggable("DoubanRepository") {
    private const val BASE = "https://m.douban.com/rexxar/api/v2"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private suspend fun get(url: String): JsonObject {
        log.d("GET $url")
        return url.request(
            builder = {
                it.header("User-Agent", USER_AGENT)
                    .header("Referer", "https://m.douban.com/")
                    .header("Accept", "application/json")
            }
        ) { body ->
            val element = json.parseToJsonElement(body.string())
            element as? JsonObject ?: throw IllegalStateException("豆瓣返回不是 JSON 对象")
        } ?: throw IllegalStateException("豆瓣空响应")
    }

    suspend fun recommend(
        type: VodType,
        start: Int = 0,
        count: Int = 30,
        tag: String = "",
        sort: String = "recommend",
    ): List<VodItem> {
        val kind = if (type == VodType.MOVIE) "movie" else "tv"
        val effectiveTag = tag.ifBlank { if (type == VodType.ANIME) "动画" else "" }
        val tagQuery = if (effectiveTag.isNotBlank()) "&tags=${URLEncoder.encode(effectiveTag, "UTF-8")}" else ""
        val url = "$BASE/$kind/recommend?start=$start&count=$count&sort=$sort$tagQuery"
        return parseItems(get(url)["items"] as? JsonArray, type)
    }

    suspend fun search(keyword: String): List<VodItem> {
        val q = URLEncoder.encode(keyword, "UTF-8")
        val url = "$BASE/search/movie?q=$q"
        val root = get(url)
        val items = root["items"] as? JsonArray ?: return emptyList()
        return items.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val target = obj["target"] as? JsonObject ?: return@mapNotNull null
            val targetType = obj["target_type"]?.jsonPrimitive?.contentOrNull ?: "tv"
            val type = if (targetType == "movie") VodType.MOVIE else VodType.TV
            parseItem(target, type)
        }
    }

    suspend fun detail(id: String, type: VodType): VodDetail {
        val kind = if (type == VodType.MOVIE) "movie" else "tv"
        val obj = get("$BASE/$kind/$id")

        val item = parseItem(obj, type) ?: VodItem(id = id, type = type)
        val intro = obj["intro"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val directors = names(obj["directors"] as? JsonArray)
        val actors = names(obj["actors"] as? JsonArray)
        val episodes = obj["episodes_count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0

        return VodDetail(
            item = item,
            intro = intro,
            directors = directors,
            actors = actors,
            episodesCount = episodes,
        )
    }

    private fun names(array: JsonArray?): List<String> =
        array?.mapNotNull { element ->
            (element as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
        }?.filter { it.isNotBlank() } ?: emptyList()

    private fun parseItems(array: JsonArray?, fallbackType: VodType): List<VodItem> =
        array?.mapNotNull { (it as? JsonObject)?.let { obj -> parseItem(obj, fallbackType) } }
            ?: emptyList()

    private fun parseItem(obj: JsonObject, fallbackType: VodType): VodItem? {
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        if (title.isBlank()) return null

        val picObj = obj["pic"] as? JsonObject
        val poster = picObj?.get("normal")?.jsonPrimitive?.contentOrNull
            ?: picObj?.get("large")?.jsonPrimitive?.contentOrNull
            ?: obj["cover_url"]?.jsonPrimitive?.contentOrNull
            ?: ""

        val year = obj["year"]?.jsonPrimitive?.contentOrNull.orEmpty()

        val rating = (obj["rating"] as? JsonObject)
            ?.get("value")?.jsonPrimitive?.doubleOrNull
            ?.takeIf { it > 0 }
            ?.let { String.format("%.1f", it) }
            ?: ""

        val subtitle = obj["card_subtitle"]?.jsonPrimitive?.contentOrNull.orEmpty()

        val typeKey = obj["type"]?.jsonPrimitive?.contentOrNull
        val type = when {
            typeKey == "movie" -> VodType.MOVIE
            fallbackType == VodType.ANIME -> VodType.ANIME
            else -> fallbackType
        }

        return VodItem(
            id = id,
            title = title,
            poster = poster,
            year = year,
            rating = rating,
            subtitle = subtitle,
            type = type,
        )
    }
}
