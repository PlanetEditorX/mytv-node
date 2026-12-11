package top.yogiczy.mytv.tv.utlis

import android.content.Context
import top.yogiczy.mytv.core.data.utils.Logger
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * 远程调试用的设备命令执行器。
 *
 * 为什么存在：排查网页源内核问题时，cr_MediaCodecBridge / OMX 这些系统日志只有 logcat 里有，
 * App 自己的 Logger.history 拿不到；界面文字靠 uiautomator dump；按键靠 input keyevent。
 * 以前这些全要 adb 连着电脑敲，装完包后调一次很麻烦。这里把三条命令收进 HTTP 接口。
 *
 * Android 9 上普通 app uid 无 READ_LOGS，直接 Runtime.exec("logcat") 返回空；
 * 本机 su 可用且 SELinux permissive，实测 `su -c logcat` / `su -c uiautomator dump` 都能拿到
 * （证据：adb shell su 10034 -c "su -c 'logcat -d'" 输出完整日志，普通 uid 直接跑为空）。
 * 所以所有命令统一走 su -c。没有 root 的设备会失败，接口返回明确错误，不影响正常功能。
 *
 * 安全：这些接口除了令牌鉴权，还要 Configs.remoteDebugEnabled 显式打开才生效，
 * 默认关闭。keyevent/tap 这类能控制设备的接口只接受白名单参数，不拼任意字符串。
 */
object RemoteDebug {
    private val log = Logger.create("RemoteDebug")

    private const val PREF_NAME = "remote_debug"
    private const val PREF_ENABLED = "enabled"

    /**
     * 远程调试总开关，默认关闭。
     *
     * 用独立 SP 文件而不是 Configs：这个开关是本机调试用的，不该被云同步带到别的设备，
     * 也不该出现在配置导出里。只有用户在设置里显式打开、且带有效令牌，调试接口才响应。
     */
    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_ENABLED, enabled).apply()
        log.i("远程调试已${if (enabled) "开启" else "关闭"}")
    }

    /**
     * 允许执行的 input keyevent 键码（TV 导航够用，不接受任意码）。
     *
     * 键码含义按 Android KeyEvent：19=上 20=下 21=左 22=右 23=确认。早先这张表把
     * 20/21/22/23 的注释写错成了「左/上/右/下」，远程遥控点「上」实际发的是 DPAD_DOWN，
     * 排查问题时很容易把人带偏；顺手补上切台（87/88）与播放暂停（85）、静音（164）。
     */
    private val ALLOWED_KEYS = setOf(
        3,   // HOME
        4,   // BACK
        19,  // DPAD_UP
        20,  // DPAD_DOWN
        21,  // DPAD_LEFT
        22,  // DPAD_RIGHT
        23,  // DPAD_CENTER（确认）
        24,  // VOLUME_UP
        25,  // VOLUME_DOWN
        66,  // ENTER
        82,  // MENU
        85,  // MEDIA_PLAY_PAUSE
        87,  // CHANNEL_UP
        88,  // CHANNEL_DOWN
        164, // VOLUME_MUTE
    )

    /** 命令执行结果 */
    data class Result(val ok: Boolean, val output: String)

    /** 取系统 logcat（threadtime 格式，保留 pid/tid 便于按进程区分） */
    fun logcat(lines: Int = 500): Result = run("logcat -d -v threadtime -t $lines")

    /** 取当前界面 UI 层级 XML。写到 /sdcard 再 cat 出来（直接 exec-out 会污染二进制） */
    fun uiDump(): Result {
        val path = "/sdcard/mytv_remote_ui.xml"
        val dump = run("uiautomator dump $path")
        if (!dump.ok) return dump
        val content = run("cat $path")
        // 顺手删掉，别留垃圾
        run("rm -f $path")
        return content
    }

    /** 发一个导航按键。键码必须在白名单里 */
    fun keyevent(code: Int): Result {
        if (code !in ALLOWED_KEYS) return Result(false, "keycode $code not allowed")
        return run("input keyevent $code")
    }

    /** 点按坐标。限制在合理范围，避免拼进异常参数 */
    fun tap(x: Int, y: Int): Result {
        if (x !in 0..4096 || y !in 0..4096) return Result(false, "coordinate out of range")
        return run("input tap $x $y")
    }

    /** 滑动（TV 上翻页用） */
    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, duration: Int): Result {
        val coords = listOf(x1, y1, x2, y2)
        if (coords.any { it !in 0..4096 } || duration !in 50..5000) {
            return Result(false, "swipe parameter out of range")
        }
        return run("input swipe $x1 $y1 $x2 $y2 $duration")
    }

    /**
     * 通过 su 执行命令。所有命令都是上面的固定拼接，不接受外部传入的任意命令字符串。
     * su 不可用的设备返回 ok=false，由接口层转成明确提示。
     */
    private fun run(command: String): Result = try {
        val process = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
        val output = BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { reader ->
            val sb = StringBuilder()
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                sb.append(line).append('\n')
            }
            sb.toString()
        }
        val code = process.waitFor()
        Result(code == 0, output)
    } catch (e: Exception) {
        log.e("su 执行失败: $command", e)
        Result(false, "执行失败：${e.message ?: e.javaClass.simpleName}")
    }
}
