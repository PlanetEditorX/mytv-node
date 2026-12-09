package com.mytvnode.node

import android.content.Context
import java.io.File

/**
 * 聚合服务的运行信息快照。
 *
 * 服务跑在 `:node` 独立进程里，UI 进程读不到它的内存状态（[NodeStatus] 是进程内的），
 * 所以这里把关键信息落到数据目录的一个小文件里，UI 侧读文件即可知道
 * 端口、启动时间、重启次数——用来在「聚合服务状态」页展示。
 *
 * 只写几行 key=value，不值得为此引入 JSON 依赖。
 */
object NodeRuntime {

    private const val FILE_NAME = "node-runtime.txt"

    data class Info(
        /** 服务自报的状态名，取值同 [NodeStatus.State] */
        val state: String = "",
        val port: Int = NodeStatus.DEFAULT_PORT,
        val pid: Int = 0,
        /** 本进程内的启动时间戳（毫秒），0 表示未知 */
        val startedAt: Long = 0L,
        /** 累计重启次数 */
        val restarts: Int = 0,
        /** 最后一次写入时间 */
        val updatedAt: Long = 0L,
    ) {
        fun uptimeMs(now: Long = System.currentTimeMillis()): Long =
            if (startedAt <= 0L || state != NodeStatus.State.RUNNING.name) 0L
            else (now - startedAt).coerceAtLeast(0L)
    }

    private fun file(context: Context) =
        File(NodeProjectInstaller.dataDir(context), FILE_NAME)

    /** 服务进程调用：把当前运行信息落盘（写失败不影响服务本身） */
    fun write(
        context: Context,
        state: NodeStatus.State,
        port: Int,
        restarts: Int,
        startedAt: Long,
    ) {
        runCatching {
            val now = System.currentTimeMillis()
            file(context).writeText(
                buildString {
                    appendLine("state=${state.name}")
                    appendLine("port=$port")
                    appendLine("pid=${android.os.Process.myPid()}")
                    appendLine("startedAt=$startedAt")
                    appendLine("restarts=$restarts")
                    appendLine("updatedAt=$now")
                }
            )
        }
    }

    /** UI 进程调用：读取最近一次快照，文件不存在或损坏时返回 null */
    fun read(context: Context): Info? = runCatching {
        val f = file(context)
        if (!f.exists()) return null

        val map = f.readLines()
            .mapNotNull { line ->
                val idx = line.indexOf('=')
                if (idx <= 0) null else line.substring(0, idx) to line.substring(idx + 1)
            }
            .toMap()

        Info(
            state = map["state"].orEmpty(),
            port = map["port"]?.toIntOrNull() ?: NodeStatus.DEFAULT_PORT,
            pid = map["pid"]?.toIntOrNull() ?: 0,
            startedAt = map["startedAt"]?.toLongOrNull() ?: 0L,
            restarts = map["restarts"]?.toIntOrNull() ?: 0,
            updatedAt = map["updatedAt"]?.toLongOrNull() ?: 0L,
        )
    }.getOrNull()

    /**
     * 从服务落盘的频道清单里数频道数。
     *
     * 走文件而不是请求 `/interface.m3u`：32 位进程堆上限只有 256MB，
     * 之前用 HTTP 拉取再解析直接把进程撑爆过。这里逐行计数，内存占用恒定。
     */
    fun countChannels(context: Context): Int = runCatching {
        val f = File(NodeProjectInstaller.dataDir(context), "interface.txt")
        if (!f.exists()) return -1

        var count = 0
        f.bufferedReader().useLines { lines ->
            lines.forEach { line ->
                val trimmed = line.trim()
                // TXT 格式里 `分组,#genre#` 是分组声明，不算频道
                if (trimmed.isEmpty() || trimmed.contains("#genre#")) return@forEach
                if (trimmed.contains(',')) count++
            }
        }
        count
    }.getOrDefault(-1)
}
