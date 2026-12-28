package top.yogiczy.mytv.tv.ai

import android.content.Context
import com.mytvnode.node.NodeEngine
import com.mytvnode.node.NodeServerService
import org.json.JSONObject
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.tv.NodeIntegration

/**
 * 聚合引擎的在线导入（原「项目热更新」）。
 *
 * APK 不再内置服务端源码，这里只负责「按地址下载源码 zip → 安装 → 重启服务」，
 * 安装细节（依赖校验、Android 兼容改写、版本记录）都在 node-service 的 NodeEngine 里。
 */
object NodeProjectUpdater {
    private val log = Logger.create("NodeProjectUpdater")
    private const val RESTART_DELAY_MS = 1200L

    fun update(context: Context, args: JSONObject): JSONObject {
        val url = args.optString("url")
        if (url.isBlank()) {
            return JSONObject().put("ok", false).put("error", "missing args.url")
        }
        val sha = args.optString("sha256")
        return runCatching {
            NodeServerService.stop(context)
            Thread.sleep(RESTART_DELAY_MS)
            val status = NodeEngine.importUrl(context, url, sha, sourceLabel = "在线：$url")
            NodeIntegration.onSourcesChanged()
            log.i("聚合引擎已更新：v${status.version}（$url）")
            JSONObject()
                .put("ok", true)
                .put("updated", true)
                .put("url", url)
                .put("version", status.version)
        }.getOrElse { error ->
            log.e("聚合引擎更新失败：${error.message}", null)
            JSONObject().put("ok", false).put("error", error.message ?: "更新失败")
        }
    }
}
