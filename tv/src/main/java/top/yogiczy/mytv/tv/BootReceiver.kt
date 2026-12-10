package top.yogiczy.mytv.tv

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import top.yogiczy.mytv.core.data.utils.SP
import top.yogiczy.mytv.tv.ui.utils.Configs

/**
 * 开机自启动监听
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // 当贝等 TV ROM 会在 system_server 内过滤第三方应用的 ACTION_BOOT_COMPLETED
        // （日志：renbo.gu skip broadcast ...BootReceiver），导致开机自启失效。
        // LOCKED_BOOT_COMPLETED 在这些 ROM 上同样会发出且不被过滤，作为并列的开机时机兜底。
        val action = intent.action
        if (Intent.ACTION_BOOT_COMPLETED != action && ACTION_LOCKED_BOOT_COMPLETED != action) return

        // LOCKED_BOOT_COMPLETED 阶段用户数据尚未解锁，SP 可能不可用，做容错
        val bootLaunch = runCatching {
            SP.getInstance(context).getBoolean(Configs.KEY.APP_BOOT_LAUNCH.name, false)
        }.getOrDefault(false)
        if (!bootLaunch) return

        // 不在广播里立刻 startActivity：实测第三方桌面 app.orchard.tv 会在
        // boot_completed 后数秒内自己再 startActivity(MAIN) 抢回前台，
        // 立即启动的界面会在 84ms 内被覆盖。
        // 也不能用 Thread.sleep（BroadcastReceiver 10s 超时会 ANR），
        // 因此交给 AlarmManager 定时，等桌面稳定后再上来。
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pi = PendingIntent.getActivity(
            context,
            REQUEST_CODE,
            launchIntent,
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        runCatching {
            am.setExact(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + DELAY_MS,
                pi,
            )
        }
    }

    companion object {
        const val ACTION_LOCKED_BOOT_COMPLETED = "android.intent.action.LOCKED_BOOT_COMPLETED"

        /** 延迟时长：需大于桌面抢占前台的窗口（实测在 boot 后 4s 内），留足余量 */
        private const val DELAY_MS = 20_000L

        /** 两个开机动作可能都到，用同一 requestCode + FLAG_UPDATE_CURRENT 覆盖，避免启动两次 */
        private const val REQUEST_CODE = 1001
    }
}
