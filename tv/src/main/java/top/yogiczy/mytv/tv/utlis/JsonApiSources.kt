package top.yogiczy.mytv.tv.utlis

import android.util.Log
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Animeko 的 json-api 数据源适配（非 CMS）。
 *
 * 目前接两个：
 * - `xifan`：稀饭动漫 Next（Supabase RPC，需要 apikey）
 * - `aniwatch`：AniWatch（明文 JSON）
 *
 * 通过本机 `/ja` 接口包装成苹果 CMS 结构，复用现有点播链路。
 */
object JsonApiSources {

    private const val TAG = "JsonApiSources"
    private const val XIFAN_KEY = "sb_publishable_OBIVAWACIX6lPXrO98_z24_HcsmalkA"

    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    data class Item(val id: String, val name: String)
    data class Episode(val id: String, val name: String)

    /** 429/5xx 重试（稀饭 Next 有较严的限流） */
    private fun execWithRetry(req: Request): String {
        var last: Throwable? = null
        repeat(3) { i ->
            try {
                http.newCall(req).execute().use { r ->
                    if (r.code == 429 || r.code >= 500) error("HTTP ${r.code}")
                    if (!r.isSuccessful) error("HTTP ${r.code}")
                    return r.body?.string().orEmpty()
                }
            } catch (e: Throwable) {
                last = e
                if (i < 2) Thread.sleep(1200L * (i + 1))
            }
        }
        throw last ?: IllegalStateException("request failed")
    }
    // ---------- 稀饭动漫 Next ----------
    private fun xifanPost(path: String, body: String): String {
        val req = Request.Builder()
            .url("https://api.xifanacg.com" + path)
            .header("apikey", XIFAN_KEY)
            .header("Authorization", "Bearer $XIFAN_KEY")
            .header("Origin", "https://next.xifanacg.com")
            .header("Content-Type", "application/json")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return execWithRetry(req)
    }

    private fun xifanGet(path: String): String {
        val req = Request.Builder()
            .url("https://api.xifanacg.com" + path)
            .header("apikey", XIFAN_KEY)
            .header("Authorization", "Bearer $XIFAN_KEY")
            .header("Origin", "https://next.xifanacg.com")
            .build()
        return execWithRetry(req)
    }

    fun xifanSearch(keyword: String): List<Item> {
        val body = JSONObject()
            .put("search_term", keyword)
            .put("page_number", 1)
            .put("items_per_page", 20)
            .put("sort_by", "bangumi_score")
            .put("sort_order", "desc")
            .put("filter_only_published", true)
            .toString()
        val arr = JSONArray(xifanPost("/rest/v1/rpc/search_animes", body))
        val out = ArrayList<Item>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val title = o.optString("title")
            if (id.isNotBlank() && title.isNotBlank()) out += Item(id, title)
        }
        return out
    }

    fun xifanEpisodes(subjectId: String): List<Episode> {
        val body = JSONObject().put("p_id", subjectId).toString()
        val o = JSONObject(xifanPost("/rest/v1/rpc/get_anime_detail", body))
        // 结构：sources[*].episodes[*]（每个播放源各自带分集）
        val sources = o.optJSONArray("sources") ?: return emptyList()
        val out = ArrayList<Episode>()
        for (i in 0 until sources.length()) {
            val src = sources.optJSONObject(i) ?: continue
            val eps = src.optJSONArray("episodes") ?: continue
            for (j in 0 until eps.length()) {
                val e = eps.optJSONObject(j) ?: continue
                val id = e.opt("id")?.toString() ?: ""
                val name = e.optString("title")
                if (id.isNotBlank()) out += Episode(id, name.ifBlank { "第${out.size + 1}集" })
            }
        }
        return out
    }

    fun xifanPlay(episodeId: String): String? {
        val body = JSONObject().put("action", "fallback").put("episode_id", episodeId.toIntOrNull() ?: episodeId).toString()
        val o = JSONObject(xifanPost("/functions/v1/issue-web-playback", body))
        val list = o.optJSONArray("candidates") ?: return null
        for (i in 0 until list.length()) {
            val c = list.optJSONObject(i) ?: continue
            val url = c.optString("url")
            if (url.startsWith("http")) return url
        }
        return null
    }

    // ---------- AniWatch ----------
    private fun aniwatchGet(path: String): String {
        val req = Request.Builder()
            .url("https://www.aniwatch.top" + path)
            .header("Cookie", "b=b1")
            .header("Referer", "https://www.aniwatch.top/")
            .header("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
            .build()
        return execWithRetry(req)
    }

    fun aniwatchSearch(keyword: String): List<Item> {
        val o = JSONObject(aniwatchGet("/api/animes?q=${java.net.URLEncoder.encode(keyword, "UTF-8")}&page=1&limit=20"))
        val list = o.optJSONObject("data")?.optJSONArray("list") ?: return emptyList()
        val out = ArrayList<Item>()
        for (i in 0 until list.length()) {
            val e = list.optJSONObject(i) ?: continue
            val id = e.optString("id")
            val title = e.optString("title")
            if (id.isNotBlank() && title.isNotBlank()) out += Item(id, title)
        }
        return out
    }

    fun aniwatchEpisodes(subjectId: String): List<Episode> {
        val o = JSONObject(aniwatchGet("/api/animes/$subjectId/episodes"))
        val list = o.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Episode>()
        for (i in 0 until list.length()) {
            val e = list.optJSONObject(i) ?: continue
            val id = e.optString("id")
            val name = e.optString("title")
            val num = e.opt("number")?.toString() ?: ""
            if (id.isNotBlank()) out += Episode(id, if (name.isBlank()) "第${num}集" else name)
        }
        return out
    }

    fun aniwatchPlay(episodeId: String): String? {
        val o = JSONObject(aniwatchGet("/api/episodes/$episodeId"))
        val url = o.optJSONObject("data")?.optString("video_url") ?: ""
        return if (url.startsWith("http")) url else null
    }

    // ---------- 统一入口 ----------
    fun search(src: String, keyword: String): List<Item> = when (src) {
        "xifan" -> xifanSearch(keyword)
        "aniwatch" -> aniwatchSearch(keyword)
        else -> emptyList()
    }

    fun episodes(src: String, subjectId: String): List<Episode> = when (src) {
        "xifan" -> xifanEpisodes(subjectId)
        "aniwatch" -> aniwatchEpisodes(subjectId)
        else -> emptyList()
    }

    fun play(src: String, episodeId: String): String? = runCatching {
        when (src) {
            "xifan" -> xifanPlay(episodeId)
            "aniwatch" -> aniwatchPlay(episodeId)
            else -> null
        }
    }.onFailure { Log.w(TAG, "play $src/$episodeId err $it") }.getOrNull()
}


