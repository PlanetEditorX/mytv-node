package top.yogiczy.mytv.tv.ui.screen.update

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import top.yogiczy.mytv.core.data.entities.git.GitRelease
import top.yogiczy.mytv.core.data.repositories.git.GitRepository
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.core.util.utils.Downloader
import top.yogiczy.mytv.core.util.utils.compareVersion
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.material.SnackbarType
import top.yogiczy.mytv.tv.ui.utils.Configs
import java.io.File

class UpdateViewModel(
    debugLatestRelease: GitRelease? = null,
) : ViewModel() {
    private val log = Logger.create("UpdateViewModel")

    private var _isChecking = false

    private var _isUpdating by mutableStateOf(false)
    val isUpdating get() = _isUpdating

    private var _isUpdateAvailable by mutableStateOf(false)
    val isUpdateAvailable get() = _isUpdateAvailable

    private var _updateDownloaded by mutableStateOf(false)
    val updateDownloaded get() = _updateDownloaded

    private var _latestRelease by mutableStateOf(debugLatestRelease ?: GitRelease())
    val latestRelease get() = _latestRelease


    suspend fun checkUpdate(currentVersion: String) {
        if (_isChecking) return
        if (_isUpdateAvailable) return

        val releaseUrl = releaseUrl()
        if (releaseUrl == null) {
            // 不是失败：这个 fork 本来就没有对外的更新源，没配就不该发请求、也不该报错
            log.i("未配置更新源，跳过检查更新")
            _latestRelease = GitRelease(version = currentVersion, description = "未配置更新源")
            _isUpdateAvailable = false
            return
        }

        try {
            log.i("开始检查更新...")

            _isChecking = true
            _latestRelease = GitRepository().latestRelease(releaseUrl)
            _isUpdateAvailable = _latestRelease.version.compareVersion(currentVersion) > 0

            log.i("最新版本: ${_latestRelease.version}")
        } catch (ex: Exception) {
            log.e("检查更新失败", ex)
            _latestRelease = _latestRelease.copy(description = ex.message ?: "检查更新失败")
        } finally {
            _isChecking = false
        }
    }

    /**
     * 把一个配置项摊成可请求的地址。
     *
     * 目录形式拼 `tv-stable.json`（上游那种自定义格式，本 fork 不再区分通道），
     * 含 `/releases` 的直链原样用。返回 null 表示没配。
     */
    private fun releaseUrl(): String? {
        val base = Configs.updateReleaseBaseUrl.trim().trimEnd('/')
        if (base.isEmpty()) return null
        if (base.contains("/releases")) return base
        return "$base/tv-stable.json"
    }

    /**
     * 下载地址候选列表，顺序即尝试顺序。
     *
     * 直连排第一：镜像站随时会挂，能用原站就别绕路。
     * 用户自己在设置里配了 GitHub 加速前缀时，解析器已经把前缀拼进 downloadUrl 了
     * （见 GithubGitReleaseParser），这里不再叠加内置镜像，否则会变成「镜像套镜像」的坏地址。
     */
    private fun downloadCandidates(): List<String> {
        val direct = _latestRelease.downloadUrl.trim()
        if (direct.isEmpty()) throw Exception("没有可用的下载地址")

        val candidates = mutableListOf(direct)
        if (Configs.updateDownloadMirror &&
            Configs.githubProxy.isBlank() &&
            direct.startsWith("https://github.com/")
        ) {
            candidates += Configs.updateDownloadMirrors.map { it + direct }
        }
        return candidates.distinct()
    }

    /** 镜像站有时会把错误页当 200 返回，装上去才发现是坏的。这里挡一道最基本的格式检查 */
    private fun isPlausibleApk(file: File): Boolean {
        if (!file.exists() || file.length() < 1024 * 1024) return false
        return runCatching {
            file.inputStream().use { input ->
                val head = ByteArray(4)
                // zip 魔数 PK\x03\x04，APK 就是 zip
                input.read(head) == 4 && head[0] == 0x50.toByte() && head[1] == 0x4B.toByte()
            }
        }.getOrDefault(false)
    }

    suspend fun downloadAndUpdate(latestFile: File) {
        if (!_isUpdateAvailable) return
        if (_isUpdating) return

        try {
            val candidates = downloadCandidates()
            log.i("开始下载更新，候选源 ${candidates.size} 个")
            Snackbar.show(
                "开始下载更新",
                leadingLoading = true,
                duration = 10_000,
                id = "downloadProcess",
            )

            _isUpdating = true
            _updateDownloaded = false

            Downloader.downloadToAny(
                urls = candidates,
                filePath = latestFile.path,
                onProgressCb = {
                    Snackbar.show(
                        "正在下载更新: $it%",
                        leadingLoading = true,
                        duration = 10_000,
                        id = "downloadProcess"
                    )
                },
                onRetry = { url, index, total, cause ->
                    // 最后一个失败不再提示「切换镜像」，交给外层报总的失败原因
                    if (index < total - 1) {
                        log.e("下载源失败，回退下一个: $url", cause)
                        Snackbar.show(
                            "直连失败，改用镜像 ${index + 1}/${total - 1}",
                            leadingLoading = true,
                            duration = 10_000,
                            id = "downloadProcess",
                        )
                    }
                },
            )

            if (!isPlausibleApk(latestFile)) {
                throw Exception("下载到的不是有效安装包（${latestFile.length()} 字节）")
            }

            _updateDownloaded = true
            Snackbar.show("下载更新成功")
            log.i("下载更新成功")
        } catch (ex: Exception) {
            Snackbar.show("更新失败：${ex.message}", type = SnackbarType.ERROR)
            log.e("下载更新失败", ex)
        } finally {
            _isUpdating = false
        }
    }

    companion object {
        var instance: UpdateViewModel? = null
    }
}

val updateVM: UpdateViewModel
    @Composable get() = UpdateViewModel.instance ?: viewModel<UpdateViewModel>().also {
        UpdateViewModel.instance = it
    }