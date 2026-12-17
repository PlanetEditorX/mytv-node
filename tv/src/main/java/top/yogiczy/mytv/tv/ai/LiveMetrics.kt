package top.yogiczy.mytv.tv.ai

import org.json.JSONArray
import org.json.JSONObject
import java.util.ArrayDeque

/**
 * 直播可观测指标与事件环：供 /v1/state、/v1/events 和诊断使用。
 * 只记录计数器与最近事件，不参与换线决策。
 */
object LiveMetrics {
    private const val MAX_EVENTS = 200

    private data class Event(
        val seq: Long,
        val ts: Long,
        val type: String,
        val channel: String,
        val line: String,
        val message: String,
    )

    private val lock = Any()
    private val events = ArrayDeque<Event>()
    private var seq = 0L

    @Volatile
    var lineSwitches: Int = 0
        private set

    @Volatile
    var failures: Int = 0
        private set

    @Volatile
    var watchdogTriggers: Int = 0
        private set

    @Volatile
    var recoveries: Int = 0
        private set

    @Volatile
    var lastStallMs: Long = 0L
        private set

    fun record(
        type: String,
        channel: String,
        line: String,
        message: String,
    ) {
        when (type) {
            "ready" -> recoveries += 1
            "lineSwitch" -> lineSwitches += 1
            "watchdog" -> watchdogTriggers += 1
            "error", "interrupt" -> failures += 1
        }
        synchronized(lock) {
            seq += 1
            events.addLast(
                Event(
                    seq = seq,
                    ts = System.currentTimeMillis(),
                    type = type,
                    channel = channel,
                    line = line,
                    message = message,
                ),
            )
            while (events.size > MAX_EVENTS) {
                events.removeFirst()
            }
        }
    }

    fun noteStall(stallMs: Long) {
        lastStallMs = stallMs
    }

    fun snapshot(): JSONObject =
        JSONObject()
            .put("lineSwitches", lineSwitches)
            .put("failures", failures)
            .put("watchdogTriggers", watchdogTriggers)
            .put("recoveries", recoveries)
            .put("lastStallMs", lastStallMs)
            .put("events", currentSeq())

    fun eventsJson(
        sinceSeq: Long,
        limit: Int,
    ): JSONObject {
        val list = JSONArray()
        val snapshot = synchronized(lock) { events.toList() }
        snapshot
            .filter { event -> event.seq > sinceSeq }
            .takeLast(limit.coerceIn(1, MAX_EVENTS))
            .forEach { event ->
                list.put(
                    JSONObject()
                        .put("seq", event.seq)
                        .put("ts", event.ts)
                        .put("type", event.type)
                        .put("channel", event.channel)
                        .put("line", event.line)
                        .put("message", event.message),
                )
            }
        return JSONObject().put("seq", currentSeq()).put("events", list)
    }

    private fun currentSeq(): Long = synchronized(lock) { seq }
}
