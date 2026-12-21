package top.yogiczy.mytv.tv.ai

import org.json.JSONArray
import org.json.JSONObject
import top.yogiczy.mytv.core.data.repositories.epg.EpgAggregateResult

/** EPG 多源加载健康度：时区告警与逐源状态，供 AI Bridge / 设置页读取。 */
object EpgHealth {
    @Volatile
    private var warning: String? = null

    /** 供设置页/直播页展示的时区告警文本（无告警为 null） */
    val warningText: String?
        get() = warning

    @Volatile
    private var statusJson: String = "[]"

    @Volatile
    var okCount: Int = 0
        private set

    @Volatile
    var failedCount: Int = 0
        private set

    fun update(result: EpgAggregateResult) {
        warning = result.timezoneWarning
        okCount = result.okCount
        failedCount = result.failedCount
        val array = JSONArray()
        result.statuses.forEach { status ->
            array.put(
                JSONObject()
                    .put("name", status.name)
                    .put("url", status.url)
                    .put("ok", status.ok)
                    .put("channels", status.channels)
                    .put("programmes", status.programmes)
                    .put("offsetMinutes", status.offsetMinutes ?: JSONObject.NULL)
                    .put("appliedShiftMinutes", status.appliedShiftMinutes ?: JSONObject.NULL)
                    .put("error", status.error ?: JSONObject.NULL),
            )
        }
        statusJson = array.toString()
    }

    fun json(): JSONObject =
        JSONObject()
            .put("warning", warning ?: JSONObject.NULL)
            .put("okCount", okCount)
            .put("failedCount", failedCount)
            .put("sources", runCatching { JSONArray(statusJson) }.getOrElse { JSONArray() })
}
