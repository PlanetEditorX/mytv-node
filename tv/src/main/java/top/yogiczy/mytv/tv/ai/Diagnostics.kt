package top.yogiczy.mytv.tv.ai

import android.os.Build
import org.json.JSONObject
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.tv.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 诊断包：状态/事件/EPG 健康度/聚合服务运行信息打包成 zip，供远程排障。
 * 只包含结构化状态与版本信息，不读取用户 Token/配置明文。
 */
object Diagnostics {
    fun build(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            put(zip, "meta.json", meta().toString())
            put(zip, "state.json", AiBridge.stateJson())
            put(zip, "ui-tree.json", AiBridge.uiTreeJson())
            put(zip, "events.json", LiveMetrics.eventsJson(0, 200).toString())
            put(zip, "epg-health.json", EpgHealth.json().toString())
            nodeRuntime()?.let { put(zip, "node-runtime.txt", it) }
            put(
                zip,
                "README.txt",
                "mytv-node diagnostics bundle\n" +
                    "state.json: /v1/state\nui-tree.json: /v1/ui/tree\n" +
                    "events.json: /v1/events\nepeg-health.json: /v1/state.epgHealth\n",
            )
        }
        return out.toByteArray()
    }

    private fun meta(): JSONObject =
        JSONObject()
            .put("app", BuildConfig.VERSION_NAME)
            .put("versionCode", BuildConfig.VERSION_CODE)
            .put("android", Build.VERSION.RELEASE)
            .put("sdkInt", Build.VERSION.SDK_INT)
            .put("model", Build.MODEL)
            .put("abi", Build.SUPPORTED_ABIS.joinToString(","))
            .put(
                "generatedAt",
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date()),
            )

    private fun nodeRuntime(): String? =
        runCatching {
            File(Globals.fileDir, "iptv-data/node-runtime.txt").takeIf { it.isFile }?.readText()
        }.getOrNull()

    private fun put(
        zip: ZipOutputStream,
        name: String,
        content: String,
    ) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray())
        zip.closeEntry()
    }
}
