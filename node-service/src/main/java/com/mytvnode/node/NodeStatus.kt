package com.mytvnode.node

import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * 内嵌聚合服务的运行状态。UI 侧只读这里，不直接碰 Service。
 */
object NodeStatus {

    /** 聚合服务监听端口，和 akiralereal/iptv 默认一致 */
    const val PORT = 1905

    /** 直播源（M3U） */
    const val M3U_URL = "http://127.0.0.1:$PORT/interface.m3u"

    /** 聚合节目单（XMLTV） */
    const val EPG_URL = "http://127.0.0.1:$PORT/playback.xml"

    /** 管理后台 */
    const val ADMIN_URL = "http://127.0.0.1:$PORT/admin"

    const val SOURCE_NAME = "内置聚合源（本机）"
    const val EPG_NAME = "内置节目单（本机）"

    private const val PREF = "node_service"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_READY = "ready"

    enum class State { STOPPED, STARTING, RUNNING, FAILED }

    @Volatile
    var state: State = State.STOPPED
        private set(value) {
            field = value
            onStateChanged?.invoke(value)
        }

    @Volatile
    var message: String = "未启动"

    @Volatile
    var restartCount: Int = 0

    var onStateChanged: ((State) -> Unit)? = null

    fun isReady(): Boolean = state == State.RUNNING

    fun enabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, on).apply()
        if (on) NodeServerService.start(context) else NodeServerService.stop(context)
    }

    fun markReady(context: Context, ready: Boolean) {
        prefs(context).edit().putBoolean(KEY_READY, ready).apply()
    }

    fun lastReady(context: Context): Boolean =
        prefs(context).getBoolean(KEY_READY, false)

    internal fun update(s: State, msg: String) {
        message = msg
        state = s
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** 当前进程是否主进程（:node 进程里不要重复启动服务） */
    val isMainProcess: Boolean
        get() {
            val name = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    Class.forName("android.app.ActivityThread")
                        .getMethod("currentProcessName")
                        .invoke(null) as? String
                } else null
            }.getOrNull() ?: runCatching {
                java.io.File("/proc/self/cmdline").readText().trim().trimEnd('\u0000')
            }.getOrDefault("")

            return !name.endsWith(":node")
        }
}
