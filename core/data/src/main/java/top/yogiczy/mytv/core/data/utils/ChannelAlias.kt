package top.yogiczy.mytv.core.data.utils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.R
import java.io.File
import kotlin.time.measureTimedValue

object ChannelAlias : Loggable("ChannelAlias") {
    val aliasFile by lazy { File(Globals.fileDir, "channel_name_alias.json") }

    private var _aliasMap = mapOf<String, List<String>>()
    val aliasMap get() = _aliasMap

    private val nameCache = LruMutableCache<String, String>(128)

    suspend fun refresh() = withContext(Dispatchers.IO) {
        nameCache.evictAll()
        _aliasMap = runCatching {
            Globals.json.decodeFromString<Map<String, List<String>>>(aliasFile.readText())
        }.getOrElse { emptyMap() }
        log.d("加载自定义频道名映射表完成，共 ${_aliasMap.values.sumOf { it.size }} 个映射")
    }

    fun standardChannelName(name: String): String {
        return nameCache.getOrPut(name) {
            measureTimedValue {
                // 先洗掉名字里的格式噪音再找别名：
                // 外网源常见 "CCTV-1 (720p)"、"湖南卫视 [Geo-blocked]"，
                // 只靠后缀表删不掉括号，跨源合并就会全部落空。
                val cleaned = sanitizeName(name).ifEmpty { name.trim() }

                // 候选按「原样 → 逐个剥后缀」排列，并且**必须原样优先**：
                // CCTV-4K 剥掉后缀只剩 CCTV，若直接查剥离结果会把超高清台误归一。
                val candidates = buildList {
                    add(cleaned)
                    getNormalizedSuffixes().forEach { suffix ->
                        val stripped = cleaned.removeSuffix(suffix).trim()
                        if (stripped.length >= 2 && stripped.uppercase() !in bareNetworkNames) {
                            add(stripped)
                        }
                    }
                }.distinct()

                candidates.firstNotNullOfOrNull { findAliasName(it) }
                    ?: candidates.firstNotNullOfOrNull { candidate ->
                        // CCTV-1 / CCTV 1 这类分隔符写法归一后再查一次
                        val normalized = normalizeCctvSeparator(candidate)
                        if (normalized != candidate) findAliasName(normalized) else null
                    }
                    ?: candidates.last()
            }.let {
                if (it.value != name) {
                    log.d(
                        "standardChannelName(${nameCache.size()}): $name -> ${it.value}",
                        null,
                        it.duration
                    )
                }
                it.value
            }
        }
    }

    private fun getNormalizedSuffixes(): List<String> {
        return _aliasMap.getOrElse("__suffix") { emptyList() } + builtinAlias.getOrElse("__suffix") { emptyList() }
    }

    /** 需要清洗的成对括号：(720p)、[Geo-blocked]、【高清】、FD(1080p) 之类 */
    private val bracketPairs = listOf('(' to ')', '（' to '）', '[' to ']', '【' to '】')

    /**
     * 去掉频道名里的括号段。
     *
     * 外网源（iptv-org 等）习惯把分辨率、地区限制写在名字尾部，
     * `CCTV-1 (720p)` 直接查别名表是查不到的，必须先剥掉这一层。
     * 括号内容多为「720p」「Geo-blocked」「高清」这类格式标记，剥掉不会损失台名信息。
     */
    private fun stripBrackets(raw: String): String {
        var text = raw
        bracketPairs.forEach { (open, close) ->
            while (true) {
                val start = text.indexOf(open)
                if (start < 0) return@forEach
                val end = text.indexOf(close, start + 1)
                if (end < 0) return@forEach
                text = text.removeRange(start, end + 1).trim()
            }
        }
        return text
    }

    /** `CCTV-1` / `CCTV 1` / `cctv_5` 里的分隔符归一成 `CCTV1` 这类标准形态 */
    private val cctvSeparator = Regex("^cctv[\\s\\-_]+(?=\\d)", RegexOption.IGNORE_CASE)

    private fun normalizeCctvSeparator(name: String): String =
        name.replace(cctvSeparator, "CCTV")

    /** 只剩台标没有频道号的裸名，不能当作剥离后缀的结果 */
    private val bareNetworkNames = setOf("CCTV", "CGTN")

    /**
     * 标准台名：拿来**显示**的规范写法。
     *
     * 归一化键（`standardName`）为了跨源合并稳定，用无符号的 `CCTV1`、`CCTV5+`；
     * 但央视官方台标写法是 `CCTV-1 综合`（连字符 + 空格 + 频道名），频道表上的
     * `CCTV1综合`、`CCTV-1`、`CCTV1 综合 HD` 都不是标准写法。
     *
     * 两者分工：键负责合并 / 清单匹配 / 节目单索引，显示名只上屏，互不影响。
     * 表里没有的（各省卫视、用户手写频道）原样返回——`湖南卫视` 本身就是标准名。
     */
    private val standardDisplayNames = mapOf(
        "CCTV1" to "CCTV-1 综合",
        "CCTV2" to "CCTV-2 财经",
        "CCTV3" to "CCTV-3 综艺",
        "CCTV4" to "CCTV-4 中文国际",
        "CCTV5" to "CCTV-5 体育",
        "CCTV5+" to "CCTV-5+ 体育赛事",
        "CCTV6" to "CCTV-6 电影",
        "CCTV7" to "CCTV-7 国防军事",
        "CCTV8" to "CCTV-8 电视剧",
        "CCTV9" to "CCTV-9 纪录",
        "CCTV10" to "CCTV-10 科教",
        "CCTV11" to "CCTV-11 戏曲",
        "CCTV12" to "CCTV-12 社会与法",
        "CCTV13" to "CCTV-13 新闻",
        "CCTV14" to "CCTV-14 少儿",
        "CCTV15" to "CCTV-15 音乐",
        "CCTV16" to "CCTV-16 奥林匹克",
    )

    /** 归一化键 → 标准台名（上屏用）；未收录的原样返回 */
    fun standardDisplayName(standardName: String): String =
        standardDisplayNames[standardName] ?: standardName

    /** 名字尾部用**空格**分隔的画质标记："CCTV-4K HD"、"湖南卫视 高清" */
    private val spacedTailTokens =
        listOf("UHD", "HDR", "SDR", "HD", "高清", "超清", "标清", "4K", "8K")

    private fun stripSpacedTail(raw: String): String {
        var text = raw
        while (true) {
            val token = spacedTailTokens.firstOrNull {
                text.length > it.length && text.endsWith(" $it", ignoreCase = true)
            } ?: return text
            text = text.dropLast(token.length + 1).trim()
        }
    }

    /** 统一的名字清洗：去括号段 + 去空格分隔的尾部画质标记 */
    private fun sanitizeName(raw: String): String = stripSpacedTail(stripBrackets(raw)).trim()

    private fun findAliasName(name: String): String? {
        return aliasMap.keys.firstOrNull { it.equals(name, ignoreCase = true) }
            ?: aliasMap.entries.firstOrNull { entry ->
                entry.value.any { it.equals(name, ignoreCase = true) }
            }?.key
            ?: builtinAlias.keys.firstOrNull { it.equals(name, ignoreCase = true) }
            ?: builtinAlias.entries.firstOrNull { entry ->
                entry.value.any { it.equals(name, ignoreCase = true) }
            }?.key
    }

    /** 随包发布的内置映射表；自定义表与其叠加，同名时自定义优先 */
    val builtinAlias by lazy {
        Globals.json.decodeFromString<Map<String, List<String>>>(
            Globals.resources.openRawResource(R.raw.channel_name_alias).bufferedReader()
                .use { it.readText() }).also { map ->
            log.d("加载默认频道名映射表完成，共 ${map.values.sumOf { it.size }} 个映射")
        }
    }

    /** 内置表原文，供管理台「用内置表初始化」直接填入编辑框 */
    fun builtinJsonText(): String = runCatching {
        Globals.resources.openRawResource(R.raw.channel_name_alias).bufferedReader()
            .use { it.readText() }
    }.getOrElse { "{}" }
}
