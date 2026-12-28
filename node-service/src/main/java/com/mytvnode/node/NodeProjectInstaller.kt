package com.mytvnode.node

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipInputStream

/**
 * 聚合引擎（服务端源码）的安装器。
 *
 * 分工：
 *  - APK 只带 `assets/node-deps.zip`（node_modules 依赖树），不带任何上游业务源码；
 *  - 业务源码由用户导入（zip 文件或仓库地址），导入后与依赖拼在 `filesDir/node-project`；
 *  - 没有导入过引擎时服务不起，UI 明确显示「未安装聚合引擎」。
 *
 * 数据目录（iptv-data）与源码目录分离，重装/换源码不会丢配置和频道缓存。
 */
internal object NodeProjectInstaller {

    private const val TAG = "NodeProjectInstaller"

    /** APK 内只带依赖，命名与旧版 `nodejs-project.zip` 区分开 */
    private const val ASSET_DEPS = "node-deps.zip"

    /** 依赖树版本（APK 指纹），APK 变了就重铺 node_modules */
    private const val MARKER_DEPS = ".deps-version"

    /** 用户导入的引擎标记，存在才认为「已安装引擎」 */
    private const val MARKER_ENGINE = ".engine.json"

    private const val DEP_NAME = "node_modules"

    fun projectDir(context: Context): File = File(context.filesDir, "node-project")

    fun dataDir(context: Context): File = File(context.filesDir, "iptv-data")

    /** 当前 APK 指纹：versionName + lastUpdateTime，同版本重编译也能区分 */
    private fun apkTag(context: Context): String = runCatching {
        @Suppress("DEPRECATION")
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        "${pi.versionName}@${pi.lastUpdateTime}"
    }.getOrDefault("unknown")

    // ------------------------------------------------------------ 依赖树

    /**
     * 确保 node_modules 已铺好。只动依赖目录，不碰用户导入的源码。
     */
    fun ensureDeps(context: Context) {
        val dir = projectDir(context)
        val deps = File(dir, DEP_NAME)
        val tag = apkTag(context)
        val marker = File(dir, MARKER_DEPS)

        if (deps.isDirectory && marker.readTextOrNull() == tag) return

        Log.i(TAG, "铺设聚合引擎依赖 -> ${deps.absolutePath}")
        dir.mkdirs()
        dataDir(context).mkdirs()

        // 依赖变了只能整体替换；源码保留
        if (deps.exists()) deps.deleteRecursively()
        try {
            unzipAsset(context, ASSET_DEPS, dir)
        } catch (t: Throwable) {
            throw IllegalStateException("依赖包缺失或损坏（APK 未带 $ASSET_DEPS）", t)
        }
        marker.writeText(tag)
        File(dir, "tmp").mkdirs()

        if (!deps.isDirectory) throw IllegalStateException("依赖包缺少 node_modules")
    }

    private fun unzipAsset(context: Context, asset: String, target: File) {
        val root = target.canonicalFile
        context.assets.open(asset).use { raw ->
            ZipInputStream(raw.buffered()).use { zip ->
                unzip(zip, root, skipNodeModules = false)
            }
        }
    }

    // ------------------------------------------------------------ 引擎状态

    data class EngineInfo(
        /** 源码 package.json 的 version，取不到时为空 */
        val version: String = "",
        /** 导入来源：文件 / 地址 */
        val source: String = "",
        /** 导入时间（毫秒） */
        val importedAt: Long = 0L,
    )

    fun isEngineInstalled(context: Context): Boolean =
        File(projectDir(context), "app.js").isFile && File(projectDir(context), MARKER_ENGINE).isFile

    fun engineInfo(context: Context): EngineInfo? {
        if (!isEngineInstalled(context)) return null
        val marker = File(projectDir(context), MARKER_ENGINE).takeIf { it.isFile } ?: return null
        return runCatching {
            val json = JSONObject(marker.readText())
            EngineInfo(
                version = json.optString("version"),
                source = json.optString("source"),
                importedAt = json.optLong("importedAt"),
            )
        }.getOrNull()
    }

    // ------------------------------------------------------------ 旧内置源码清理

    /**
     * 清掉旧版本 APK 解包出来的源码（没有导入标记的就是我们内置的），
     * 依赖目录保留。升级后第一次启动调用一次即可。
     */
    fun purgeLegacy(context: Context) {
        val dir = projectDir(context)
        if (!dir.isDirectory) return
        if (File(dir, MARKER_ENGINE).isFile) return
        if (!File(dir, "app.js").isFile) return

        Log.i(TAG, "清理旧内置聚合源码（保留依赖）：${dir.absolutePath}")
        deleteSourceFiles(dir)
    }

    // ------------------------------------------------------------ 导入

    /**
     * 从 zip 安装引擎源码（只覆盖源码，依赖沿用已铺好的 node_modules）。
     *
     * 支持 GitHub archive 那种「整包套一层目录」的结构；`node_modules/` 条目忽略，
     * 避免用户上传整包时把依赖换成自己的旧版本。
     */
    fun importZip(context: Context, zipFile: File, sourceLabel: String): EngineInfo {
        ensureDeps(context)

        val projectDir = projectDir(context)
        val staging = File(context.cacheDir, "node-engine-staging")
        if (staging.exists()) staging.deleteRecursively()
        staging.mkdirs()

        zipFile.inputStream().buffered().use { raw ->
            ZipInputStream(raw).use { zip -> unzip(zip, staging.canonicalFile) }
        }

        val root = engineRootOf(staging)
        if (!File(root, "app.js").isFile) {
            staging.deleteRecursively()
            throw IllegalStateException("源码包缺少 app.js，不是聚合引擎源码")
        }
        if (!File(root, "package.json").isFile) {
            staging.deleteRecursively()
            throw IllegalStateException("源码包缺少 package.json")
        }

        AndroidRegexCompat.rewrite(root)

        val missing = missingDependencies(root, projectDir)
        if (missing.isNotEmpty()) {
            staging.deleteRecursively()
            throw IllegalStateException(
                "依赖不完整：缺少 ${missing.joinToString("、")}。请升级 App 以更新依赖包"
            )
        }

        // 覆盖源码：先清旧源码文件，保留 node_modules / tmp / 依赖标记
        deleteSourceFiles(projectDir)
        copyDir(root, projectDir)
        File(projectDir, "tmp").mkdirs()

        val info = EngineInfo(
            version = readVersion(root),
            source = sourceLabel,
            importedAt = System.currentTimeMillis(),
        )
        writeMarker(projectDir, info)
        staging.deleteRecursively()

        Log.i(TAG, "聚合引擎已安装：v${info.version}（${info.source}）")
        return info
    }

    /** 移除用户导入的源码（依赖保留，下次导入可直接复用）。 */
    fun removeEngine(context: Context) {
        val dir = projectDir(context)
        if (!dir.isDirectory) return
        deleteSourceFiles(dir)
    }

    // ------------------------------------------------------------ 内部工具

    private fun writeMarker(dir: File, info: EngineInfo) {
        File(dir, MARKER_ENGINE).writeText(
            JSONObject()
                .put("version", info.version)
                .put("source", info.source)
                .put("importedAt", info.importedAt)
                .toString()
        )
    }

    private fun engineRootOf(staging: File): File {
        val children = staging.listFiles().orEmpty()
        val only = children.singleOrNull()
        return if (only != null && only.isDirectory) only else staging
    }

    private fun readVersion(root: File): String = runCatching {
        JSONObject(File(root, "package.json").readText()).optString("version")
    }.getOrDefault("")

    /**
     * package.json 的 dependencies 是否都能在已铺好的 node_modules 里找到。
     * 上游升级新增依赖时，旧 APK 的依赖包会缺东西，必须在这里挡住，
     * 否则 node 进程会以「模块找不到」反复重启。
     */
    private fun missingDependencies(engineRoot: File, projectDir: File): List<String> = runCatching {
        val deps = JSONObject(File(engineRoot, "package.json").readText())
            .optJSONObject("dependencies") ?: return@runCatching emptyList()
        val modulesDir = File(projectDir, DEP_NAME)
        deps.keys().asSequence()
            .filter { name -> !File(modulesDir, name.replace('/', File.separatorChar)).exists() }
            .toList()
    }.getOrDefault(emptyList())

    /** 删除源码文件，保留依赖与运行目录 */
    private fun deleteSourceFiles(dir: File) {
        val keep = setOf(DEP_NAME, "tmp", MARKER_DEPS)
        dir.listFiles().orEmpty()
            .filter { it.name !in keep }
            .forEach { runCatching { it.deleteRecursively() } }
    }

    private fun copyDir(from: File, to: File) {
        val children = from.listFiles().orEmpty()
        for (child in children) {
            // 源码包里的依赖一律忽略，避免覆盖 APK 铺好的依赖树
            if (child.name == DEP_NAME) continue
            val target = File(to, child.name)
            if (child.isDirectory) {
                target.mkdirs()
                copyDir(child, target)
            } else {
                target.parentFile?.mkdirs()
                child.copyTo(target, overwrite = true)
            }
        }
    }

    private fun unzip(zip: ZipInputStream, root: File, skipNodeModules: Boolean = true) {
        val rootPath = root.canonicalPath
        while (true) {
            val e = zip.nextEntry ?: break
            val name = e.name
            if (skipNodeModules && (name.startsWith("$DEP_NAME/") || name == DEP_NAME)) {
                zip.closeEntry()
                continue
            }
            val out = File(root, name)
            val canonical = out.canonicalPath
            if (canonical != rootPath && !canonical.startsWith(rootPath + File.separator)) {
                throw IllegalStateException("非法压缩包条目: $name")
            }
            if (e.isDirectory) {
                out.mkdirs()
            } else {
                out.parentFile?.mkdirs()
                out.outputStream().use { zip.copyTo(it, 64 * 1024) }
            }
            zip.closeEntry()
        }
    }

    private fun File.readTextOrNull(): String? =
        takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }
}
