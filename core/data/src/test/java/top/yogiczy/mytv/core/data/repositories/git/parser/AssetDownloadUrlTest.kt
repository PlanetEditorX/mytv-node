package top.yogiczy.mytv.core.data.repositories.git.parser

import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import top.yogiczy.mytv.core.data.utils.Globals

/**
 * 发行版 asset 选择回归测试。
 *
 * v1.0.1 的 assets 第一个是 254MB 的 all 通用包，旧实现 assets.firstOrNull()
 * 会让 arm 设备拉错包；这里把"ABI 命中 / 通用兜底 / 空数组"三种形态钉死。
 */
class AssetDownloadUrlTest {
    private fun release(vararg names: String) = releaseWithTag(null, *names)

    private fun releaseWithTag(tag: String?, vararg names: String) = buildJsonObject {
        if (tag != null) put("tag_name", tag)
        put(
            "assets",
            buildJsonArray {
                names.forEach { name ->
                    add(buildJsonObject { put("browser_download_url", "https://example.test/$name") })
                }
            },
        )
    }

    private val all = "mytv-android-tv-1.0.1-all-sdk23-original.apk"
    private val arm64 = "mytv-android-tv-1.0.1-arm64-v8a-sdk23-original.apk"
    private val armv7 = "mytv-android-tv-1.0.1-armeabi-v7a-sdk23-original.apk"

    @Test
    fun `arm64 设备跳过首位的 all 通用包选 arm64`() {
        val url = release(all, armv7, arm64).assetDownloadUrl(arrayOf("arm64-v8a", "armeabi-v7a"))
        assertEquals("https://example.test/$arm64", url)
    }

    @Test
    fun `32 位设备选 armeabi-v7a`() {
        val url = release(all, arm64, armv7).assetDownloadUrl(arrayOf("armeabi-v7a"))
        assertEquals("https://example.test/$armv7", url)
    }

    @Test
    fun `没有匹配 ABI 时退回 all 通用包`() {
        val url = release(all, arm64).assetDownloadUrl(arrayOf("x86_64"))
        assertEquals("https://example.test/$all", url)
    }

    @Test
    fun `不按本项目命名发包时兜底第一个`() {
        val url = release("release.apk", "source.tar.gz").assetDownloadUrl(arrayOf("arm64-v8a"))
        assertEquals("https://example.test/release.apk", url)
    }

    @Test
    fun `assets 为空返回 null 而不是抛异常`() {
        assertNull(
            Globals.json.parseToJsonElement("""{"assets":[]}""").jsonObject
                .assetDownloadUrl(arrayOf("arm64-v8a"))
        )
    }

    @Test
    fun `tag 版本过滤：Release 里混有旧包时绝不选中旧版本`() {
        val oldArm = "mytv-android-tv-1.0.0-armeabi-v7a-sdk23-original.apk"
        val newArm = "mytv-android-tv-1.0.1-armeabi-v7a-sdk23-original.apk"
        val url = releaseWithTag("v1.0.1", oldArm, newArm)
            .assetDownloadUrl(arrayOf("armeabi-v7a"))
        assertEquals("https://example.test/$newArm", url)
    }

    @Test
    fun `tag 版本过滤：旧 all 包排在前面也不误选`() {
        val oldAll = "mytv-android-tv-1.0.0-all-sdk23-original.apk"
        val newAll = "mytv-android-tv-1.0.1-all-sdk23-original.apk"
        val url = releaseWithTag("v1.0.1", oldAll, newAll)
            .assetDownloadUrl(arrayOf("x86"))
        assertEquals("https://example.test/$newAll", url)
    }
}
