package top.yogiczy.mytv.core.data.repositories.vod

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import top.yogiczy.mytv.core.data.entities.vod.VodDetail
import top.yogiczy.mytv.core.data.entities.vod.VodItem
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.network.BangumiEch
import top.yogiczy.mytv.core.data.network.request
import top.yogiczy.mytv.core.data.utils.Loggable

/**
 * Bangumi（bgm.tv）公开目录：新番时间表 / 排行榜 / 搜索 / 详情。
 *
 * 只读公开接口，不需要 OAuth。v0 接口要求带能识别应用的 User-Agent，
 * 否则会被 api.bgm.tv 拒绝（403/412），所以所有请求统一带 [UA]。
 *
 * 解析全部按「缺了就空」处理：Bangumi 的 infobox / images 字段形态随条目变化，
 * 单字段缺失不应让整个列表或详情失败。
 */
object BangumiRepository : Loggable("BangumiRepository") {
    /** 条目 id 前缀：与豆瓣数字 id 区分，历史记录（ANIME:bgm:123）可据此路由回本仓库 */
    const val ID_PREFIX = "bgm:"

    private const val BASE = "https://api.bgm.tv"
    private const val UA = "mytv-node/1.0 (https://github.com/PlanetEditorX/mytv-node)"

    /** 1=周一 … 7=周日（Bangumi weekday.id 约定） */
    val WEEKDAY_LABELS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    fun weekdayLabelOf(weekday: Int): String = WEEKDAY_LABELS.getOrNull(weekday - 1).orEmpty()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private suspend fun get(url: String): JsonElement {
        log.d("GET $url")
        val headers = mapOf("User-Agent" to UA, "Accept" to "application/json")
        val body = runCatching { BangumiEch.requestText(url, headers = headers) }
            .onFailure { log.w("Bangumi ECH 直连失败，回退普通直连：$url（${it.message}）") }
            .getOrNull()
            ?: url.request(
                builder = { rb ->
                    headers.forEach { (k, v) -> rb.header(k, v) }
                    rb
                },
            ) { response, _ -> response.body?.string() }
            ?: throw IllegalStateException("Bangumi 空响应")
        return json.parseToJsonElement(body)
    }

    /** POST /v0/search/subjects（v0 里搜索只支持 POST） */
    private suspend fun post(url: String, payload: String): JsonElement {
        log.d("POST $url")
        val headers = mapOf("User-Agent" to UA, "Accept" to "application/json")
        val body = runCatching { BangumiEch.requestText(url, method = "POST", body = payload, headers = headers) }
            .onFailure { log.w("Bangumi ECH 直连失败，回退普通直连：$url（${it.message}）") }
            .getOrNull()
            ?: url.request(
                builder = { rb ->
                    headers.forEach { (k, v) -> rb.header(k, v) }
                    rb.post(payload.toRequestBody("application/json".toMediaType()))
                },
            ) { response, _ -> response.body?.string() }
            ?: throw IllegalStateException("Bangumi 空响应")
        return json.parseToJsonElement(body)
    }

    /**
     * 新番时间表：`GET /calendar`，返回整周条目（按周一到周日顺序）。
     * 每条 [VodItem.weekday] 为 1..7，[VodItem.subtitle] 带星期与原名。
     */
    suspend fun calendar(): List<VodItem> {
        val root = runCatching { get("$BASE/calendar") }
            .onFailure { log.e("拉取 Bangumi 新番时间表失败", it) }
            .getOrNull() as? JsonArray ?: return emptyList()

        return root.flatMap { day ->
            val obj = day as? JsonObject ?: return@flatMap emptyList()
            val weekday = (obj["weekday"] as? JsonObject)
                ?.get("id")?.jsonPrimitiveOrNull()?.contentOrNull?.toIntOrNull() ?: 0
            val items = obj["items"] as? JsonArray ?: return@flatMap emptyList()
            items.mapNotNull { el ->
                (el as? JsonObject)?.let { parseSubject(it, weekday) }
            }
        }
    }

    /** 排行榜：`GET /v0/subjects?type=2&sort=rank`（type=2 动画） */
    suspend fun rank(offset: Int = 0, limit: Int = 30): List<VodItem> {
        val root = runCatching {
            get("$BASE/v0/subjects?type=2&sort=rank&limit=$limit&offset=$offset")
        }.onFailure { log.e("拉取 Bangumi 排行榜失败", it) }.getOrNull() as? JsonObject ?: return emptyList()

        val data = root["data"] as? JsonArray ?: return emptyList()
        return data.mapNotNull { el -> (el as? JsonObject)?.let { parseSubject(it, 0) } }
    }

    /** 搜索动画条目：`POST /v0/search/subjects?limit=20` */
    suspend fun search(keyword: String): List<VodItem> {
        if (keyword.isBlank()) return emptyList()
        val payload = buildJsonObject {
            put("keyword", keyword)
            put("sort", "match")
            putJsonObject("filter") {
                putJsonArray("type") { add(JsonPrimitive(2)) }
            }
        }.toString()

        val root = runCatching { post("$BASE/v0/search/subjects?limit=20&offset=0", payload) }
            .onFailure { log.e("搜索 Bangumi 失败：$keyword", it) }
            .getOrNull() as? JsonObject ?: return emptyList()

        val data = root["data"] as? JsonArray ?: return emptyList()
        return data.mapNotNull { el -> (el as? JsonObject)?.let { parseSubject(it, 0) } }
    }

    /** 详情：`GET /v0/subjects/{id}`，简介 / 集数 / staff / 别名 */
    suspend fun detail(id: String): VodDetail {
        val realId = id.removePrefix(ID_PREFIX)
        val obj = runCatching { get("$BASE/v0/subjects/$realId") }
            .onFailure { log.e("拉取 Bangumi 详情失败：$id", it) }
            .getOrNull() as? JsonObject
            ?: return VodDetail(item = VodItem(id = ID_PREFIX + realId, type = VodType.ANIME))

        val item = parseSubject(obj, 0) ?: VodItem(id = ID_PREFIX + realId, type = VodType.ANIME)
        val intro = obj.str("summary").trim()

        val infobox = parseInfobox(obj["infobox"] as? JsonArray)
        val episodes = obj["eps"]?.jsonPrimitiveOrNull()?.intOrNull
            ?: obj["total_episodes"]?.jsonPrimitiveOrNull()?.intOrNull
            ?: infobox["话数"]?.firstOrNull()?.filter { it.isDigit() }?.toIntOrNull()
            ?: 0
        val directors = pickInfobox(infobox, "导演", "监督", "动画制作", "制作", "原作", "系列构成")
        val actors = pickInfobox(infobox, "声优", "配音", "主演")
        val aliases = pickInfobox(infobox, "别名", "中文名", "日文名", "英文名", "罗马名")

        // 交给播放源匹配的候选标题：中文名 + 原名 + 别名。
        // 采集站对日番的命名不统一（有的用中文译名、有的用日文原名），多一个候选多一分命中。
        val searchTitles = buildList {
            add(item.title)
            add(obj.str("name").trim())
            add(obj.str("name_cn").trim())
            addAll(aliases)
        }.filter { it.isNotBlank() }.distinct().take(4)

        return VodDetail(
            item = item,
            intro = intro,
            directors = directors,
            actors = actors,
            episodesCount = episodes,
            ratingSource = "Bangumi",
            searchTitles = searchTitles,
        )
    }

    private fun parseSubject(obj: JsonObject, weekday: Int): VodItem? {
        val rawId = obj["id"]?.jsonPrimitiveOrNull()?.contentOrNull ?: return null
        val name = obj.str("name").trim()
        val nameCn = obj.str("name_cn").trim()
        val title = nameCn.ifBlank { name }
        if (title.isBlank()) return null

        val images = obj["images"] as? JsonObject
        // 旧版 /calendar 接口给的封面是 http://lain.bgm.tv/...；明文 80 端口会被直接 reset，
        // 统一升成 https，封面才能走 ECH 加密直连（Cloudflare 按 Host 路由，路径不变）。
        val poster = images?.str("large").orEmpty()
            .ifBlank { images?.str("common").orEmpty() }
            .ifBlank { images?.str("medium").orEmpty() }
            .ifBlank { images?.str("small").orEmpty() }
            .let { url -> if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url }

        val date = obj.str("air_date").ifBlank { obj.str("date") }
        val year = date.take(4).takeIf { it.length == 4 && it.all { ch -> ch.isDigit() } }.orEmpty()

        val rating = (obj["rating"] as? JsonObject)
            ?.get("score")?.jsonPrimitiveOrNull()?.doubleOrNull
            ?.takeIf { it > 0 }
            ?.let { "%.1f".format(it) }
            .orEmpty()

        // 排行榜 / 搜索条目不在 /calendar 分组里，星期从 infobox「放送星期」兜底
        val infobox = parseInfobox(obj["infobox"] as? JsonArray)
        val effectiveWeekday = weekday.takeIf { it in 1..7 } ?: weekdayFromInfobox(infobox)

        val weekdayLabel = weekdayLabelOf(effectiveWeekday)
        val subtitle = listOf(weekdayLabel, name.takeIf { it.isNotBlank() && it != title }.orEmpty())
            .filter { it.isNotBlank() }
            .joinToString(" · ")

        return VodItem(
            id = ID_PREFIX + rawId,
            title = title,
            poster = poster,
            year = year,
            rating = rating,
            subtitle = subtitle,
            type = VodType.ANIME,
            weekday = effectiveWeekday,
        )
    }

    private fun weekdayFromInfobox(infobox: Map<String, List<String>>): Int {
        val text = infobox["放送星期"]?.firstOrNull().orEmpty()
        if (text.isBlank()) return 0
        return when {
            text.contains("一") -> 1
            text.contains("二") -> 2
            text.contains("三") -> 3
            text.contains("四") -> 4
            text.contains("五") -> 5
            text.contains("六") -> 6
            text.contains("日") || text.contains("天") -> 7
            else -> 0
        }
    }

    /** infobox 的 value 可能是字符串、字符串数组或 `{v: ...}` 对象数组，统一摊平成 key -> values */
    private fun parseInfobox(array: JsonArray?): Map<String, List<String>> {
        if (array == null) return emptyMap()
        val out = LinkedHashMap<String, MutableList<String>>()
        array.forEach { el ->
            val obj = el as? JsonObject ?: return@forEach
            val key = obj.str("key").trim()
            if (key.isEmpty()) return@forEach
            val values = when (val value = obj["value"]) {
                is JsonPrimitive -> listOf(value.contentOrNull.orEmpty())
                is JsonArray -> value.mapNotNull { item ->
                    when (item) {
                        is JsonPrimitive -> item.contentOrNull
                        is JsonObject -> item.str("v").ifBlank { item.str("name") }.ifBlank { item.str("value") }
                        else -> null
                    }?.trim()?.takeIf { it.isNotBlank() }
                }
                else -> emptyList()
            }
            if (values.isNotEmpty()) out.getOrPut(key) { mutableListOf() }.addAll(values)
        }
        return out
    }

    private fun pickInfobox(infobox: Map<String, List<String>>, vararg keys: String): List<String> =
        keys.flatMap { key -> infobox[key].orEmpty() }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(12)

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonElement.jsonPrimitiveOrNull(): JsonPrimitive? = this as? JsonPrimitive
}
