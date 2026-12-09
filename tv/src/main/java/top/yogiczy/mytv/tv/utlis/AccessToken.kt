package top.yogiczy.mytv.tv.utlis

import top.yogiczy.mytv.core.data.utils.Globals
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * 内嵌 HTTP 服务（10481）的访问令牌。
 *
 * 这个服务能改配置、读写文件、装 APK，原先只靠「在同一个局域网」这层物理隔绝保护。
 * 设备一旦连上访客 WiFi、酒店网络或合租房网络，同网段任何人都能直接读写本 App 私有目录。
 * 令牌把这层补回来。
 *
 * 令牌首次被用到时生成，落在 `files/access-token.txt`，重启和升级都不变——用户手机上
 * 存过的地址不会突然失效。要作废旧令牌，走 [rotate]。
 */
object AccessToken {
    private const val FILE_NAME = "access-token.txt"

    /** 8 字节 = 16 个十六进制字符，64 bit 随机量：地址栏放得下，猜中概率可忽略 */
    private const val TOKEN_BYTES = 8
    private const val TOKEN_HEX_LEN = TOKEN_BYTES * 2

    private val TOKEN_PATTERN = Regex("[0-9a-f]{$TOKEN_HEX_LEN}")

    @Volatile
    private var cached: String? = null

    private val tokenFile: File get() = File(Globals.fileDir, FILE_NAME)

    /** 当前令牌，必要时生成 */
    val value: String
        get() = cached ?: synchronized(this) {
            cached ?: load().also { cached = it }
        }

    /** 作废旧令牌并返回新的 */
    fun rotate(): String = synchronized(this) {
        generate().also {
            write(it)
            cached = it
        }
    }

    /** 常量时间比较，避免通过响应耗时逐字符试探 */
    fun matches(candidate: String?): Boolean {
        val given = candidate?.trim().orEmpty()
        if (given.isEmpty()) return false

        // value 首次访问要落盘；万一 Globals 还没初始化，这里是「拒绝」而不是崩
        val expected = runCatching { value }.getOrNull() ?: return false

        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            given.toByteArray(Charsets.UTF_8),
        )
    }

    private fun load(): String {
        val existing = runCatching {
            tokenFile.takeIf { it.exists() }?.readText()?.trim()
        }.getOrNull()

        if (existing != null && TOKEN_PATTERN.matches(existing)) return existing

        return generate().also { write(it) }
    }

    private fun generate(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    private fun write(token: String) {
        runCatching {
            val dir = tokenFile.parentFile ?: return
            dir.mkdirs()

            // 先写临时文件再改名，避免写一半断电留下半个令牌导致下次读到非法值
            val tmp = File(dir, "$FILE_NAME.tmp")
            tmp.writeText(token)
            if (!tmp.renameTo(tokenFile)) {
                tokenFile.writeText(token)
                tmp.delete()
            }
        }
    }
}
