package top.yogiczy.mytv.core.data.repositories.epg

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import top.yogiczy.mytv.core.data.entities.epg.Epg
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeList
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.utils.ChannelAlias
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Logger
import java.io.File
import java.util.TimeZone

/** 单个 EPG 源的加载结果。 */
data class EpgSourceStatus(
    val name: String,
    val url: String,
    val ok: Boolean,
    val channels: Int = 0,
    val programmes: Int = 0,
    val offsetMinutes: Int? = null,
    /** 已实际补偿的分钟数（null/0 表示未补偿） */
    val appliedShiftMinutes: Int? = null,
    val error: String? = null,
)

/** 多源合并结果：成功的源合并成一份；部分失败不影响其它源。 */
data class EpgAggregateResult(
    val epgList: EpgList,
    val statuses: List<EpgSourceStatus>,
) {
    val okCount: Int get() = statuses.count { it.ok }
    val failedCount: Int get() = statuses.count { !it.ok }

    /** 源时区与设备不一致时的提示；全部一致或未知时为 null。 */
    val timezoneWarning: String?
        get() {
            val device = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000
            // 已经按设置补偿过的源不再告警
            val mismatched = statuses
                .filter { (it.appliedShiftMinutes ?: 0) == 0 }
                .mapNotNull { it.offsetMinutes }
                .filter { it != device }
                .distinct()
            if (mismatched.isEmpty()) return null
            return "EPG 源时区 ${mismatched.joinToString("/") { formatOffset(it) }} 与设备 " +
                "${formatOffset(device)} 不一致，节目时间可能偏移"
        }

    private fun formatOffset(minutes: Int): String {
        val sign = if (minutes < 0) "-" else "+"
        val abs = kotlin.math.abs(minutes)
        return "%s%02d:%02d".format(sign, abs / 60, abs % 60)
    }
}

/**
 * 多 EPG 源并行加载与合并：
 * - 源顺序即优先级；同频道同开始时间保留高优先级源；
 * - 重叠节目丢弃后出现的条目，保留简介/时长更完整的一条；
 * - 单个源失败只记录状态，不拖垮其它源。
 */
object EpgAggregator {
    private val log = Logger.create("EpgAggregator")
    private val START_OFFSET = Regex("start=\"[0-9]{14}\\s+([+-][0-9]{4})\"")
    private val CACHE_HEAD_BYTES = 64 * 1024

    suspend fun load(
        sources: List<EpgSource>,
        allowRefresh: Boolean,
        shiftMode: Int = TimeShiftMode.AUTO.value,
    ): EpgAggregateResult =
        coroutineScope {
            val distinct = sources.filter { it.url.isNotBlank() }.distinctBy { it.url }
            val results =
                distinct
                    .map { source ->
                        async(Dispatchers.IO) { loadOne(source, allowRefresh, shiftMode) }
                    }.awaitAll()

            val successes = results.filter { it.epg != null }
            if (successes.isEmpty()) {
                val errors = results.joinToString("；") { "${it.status.name}（${it.status.error}）" }
                log.e("全部 EPG 源加载失败：$errors", null)
            }
            EpgAggregateResult(
                epgList = EpgList(merge(successes.mapNotNull { it.epg })),
                statuses = results.map { it.status },
            )
        }

    private class Loaded(
        val status: EpgSourceStatus,
        val epg: List<Epg>?,
    )

    private suspend fun loadOne(
        source: EpgSource,
        allowRefresh: Boolean,
        shiftMode: Int,
    ): Loaded =
        runCatching {
            val offset = readOffsetMinutes(source)
            val shift = shiftMinutesFor(shiftMode, offset)
            val raw = EpgRepository(source).getEpgList(allowRefresh = allowRefresh)
            val list = if (shift == 0) raw else shiftEpgList(raw, shift)
            Loaded(
                status =
                    EpgSourceStatus(
                        name = source.name,
                        url = source.url,
                        ok = true,
                        channels = list.size,
                        programmes = list.sumOf { it.programmeList.size },
                        offsetMinutes = offset,
                        appliedShiftMinutes = shift,
                    ),
                epg = list.toList(),
            )
        }.getOrElse { error ->
            log.e("EPG 源加载失败：${source.name} ${error.message}", null)
            Loaded(
                status =
                    EpgSourceStatus(
                        name = source.name,
                        url = source.url,
                        ok = false,
                        offsetMinutes = readOffsetMinutes(source),
                        error = error.message ?: "加载失败",
                    ),
                epg = null,
            )
        }

    private fun merge(lists: List<List<Epg>>): List<Epg> {
        data class Entry(
            val names: MutableList<String> = mutableListOf(),
            val programmes: MutableList<EpgProgramme> = mutableListOf(),
            var logo: String? = null,
        )

        val entries = LinkedHashMap<String, Entry>()
        lists.forEach { list ->
            list.forEach { epg ->
                val names = epg.channelList.filter { it.isNotBlank() }
                val key =
                    names.firstOrNull()?.let { ChannelAlias.standardChannelName(it).lowercase() }
                        ?: return@forEach
                val entry = entries.getOrPut(key) { Entry() }
                entry.names += names
                entry.programmes += epg.programmeList
                if (entry.logo == null) {
                    entry.logo = epg.logo
                }
            }
        }

        return entries.map { (key, entry) ->
            Epg(
                channelList = entry.names.distinct().ifEmpty { listOf(key) },
                logo = entry.logo,
                programmeList = EpgProgrammeList(mergeProgrammes(entry.programmes)),
            )
        }
    }

    private fun mergeProgrammes(programmes: List<EpgProgramme>): List<EpgProgramme> {
        val byStart = LinkedHashMap<Long, EpgProgramme>()
        programmes.forEach { programme ->
            val existing = byStart[programme.startAt]
            if (existing == null) {
                byStart[programme.startAt] = programme
            } else if (existing.title.isBlank() && programme.title.isNotBlank()) {
                byStart[programme.startAt] = programme
            }
        }
        val sorted = byStart.values.sortedBy { it.startAt }
        val merged = mutableListOf<EpgProgramme>()
        var lastEnd = Long.MIN_VALUE
        var lastStart = Long.MIN_VALUE
        sorted.forEach { programme ->
            val duplicate = programme.startAt == lastStart
            val overlap = programme.startAt < lastEnd
            if (!duplicate && !overlap) {
                merged += programme
                lastStart = programme.startAt
                lastEnd = maxOf(lastEnd, programme.endAt)
            }
        }
        return merged
    }

    /** 从源缓存的 XML 头部识别时区偏移（分钟）；没有缓存或解析失败返回 null。 */
    private fun readOffsetMinutes(source: EpgSource): Int? =
        runCatching {
            val file = File(Globals.cacheDir, source.cacheFileName("xml"))
            if (!file.isFile) return null
            val head =
                file.inputStream().use { stream ->
                    val buffer = ByteArray(CACHE_HEAD_BYTES)
                    val read = stream.read(buffer)
                    if (read <= 0) "" else String(buffer, 0, read, Charsets.UTF_8)
                }
            val raw = START_OFFSET.find(head)?.groupValues?.get(1) ?: return null
            val sign = if (raw.startsWith("-")) -1 else 1
            val hours = raw.substring(1, 3).toIntOrNull() ?: return null
            val minutes = raw.substring(3, 5).toIntOrNull() ?: return null
            sign * (hours * 60 + minutes)
        }.getOrNull()

    /** 时区补偿模式：AUTO 按源声明时区与设备的差值补，也可手动 +1h/-1h 或关闭 */
    enum class TimeShiftMode(val value: Int, val label: String) {
        OFF(0, "不补偿"),
        AUTO(1, "自动（按源时区）"),
        PLUS_ONE(2, "+1 小时"),
        MINUS_ONE(3, "-1 小时");

        companion object {
            fun fromValue(value: Int): TimeShiftMode =
                entries.firstOrNull { it.value == value } ?: AUTO
        }
    }

    private fun shiftMinutesFor(mode: Int, sourceOffset: Int?): Int =
        when (TimeShiftMode.fromValue(mode)) {
            TimeShiftMode.OFF -> 0
            TimeShiftMode.PLUS_ONE -> 60
            TimeShiftMode.MINUS_ONE -> -60
            TimeShiftMode.AUTO -> {
                val declared = sourceOffset ?: return 0
                val device =
                    TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000
                val diff = device - declared
                // 差值超过半天基本是数据异常，宁可不动也不把节目挪到别的日期
                if (diff != 0 && kotlin.math.abs(diff) <= 12 * 60) diff else 0
            }
        }

    private fun shiftEpgList(list: List<Epg>, shiftMinutes: Int): List<Epg> {
        val deltaMs = shiftMinutes * 60_000L
        return list.map { epg ->
            epg.copy(
                programmeList = EpgProgrammeList(
                    epg.programmeList.map { programme ->
                        programme.copy(
                            startAt = programme.startAt + deltaMs,
                            endAt = programme.endAt + deltaMs,
                        )
                    },
                ),
            )
        }
    }
}
