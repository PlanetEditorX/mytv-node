package top.yogiczy.mytv.tv.utlis

import android.content.Context
import android.content.Intent
import com.koushikdutta.async.AsyncServer
import com.koushikdutta.async.http.body.JSONObjectBody
import com.koushikdutta.async.http.body.MultipartFormDataBody
import com.koushikdutta.async.http.body.StringBody
import com.koushikdutta.async.http.server.AsyncHttpServer
import com.koushikdutta.async.http.server.AsyncHttpServerRequest
import com.koushikdutta.async.http.server.AsyncHttpServerResponse
import com.mytvnode.node.NodeEngine
import com.mytvnode.node.NodeServerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import org.json.JSONArray
import org.json.JSONObject
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSourceList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourceList
import top.yogiczy.mytv.core.data.entities.vod.VodSource
import top.yogiczy.mytv.core.data.entities.vod.VodSourceList
import top.yogiczy.mytv.core.data.repositories.epg.EpgRepository
import top.yogiczy.mytv.core.data.repositories.iptv.IptvRepository
import top.yogiczy.mytv.core.data.repositories.vod.TvBoxVodRepository
import top.yogiczy.mytv.core.data.repositories.vod.VodPlaybackResolver
import top.yogiczy.mytv.core.data.utils.ChannelAlias
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Loggable
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.core.data.utils.SP
import top.yogiczy.mytv.core.util.utils.ApkInstaller
import top.yogiczy.mytv.tv.BuildConfig
import top.yogiczy.mytv.tv.NodeIntegration
import top.yogiczy.mytv.tv.HttpServerService
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.sync.CloudSync
import top.yogiczy.mytv.tv.sync.CloudSyncData
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.material.SnackbarType
import top.yogiczy.mytv.tv.ui.screen.components.AppThemeDef
import top.yogiczy.mytv.tv.ui.utils.Configs
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.SocketException


object HttpServer : Loggable("HttpServer") {
    private const val SERVER_PORT = 10481

    /** 监听成功后置 true，设置页据此显示「运行中」 */
    @Volatile
    var isServing: Boolean = false
        private set

    /** 令牌三个入口：请求头（页面内 fetch 用）、查询串（地址栏/扫码用）、Cookie（换一次之后自动带） */
    private const val TOKEN_HEADER = "X-Auth-Token"
    private const val TOKEN_QUERY = "t"
    private const val TOKEN_COOKIE = "mytv_token"

    private val uploadedApkFile by lazy {
        File(Globals.cacheDir, "uploaded_apk.apk").apply { deleteOnExit() }
    }

    val serverUrl by lazy { "http://${getLocalIpAddress()}:${SERVER_PORT}" }

    /**
     * 带令牌的入口地址。扫码/手输都该用它，首次打开后服务端会换成 Cookie，
     * 用户后续自己存书签也不会失效（令牌是持久化的）。
     */
    fun pageUrl(path: String = "/"): String {
        val normalized = if (path.startsWith("/")) path else "/$path"
        return "$serverUrl$normalized?$TOKEN_QUERY=${AccessToken.value}"
    }

    fun start(context: Context) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val server = AsyncHttpServer()

                server.addAction("OPTIONS", ".+") { _, response ->
                    wrapResponse(response)
                    response.send("ok")
                }

                server.listen(AsyncServer.getDefault(), SERVER_PORT)
                isServing = true

                // 预热：令牌是懒生成的，若从不访问 UI 侧入口就不会落盘，
                // 401 说明页上的「去设置里看令牌」就无从谈起
                AccessToken.value

                server.get("/") page@{ request, response ->
                    if (!gatePage(request, response)) return@page
                    handleRawResource(response, context, "text/html; charset=utf-8", R.raw.admin_panel)
                }

                server.get("/admin") page@{ request, response ->
                    if (!gatePage(request, response)) return@page
                    handleRawResource(response, context, "text/html; charset=utf-8", R.raw.admin_panel)
                }

                server.get("/advance") page@{ request, response ->
                    if (!gatePage(request, response)) return@page
                    handleAssets(response, context, "text/html", "remote-configs/index.html")
                }

                // 电视上敲不了字的两项（代理、流类型正则）走这张小表单：手机/电脑打开填
                server.get("/node") page@{ request, response ->
                    if (!gatePage(request, response)) return@page
                    wrapResponse(response).apply {
                        setContentType("text/html; charset=utf-8")
                        send(NodeAdvancedPage.html(AccessToken.value))
                    }
                }

                server.get("/remote-configs/(.*)") { request, response ->
                    val contentType = when (request.path.split(".").last()) {
                        "css" -> "text/css"
                        "js" -> "text/javascript"
                        "html" -> "text/html"
                        "json" -> "application/json"
                        "svg" -> "image/svg+xml"
                        "png" -> "image/png"
                        else -> "text/plain"
                    }

                    handleAssets(response, context, contentType, request.path.removePrefix("/"))
                }

                // ---- Animeko json-api 源（本机 127.0.0.1 内部使用）----
                server.get("/ja") { request, response ->
                    runCatching {
                        val src = request.query.getString("src") ?: "xifan"
                        val ac = request.query.getString("ac") ?: "list"
                        JsonApiStream.startOnce()
                        val base = "http://127.0.0.1:$SERVER_PORT"
                        val body = runBlocking {
                            when {
                                ac != "detail" -> JSONObject().apply {
                                    put("code", 1)
                                    put("msg", "数据列表")
                                    put("page", 1)
                                    put("pagecount", 1)
                                    put("limit", 20)
                                    put("total", 0)
                                    put("class", JSONArray().put(JSONObject().put("type_id", 1).put("type_name", "动漫")))
                                    put("list", JSONArray())
                                }.toString()

                                !request.query.getString("ids").isNullOrBlank() -> {
                                    val ids = request.query.getString("ids")!!
                                    val subjectId = ids.substringAfter(':', ids)
                                    val eps = JsonApiSources.episodes(src, subjectId)
                                    val play = eps.joinToString("#") { e ->
                                        e.name + "$" + JsonApiStream.url(src, e.id)
                                    }
                                    val item = JSONObject().apply {
                                        put("vod_id", ids)
                                        put("vod_name", "")
                                        put("vod_play_from", src)
                                        put("vod_play_url", play)
                                    }
                                    JSONObject().apply {
                                        put("code", 1)
                                        put("msg", "数据列表")
                                        put("page", 1)
                                        put("pagecount", 1)
                                        put("limit", 20)
                                        put("total", 1)
                                        put("list", JSONArray().put(item))
                                    }.toString()
                                }

                                else -> {
                                    val kw = request.query.getString("wd") ?: ""
                                    val items = JsonApiSources.search(src, kw)
                                    val arr = JSONArray()
                                    items.forEach { it ->
                                        arr.put(
                                            JSONObject().apply {
                                                put("vod_id", src + ":" + it.id)
                                                put("vod_name", it.name)
                                                put("vod_play_from", src)
                                                put("vod_play_url", "")
                                            },
                                        )
                                    }
                                    JSONObject().apply {
                                        put("code", 1)
                                        put("msg", "数据列表")
                                        put("page", 1)
                                        put("pagecount", 1)
                                        put("limit", 20)
                                        put("total", arr.length())
                                        put("list", arr)
                                    }.toString()
                                }
                            }
                        }
                        wrapResponse(response).apply {
                            setContentType("application/json; charset=utf-8")
                            send(body)
                        }
                    }.onFailure { e ->
                        wrapResponse(response).apply {
                            setContentType("application/json; charset=utf-8")
                            send(JSONObject().put("code", 0).put("msg", e.message ?: "").toString())
                        }
                    }
                }

                // 上游（AniWatch 等）校验 Referer/Cookie，302 过去会 403，这里做本机流代理
                server.get("/ja/stream") { request, response ->
                    val src = request.query.getString("src") ?: "xifan"
                    val id = request.query.getString("id") ?: ""
                    val range = request.headers.get("Range")
                    val url = if (id.isBlank()) null else runBlocking {
                        runCatching { JsonApiSources.play(src, id) }.getOrNull()
                    }
                    if (url.isNullOrBlank()) {
                        wrapResponse(response).apply {
                            code(502)
                            setContentType("text/plain; charset=utf-8")
                            send("no media")
                        }
                        return@get
                    }
                    runCatching {
                        val builder = okhttp3.Request.Builder().url(url)
                            .header("User-Agent", "Mozilla/5.0 (Linux; Android 9) Chrome/120 Mobile Safari/537.36")
                            .header("Referer", "https://www.aniwatch.top/")
                            .header("Cookie", "b=b1")
                        if (!range.isNullOrBlank()) builder.header("Range", range)
                        val up = okhttp3.OkHttpClient().newCall(builder.build()).execute()
                        val body = up.body
                        response.code(up.code)
                        response.setContentType(up.header("Content-Type") ?: "application/octet-stream")
                        up.header("Content-Range")?.let { response.headers.set("Content-Range", it) }
                        response.headers.set("Accept-Ranges", "bytes")
                        if (body == null) {
                            response.end()
                            return@get
                        }
                        // 上游不支持 Range（返回 200 全量）时，本地跳过前 start 字节再按需截断
                        if (up.code != 206 && !range.isNullOrBlank()) {
                            val spec = range!!.removePrefix("bytes=").split("-")
                            val start = spec.getOrNull(0)?.toLongOrNull() ?: 0L
                            val end = spec.getOrNull(1)?.toLongOrNull() ?: -1L
                            val ins = body.byteStream()
                            var skipped = 0L
                            while (skipped < start) {
                                val n = ins.skip(start - skipped)
                                if (n <= 0) break
                                skipped += n
                            }
                            val len = if (end >= start) end - start + 1 else -1L
                            response.code(206)
                            response.headers.set(
                                "Content-Range",
                                "bytes $start-" + (if (end >= start) end else "*") + "/*",
                            )
                            if (len >= 0) response.sendStream(ins, len) else response.sendStream(ins, body.contentLength() - start)
                        } else {
                            response.sendStream(body.byteStream(), body.contentLength())
                        }
                    }.onFailure {
                        wrapResponse(response).apply {
                            code(502)
                            setContentType("text/plain; charset=utf-8")
                            send("proxy fail")
                        }
                    }
                }

                server.getGuarded("/api/info") { _, response ->
                    handleGetInfo(response, context)
                }

                server.getGuarded("/v1/state") { _, response ->
                    wrapResponse(response).apply {
                        setContentType("application/json; charset=utf-8")
                        send(top.yogiczy.mytv.tv.ai.AiBridge.stateJson())
                    }
                }

                server.getGuarded("/v1/ui/tree") { _, response ->
                    wrapResponse(response).apply {
                        setContentType("application/json; charset=utf-8")
                        send(top.yogiczy.mytv.tv.ai.AiBridge.uiTreeJson())
                    }
                }

                server.getGuarded("/v1/events") { request, response ->
                    val since = runCatching { request.query.getString("sinceSeq")?.toLongOrNull() }.getOrNull() ?: 0L
                    val limit = runCatching { request.query.getString("limit")?.toIntOrNull() }.getOrNull() ?: 100
                    wrapResponse(response).apply {
                        setContentType("application/json; charset=utf-8")
                        send(top.yogiczy.mytv.tv.ai.LiveMetrics.eventsJson(since, limit).toString())
                    }
                }

                server.getGuarded("/v1/diagnostics/bundle") { _, response ->
                    val bytes = top.yogiczy.mytv.tv.ai.Diagnostics.build()
                    val digest =
                        java.security.MessageDigest
                            .getInstance("SHA-256")
                            .digest(bytes)
                            .joinToString("") { "%02x".format(it) }
                    response.setContentType("application/zip")
                    response.headers.set(
                        "Content-Disposition",
                        "attachment; filename=\"mytv-node-diagnostics.zip\"",
                    )
                    response.headers.set("X-Digest-Sha256", digest)
                    response.sendStream(java.io.ByteArrayInputStream(bytes), bytes.size.toLong())
                }

                server.postGuarded("/v1/actions") { request, response ->
                    val responseObject = wrapResponse(response)
                    runCatching {
                        val body = request.getBody<JSONObjectBody>().get()
                        val action = body.optString("action")
                        val args = body.optJSONObject("args") ?: JSONObject()
                        if (action == "nodeUpdate") {
                            top.yogiczy.mytv.tv.ai.NodeProjectUpdater.update(context, args).toString()
                        } else {
                            top.yogiczy.mytv.tv.ai.AiBridge.action(action, args)
                        }
                    }.onSuccess { json ->
                        responseObject.setContentType("application/json; charset=utf-8")
                        responseObject.send(json)
                    }.onFailure { error ->
                        responseObject.setContentType("application/json; charset=utf-8")
                        responseObject.send(
                            JSONObject()
                                .put("ok", false)
                                .put("error", error.message ?: "bad request")
                                .toString(),
                        )
                    }
                }

                server.postGuarded("/api/iptv-source/push") { request, response ->
                    handleIptvSourcePush(request, response)
                }

                server.postGuarded("/api/epg-source/push") { request, response ->
                    handleEpgSourcePush(request, response)
                }

                server.getGuarded("/api/vod-source/list") { _, response ->
                    handleVodSourceList(response)
                }

                server.postGuarded("/api/vod-source/push") { request, response ->
                    handleVodSourcePush(request, response)
                }

                server.postGuarded("/api/vod-source/set-current") { request, response ->
                    handleVodSourceSetCurrent(request, response)
                }

                server.postGuarded("/api/vod-source/delete") { request, response ->
                    handleVodSourceDelete(request, response)
                }

                server.getGuarded("/api/channel-alias") { _, response ->
                    handleGetChannelAlias(response)
                }

                server.postGuarded("/api/channel-alias") { request, response ->
                    handleUpdateChannelAlias(request, response)
                }

                // 老接口只返裸文本（旧 Vue 面板在用，不能改），统计与空表判断单开一路
                server.getGuarded("/api/channel-alias/status") { _, response ->
                    handleChannelAliasStatus(response)
                }

                server.getGuarded("/api/channel-alias/builtin") { _, response ->
                    handleChannelAliasBuiltin(response)
                }

                server.getGuarded("/api/configs") { _, response ->
                    handleConfigsGet(response)
                }

                server.postGuarded("/api/configs") { request, response ->
                    handleConfigsPush(request, response, context)
                }

                // 热更地址不参与 Configs 的云同步，单独落 SharedPreferences。
                // 用查询串而不是 JSON body：这台设备上的 AsyncHttpServer 解析非空 JSON body 会断连接。
                server.postGuarded("/api/node-update") { request, response ->
                    runCatching {
                        val url = runCatching { request.query.getString("url") }.getOrNull().orEmpty()
                        val sha = runCatching { request.query.getString("sha256") }.getOrNull().orEmpty()
                        SP.putString("NODE_UPDATE_URL", url.trim())
                        SP.putString("NODE_UPDATE_SHA256", sha.trim())
                    }.onSuccess {
                        responseSuccess(response)
                    }.onFailure {
                        wrapResponse(response).apply {
                            code(500)
                            setContentType("application/json; charset=utf-8")
                            send(
                                JSONObject()
                                    .put("ok", false)
                                    .put("error", it.message ?: "保存失败")
                                    .toString(),
                            )
                        }
                    }
                }

                // ---------------- 聚合引擎（服务端源码由用户导入，APK 内不含源码）
                server.getGuarded("/api/node-engine/status") { _, response ->
                    val status = NodeEngine.status(context)
                    wrapResponse(response).apply {
                        setContentType("application/json; charset=utf-8")
                        send(
                            JSONObject()
                                .put("installed", status.installed)
                                .put("version", status.version)
                                .put("source", status.source)
                                .put("importedAt", status.importedAt)
                                .put("compatibleVersion", NodeEngine.compatibleVersion)
                                .put("matchesCompatible", status.matchesCompatible)
                                .toString(),
                        )
                    }
                }

                server.postGuarded("/api/node-engine/import") { request, response ->
                    handleNodeEngineUpload(request, response, context)
                }

                server.postGuarded("/api/node-engine/import-url") { request, response ->
                    runCatching {
                        val url = runCatching { request.query.getString("url") }.getOrNull().orEmpty()
                        val sha = runCatching { request.query.getString("sha256") }.getOrNull().orEmpty()
                        val status = installEngineFromUrl(context, url, sha)
                        JSONObject()
                            .put("code", 0)
                            .put("version", status.version)
                            .put("compatibleVersion", NodeEngine.compatibleVersion)
                            .put("matchesCompatible", status.matchesCompatible)
                    }.onSuccess {
                        responseJson(response, it)
                    }.onFailure {
                        responseJsonError(response, it.message ?: "导入失败")
                    }
                }

                server.postGuarded("/api/node-engine/remove") { _, response ->
                    runCatching {
                        NodeServerService.stop(context)
                        Thread.sleep(1200)
                        NodeEngine.remove(context)
                        NodeIntegration.onSourcesChanged()
                    }.onSuccess {
                        responseSuccess(response)
                    }.onFailure {
                        responseJsonError(response, it.message ?: "移除失败")
                    }
                }

                // 点播出站代理单独走查询串（与 node-update 同理，避免 JSON body 断连）
                server.postGuarded("/api/vod-proxy") { request, response ->
                    runCatching {
                        val url = runCatching { request.query.getString("url") }.getOrNull().orEmpty()
                        Configs.vodProxyUrl = url.trim()
                    }.onSuccess {
                        responseSuccess(response)
                    }.onFailure {
                        wrapResponse(response).apply {
                            code(500)
                            setContentType("application/json; charset=utf-8")
                            send(
                                JSONObject()
                                    .put("ok", false)
                                    .put("error", it.message ?: "保存失败")
                                    .toString(),
                            )
                        }
                    }
                }

                // 免密钥开关不在 ConfigsData 里（刻意不进云同步），网页要能单独读写它
                server.getGuarded("/api/admin-guard") { _, response ->
                    handleAdminGuardGet(response)
                }

                server.postGuarded("/api/admin-guard") { request, response ->
                    handleAdminGuardPush(request, response)
                }

                // 主题：内置主题表（带 base64 缩略图）与当前选中的那一个
                server.getGuarded("/api/themes") { _, response ->
                    handleGetThemes(response, context)
                }

                // 恢复默认主题：Partial 的 fromPartial 只认非空值，清空得单独开一路
                server.postGuarded("/api/theme") { request, response ->
                    handleThemePush(request, response)
                }

                // 网页改完设置要有办法让改动落地：重启进程最干净（Compose 里的状态不会自己刷新）
                server.postGuarded("/api/app/restart") { _, response ->
                    handleAppRestart(response, context)
                }

                server.postGuarded("/api/upload/apk") { request, response ->
                    handleUploadApk(request, response, context)
                }

                server.getGuarded("/api/cloud-sync/data") { _, response ->
                    handleCloudSyncDataGet(response)
                }

                server.postGuarded("/api/cloud-sync/data") { request, response ->
                    handleCloudSyncDataPost(request, response)
                }

                server.getGuarded("/api/about") { _, response ->
                    handleAboutGet(response)
                }

                server.getGuarded("/api/logs") { _, response ->
                    handleLogsGet(response)
                }

                server.getGuarded("/api/file/content") { request, response ->
                    handleFileContentGet(request, response)
                }

                server.postGuarded("/api/file/content") { request, response ->
                    handleFileContentPost(request, response)
                }

                server.postGuarded("/api/file/content-with-dir") { request, response ->
                    handleFileContentWithDirPost(request, response)
                }

                server.postGuarded("/api/upload/allinone") { request, response ->
                    handleUploadAllInOne(request, response)
                }

                // ---------------- 远程调试（需令牌 + 设置页开关双门槛） ----------------
                server.getGuarded("/api/debug/status") { _, response ->
                    sendDebugJson(response, "{\"enabled\":${RemoteDebug.isEnabled(context)}}")
                }
                server.getGuarded("/api/debug/logcat") { request, response ->
                    if (!debugAllowed(response, context)) return@getGuarded
                    val lines = request.query.getString("lines")?.toIntOrNull()?.coerceIn(1, 5000) ?: 500
                    val result = RemoteDebug.logcat(lines)
                    sendDebugJson(response, result.toJson())
                }
                server.getGuarded("/api/debug/ui") { _, response ->
                    if (!debugAllowed(response, context)) return@getGuarded
                    val result = RemoteDebug.uiDump()
                    sendDebugJson(response, result.toJson())
                }
                server.postGuarded("/api/debug/keyevent") { request, response ->
                    if (!debugAllowed(response, context)) return@postGuarded
                    val code = request.query.getString("code")?.toIntOrNull()
                    if (code == null) {
                        sendDebugJson(response, RemoteDebug.Result(false, "missing code").toJson())
                    } else {
                        sendDebugJson(response, RemoteDebug.keyevent(code).toJson())
                    }
                }
                server.postGuarded("/api/debug/tap") { request, response ->
                    if (!debugAllowed(response, context)) return@postGuarded
                    val x = request.query.getString("x")?.toIntOrNull()
                    val y = request.query.getString("y")?.toIntOrNull()
                    if (x == null || y == null) {
                        sendDebugJson(response, RemoteDebug.Result(false, "missing x/y").toJson())
                    } else {
                        sendDebugJson(response, RemoteDebug.tap(x, y).toJson())
                    }
                }
                server.postGuarded("/api/debug/swipe") { request, response ->
                    if (!debugAllowed(response, context)) return@postGuarded
                    val q = request.query
                    val x1 = q.getString("x1")?.toIntOrNull()
                    val y1 = q.getString("y1")?.toIntOrNull()
                    val x2 = q.getString("x2")?.toIntOrNull()
                    val y2 = q.getString("y2")?.toIntOrNull()
                    val dur = q.getString("dur")?.toIntOrNull() ?: 300
                    if (listOf(x1, y1, x2, y2).any { it == null }) {
                        sendDebugJson(response, RemoteDebug.Result(false, "missing coords").toJson())
                    } else {
                        sendDebugJson(response, RemoteDebug.swipe(x1!!, y1!!, x2!!, y2!!, dur).toJson())
                    }
                }

                log.i("设置服务已启动: $serverUrl")
            } catch (ex: Exception) {
                log.e("设置服务启动失败: ${ex.message}", ex)
                launch(Dispatchers.Main) {
                    Snackbar.show("设置服务启动失败", type = SnackbarType.ERROR)
                }
            }
        }
    }

    // ------------------------------------------------------------------ 鉴权

    /**
     * 带鉴权的 GET。令牌不对直接 401，不再往下走。
     *
     * 所有 API 接口都必须走这条路 —— 将来加接口时别直接写 `server.get("/api/...")`，
     * 否则又回到「同网段谁都能调」的状态。注意 Kotlin 的块注释支持嵌套，
     * 注释里别出现未转义的斜杠星号，会把后面的代码一起吞掉。
     */
    private fun AsyncHttpServer.getGuarded(
        path: String,
        handler: (AsyncHttpServerRequest, AsyncHttpServerResponse) -> Unit,
    ) {
        get(path) { request, response ->
            if (requireToken(request, response)) handler(request, response)
        }
    }

    private fun AsyncHttpServer.postGuarded(
        path: String,
        handler: (AsyncHttpServerRequest, AsyncHttpServerResponse) -> Unit,
    ) {
        post(path) { request, response ->
            if (requireToken(request, response)) handler(request, response)
        }
    }

    private fun queryToken(request: AsyncHttpServerRequest): String? =
        runCatching { request.query.getString(TOKEN_QUERY) }.getOrNull()

    private fun headerToken(request: AsyncHttpServerRequest): String? =
        runCatching { request.headers[TOKEN_HEADER] }.getOrNull()

    private fun cookieToken(request: AsyncHttpServerRequest): String? =
        runCatching {
            request.headers["Cookie"]
                ?.split(';')
                ?.asSequence()
                ?.map { it.trim() }
                ?.firstOrNull { it.startsWith("$TOKEN_COOKIE=") }
                ?.substringAfter('=')
                ?.trim()
        }.getOrNull()

    /** API 判据：请求头 / 查询串 / Cookie，三选一命中即可 */
    private fun requireToken(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ): Boolean {
        // 设置里关掉「管理页需要密钥」后整站免令牌（仅调试用，见 Configs.httpTokenRequired）
        if (!Configs.httpTokenRequired) return true

        val granted = AccessToken.matches(headerToken(request)) ||
            AccessToken.matches(queryToken(request)) ||
            AccessToken.matches(cookieToken(request))

        if (!granted) {
            wrapResponse(response).apply {
                code(401)
                setContentType("application/json")
                send("{\"code\":401,\"message\":\"invalid token\"}")
            }
        }

        return granted
    }

    // ------------------------------------------------------------------ 远程调试

    /** 调试接口双门槛：令牌已由 getGuarded/postGuarded 校验，这里再查本地开关 */
    private fun debugAllowed(
        response: AsyncHttpServerResponse,
        context: Context,
    ): Boolean {
        if (RemoteDebug.isEnabled(context)) return true
        wrapResponse(response).apply {
            code(403)
            setContentType("application/json")
            send("{\"code\":403,\"message\":\"remote debug disabled\"}")
        }
        return false
    }

    private fun sendDebugJson(response: AsyncHttpServerResponse, json: String) {
        wrapResponse(response).apply {
            setContentType("application/json; charset=utf-8")
            send(json)
        }
    }

    /** RemoteDebug.Result 转 JSON，手工转义避免序列化器生成问题 */
    private fun RemoteDebug.Result.toJson(): String {
        val escaped = output.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", "\\n").replace("\r", "")
        return "{\"ok\":$ok,\"output\":\"$escaped\"}"
    }

    /**
     * 页面入口判据。带 `?t=xxx` 首次打开时把它换成 Cookie 再放行，
     * 之后同源的子资源与 fetch 都能自动带上，不用每次拼 token。
     */
    private fun gatePage(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ): Boolean {
        // 免密钥模式：页面直接放行，也不再发 Cookie
        if (!Configs.httpTokenRequired) return true

        if (AccessToken.matches(queryToken(request))) {
            wrapResponse(response).apply {
                headers.set(
                    "Set-Cookie",
                    "$TOKEN_COOKIE=${AccessToken.value}; Path=/; Max-Age=31536000; SameSite=Lax",
                )
            }
            return true
        }

        if (AccessToken.matches(cookieToken(request))) return true

        wrapResponse(response).apply {
            code(401)
            setContentType("text/html; charset=utf-8")
            send(UNAUTHORIZED_PAGE)
        }
        return false
    }

    // ------------------------------------------------------------------ 路径白名单

    /**
     * 把外部传进来的路径收敛到 App 私有目录内。
     *
     * 原来 `/api/file/content` 是 `File(path)` 直接读写 —— 传什么读什么、传什么写什么，
     * 等于给了同网段一份「本进程权限内的任意文件读写」。这里用 canonicalPath 比较，
     * `..`、软链接、`/data/data/xxx/../xxx` 之类都会被解回真实路径后再判。
     */
    private fun safeTarget(raw: String?): File? {
        if (raw.isNullOrBlank()) return null

        val canonical = runCatching { File(raw).canonicalFile }.getOrNull() ?: return null
        val roots = runCatching { listOf(Globals.fileDir, Globals.cacheDir) }
            .getOrDefault(emptyList())

        val within = roots.any { root ->
            val rootPath = runCatching { root.canonicalPath }.getOrNull() ?: return@any false
            canonical.path == rootPath || canonical.path.startsWith(rootPath + File.separator)
        }

        return canonical.takeIf { within }
    }

    private fun wrapResponse(response: AsyncHttpServerResponse) = response.apply {
        headers.set("Access-Control-Allow-Methods", "POST, GET, DELETE, PUT, OPTIONS")
        headers.set("Access-Control-Allow-Origin", "*")
        headers.set("Access-Control-Allow-Headers", "Origin, Content-Type, X-Auth-Token")
        // 管理台是单文件 + 频繁读配置：绝不能让浏览器留缓存，否则升级完 App 还在跑旧面板
        headers.set("Cache-Control", "no-store, no-cache, must-revalidate, max-age=0")
        headers.set("Pragma", "no-cache")
        headers.set("Expires", "0")
    }

    private fun responseSuccess(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            setContentType("application/json")
            send("{\"code\": 0}")
        }
    }

    private fun handleRawResource(
        response: AsyncHttpServerResponse,
        context: Context,
        contentType: String,
        id: Int,
    ) {
        wrapResponse(response).apply {
            setContentType(contentType)
            send(context.resources.openRawResource(id).readBytes().decodeToString())
        }
    }

    private fun handleAssets(
        response: AsyncHttpServerResponse,
        context: Context,
        contentType: String,
        filename: String,
    ) {
        wrapResponse(response).apply {
            setContentType(contentType)
            send(context.assets.open(filename).reader().readText())
        }
    }

    private fun handleGetInfo(response: AsyncHttpServerResponse, context: Context) {
        // 管理台首页要显示「版本 / 设备 / 免密钥状态」，这些取本机即可，不必再开接口
        val pkgInfo = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        val versionName = pkgInfo?.versionName ?: ""
        val versionCode = if (android.os.Build.VERSION.SDK_INT >= 28) {
            pkgInfo?.longVersionCode ?: 0L
        } else {
            @Suppress("DEPRECATION")
            pkgInfo?.versionCode?.toLong() ?: 0L
        }

        wrapResponse(response).apply {
            setContentType("application/json")
            send(
                Globals.json.encodeToString(
                    AppInfo(
                        appTitle = Constants.APP_TITLE,
                        appRepo = Configs.appRepoUrl,
                        logHistory = Logger.history,
                        appVersion = versionName,
                        appVersionCode = versionCode,
                        deviceModel = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim(),
                        androidVersion = "Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})",
                        tokenRequired = Configs.httpTokenRequired,
                        remoteDebugEnabled = RemoteDebug.isEnabled(context),
                    )
                )
            )
        }
    }

    private fun handleIptvSourcePush(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val name = body.get("name").toString()
        val type = body.get("type").toString()
        val url = body.get("url").toString()
        val filePath = body.get("filePath").toString()
        val content = body.get("content").toString()

        var newIptvSource: IptvSource? = null

        when (type) {
            "url" -> {
                newIptvSource = IptvSource(name, url)
            }

            "file" -> {
                newIptvSource = IptvSource(name, filePath, true)
            }

            "content" -> {
                val file =
                    File(Globals.fileDir, "iptv_source_local_${System.currentTimeMillis()}.txt")
                file.writeText(content)
                newIptvSource = IptvSource(name, file.path, true)
            }
        }

        newIptvSource?.let {
            Configs.iptvSourceList = IptvSourceList(Configs.iptvSourceList + it)
            Configs.iptvSourceCurrent = it
            NodeIntegration.onSourcesChanged()
        }

        responseSuccess(response)
    }

    private fun handleEpgSourcePush(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val name = body.get("name").toString()
        val url = body.get("url").toString()

        EpgSource(name, url).let {
            Configs.epgSourceList = EpgSourceList(Configs.epgSourceList + it)
            Configs.epgSourceCurrent = it
        }

        responseSuccess(response)
    }

    private fun handleVodSourceList(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            setContentType("application/json")
            send(
                JSONObject().apply {
                    put("current", Configs.vodSourceCurrent.url)
                    put("list", JSONArray().apply {
                        Configs.vodSourceList.forEach { source ->
                            put(
                                JSONObject().apply {
                                    put("name", source.name)
                                    put("url", source.url)
                                    put("isLocal", source.isLocal)
                                    put("current", source.url == Configs.vodSourceCurrent.url)
                                }
                            )
                        }
                    })
                }.toString()
            )
        }
    }

    private fun handleVodSourcePush(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val name = body.optString("name").ifBlank { "TVBox 点播源" }
        val type = body.optString("type", "url")
        val url = body.optString("url")
        val content = body.optString("content")

        val source = when {
            type == "content" && content.isNotBlank() -> {
                val file =
                    File(Globals.fileDir, "vod_source_local_${System.currentTimeMillis()}.json")
                file.writeText(content)
                VodSource(name = name, url = file.path, isLocal = true)
            }

            url.isNotBlank() -> VodSource(name = name, url = url)

            else -> null
        }

        source?.let {
            val list = Configs.vodSourceList.filterNot { old -> old.url == it.url }
            Configs.vodSourceList = VodSourceList(list + it)
            Configs.vodSourceCurrent = it
            // 配置可能换了采集站，清掉旧缓存下次必然重拉
            runCatching { TvBoxVodRepository.clearCache() }
            runCatching { VodPlaybackResolver.clearCache() }
        }

        responseSuccess(response)

        // 异步解析配置里的 lives 并并入直播源，避免拉配置慢拖住推送接口
        source?.let { vodSource ->
            Thread {
                runBlocking {
                    runCatching { importLivesFromVodSource(vodSource) }
                        .onFailure { log.e("解析 TVBox 直播源失败：${vodSource.name}", it) }
                }
            }.start()
        }
    }

    /** 把 TVBox 配置的 lives 条目加入直播源列表（跳过已存在的同地址；内联频道写成本地 M3U 文件） */
    private suspend fun importLivesFromVodSource(source: VodSource): Int {
        val lives = TvBoxVodRepository.loadLives(source)
        if (lives.isEmpty()) return 0

        val nextList = Configs.iptvSourceList.toMutableList()
        var added = 0
        lives.forEach { live ->
            val url = if (live.isLocal) {
                val content = live.content.orEmpty()
                if (content.isBlank()) return@forEach
                val file = File(
                    Globals.fileDir,
                    "vod_live_local_${content.hashCode().toUInt().toString(16)}.m3u",
                )
                runCatching { file.writeText(content) }.getOrNull() ?: return@forEach
                file.path
            } else {
                live.url
            }
            if (url.isBlank()) return@forEach
            if (nextList.none { it.url == url }) {
                nextList += IptvSource(
                    name = live.name.ifBlank { "${source.name.ifBlank { "TVBox" }}·直播" },
                    url = url,
                    isLocal = live.isLocal,
                )
                added++
            }
        }
        if (added > 0) {
            Configs.iptvSourceList = IptvSourceList(nextList)
            runCatching { NodeIntegration.onSourcesChanged() }
            log.i("从点播源「${source.name}」解析并加入 $added 个直播源")
        }
        return added
    }

    private fun handleVodSourceSetCurrent(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val url = body.optString("url")
        Configs.vodSourceList.firstOrNull { it.url == url }?.let {
            Configs.vodSourceCurrent = it
            runCatching { VodPlaybackResolver.clearCache() }
        }
        responseSuccess(response)
    }

    private fun handleVodSourceDelete(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val url = body.optString("url")
        val removed = Configs.vodSourceList.firstOrNull { it.url == url }
        Configs.vodSourceList = VodSourceList(Configs.vodSourceList.filterNot { it.url == url })

        if (removed != null && Configs.vodSourceCurrent.url == url) {
            Configs.vodSourceCurrent = Configs.vodSourceList.firstOrNull() ?: VodSource()
        }
        runCatching { VodPlaybackResolver.clearCache() }
        responseSuccess(response)
    }

    private fun handleGetChannelAlias(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            send(runCatching { ChannelAlias.aliasFile.readText() }.getOrElse { "" })
        }
    }

    private fun handleUpdateChannelAlias(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val alias = request.getBody<StringBody>().get()

        // 空内容 = 清空自定义表，直接删文件，回到「只用内置表」的状态
        if (alias.isBlank()) {
            runCatching { ChannelAlias.aliasFile.delete() }
        } else {
            ChannelAlias.aliasFile.writeText(alias)
        }
        runBlocking {
            // 不 refresh 的话内存里还是旧的映射，必须刷新才生效
            ChannelAlias.refresh()
            IptvRepository.clearAllCache()
            EpgRepository.clearAllCache()
        }

        responseSuccess(response)
    }

    /** 内置表与自定义表的规模统计：设置页只统计自定义表，容易让人以为别名丢了 */
    private fun handleChannelAliasStatus(response: AsyncHttpServerResponse) {
        val customText = runCatching { ChannelAlias.aliasFile.readText() }.getOrElse { "" }
        val custom = runCatching {
            Globals.json.decodeFromString<Map<String, List<String>>>(customText)
        }.getOrElse { emptyMap() }
        val builtin = ChannelAlias.builtinAlias

        // __suffix 是后缀清理表，不是频道，单独计数
        fun channelCount(map: Map<String, List<String>>) = map.count { it.key != "__suffix" }
        fun aliasCount(map: Map<String, List<String>>) =
            map.filterKeys { it != "__suffix" }.values.sumOf { it.size }

        wrapResponse(response).apply {
            setContentType("application/json")
            send(
                JSONObject().apply {
                    put("customText", customText)
                    put("hasCustomFile", ChannelAlias.aliasFile.exists())
                    put("customChannels", channelCount(custom))
                    put("customAliases", aliasCount(custom))
                    put("builtinChannels", channelCount(builtin))
                    put("builtinAliases", aliasCount(builtin))
                    put("customSuffixes", (custom["__suffix"] ?: emptyList()).size)
                    put("builtinSuffixes", (builtin["__suffix"] ?: emptyList()).size)
                }.toString()
            )
        }
    }

    private fun handleChannelAliasBuiltin(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            send(ChannelAlias.builtinJsonText())
        }
    }

    private fun handleConfigsGet(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            setContentType("application/json")
            val json = JSONObject(Globals.json.encodeToString(Configs.toPartial()))
            json.put("nodeUpdateUrl", SP.getString("NODE_UPDATE_URL", ""))
            json.put("nodeUpdateSha256", SP.getString("NODE_UPDATE_SHA256", ""))
            json.put("vodProxyUrl", Configs.vodProxyUrl)
            send(json.toString())
        }
    }

    private fun handleConfigsPush(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
        context: Context,
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val payload = JSONObject(body.toString())
        if (payload.has("nodeUpdateUrl")) {
            SP.putString("NODE_UPDATE_URL", payload.optString("nodeUpdateUrl").trim())
            payload.remove("nodeUpdateUrl")
        }
        if (payload.has("nodeUpdateSha256")) {
            SP.putString("NODE_UPDATE_SHA256", payload.optString("nodeUpdateSha256").trim())
            payload.remove("nodeUpdateSha256")
        }
        if (payload.has("vodProxyUrl")) {
            Configs.vodProxyUrl = payload.optString("vodProxyUrl").trim()
            payload.remove("vodProxyUrl")
        }
        val configs = Globals.json.decodeFromString<Configs.Partial>(payload.toString())
        Configs.fromPartial(configs)

        // 这两项不是「存下来就完事」：兼容模式要重排订阅地址，代理要落到聚合服务的配置文件里
        runCatching { NodeIntegration.applyCompatMode(Configs.subscriptionCompatMode) }
        runCatching { NodeIntegration.applyProxy(context) }

        responseSuccess(response)
    }

    private fun handleAdminGuardGet(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            setContentType("application/json")
            send(
                JSONObject().apply {
                    put("tokenRequired", Configs.httpTokenRequired)
                    // 令牌本身也给出来：免密钥模式下用户换设备不用再回电视上看
                    put("token", AccessToken.value)
                }.toString()
            )
        }
    }

    private fun handleAdminGuardPush(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        if (body.has("tokenRequired")) {
            Configs.httpTokenRequired = body.optBoolean("tokenRequired", true)
            log.i("管理页免密开关：${Configs.httpTokenRequired}")
        }
        responseSuccess(response)
    }

    /**
     * 重启应用进程。
     *
     * 网页上改的设置是直接写 SharedPreferences 的，Compose 里已经读进 state 的值不会自己刷新，
     * 与其逐个做「热生效」不如给一个明确的重启按钮。先发响应，再用闹钟在进程退出后把
     * 启动 Activity 拉起来（不能只 kill 进程，否则就停在桌面了）。
     */
    private fun handleGetThemes(
        response: AsyncHttpServerResponse,
        context: Context,
    ) {
        val raw = runCatching {
            context.resources.openRawResource(R.raw.app_themes).bufferedReader().use { it.readText() }
        }.getOrElse {
            log.e("读取内置主题失败", it)
            "[]"
        }

        wrapResponse(response).apply {
            setContentType("application/json")
            send(
                JSONObject().apply {
                    put("groups", runCatching { JSONArray(raw) }.getOrElse { JSONArray("[]") })
                    put(
                        "current",
                        Configs.themeAppCurrent?.let {
                            runCatching { JSONObject(Globals.json.encodeToString(it)) }.getOrNull()
                        } ?: JSONObject.NULL
                    )
                }.toString()
            )
        }
    }

    private fun handleThemePush(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        if (body.optBoolean("reset", false)) {
            Configs.themeAppCurrent = null
            log.i("主题：恢复默认")
        } else {
            runCatching {
                Configs.themeAppCurrent =
                    Globals.json.decodeFromString<AppThemeDef>(body.toString())
            }.onFailure { log.e("写入主题失败", it) }
        }
        responseSuccess(response)
    }

    private fun handleAppRestart(
        response: AsyncHttpServerResponse,
        context: Context,
    ) {
        responseSuccess(response)
        runCatching {
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                val alarm =
                    context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
                val pending = android.app.PendingIntent.getActivity(
                    context,
                    0x5157,
                    launch,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                        android.app.PendingIntent.FLAG_IMMUTABLE
                )
                alarm.setExactAndAllowWhileIdle(
                    android.app.AlarmManager.RTC,
                    System.currentTimeMillis() + 900,
                    pending
                )
            }
        }.onFailure { log.e("重启应用失败", it) }

        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            android.os.Process.killProcess(android.os.Process.myPid())
        }, 400)
    }

    private fun handleUploadApk(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
        context: Context,
    ) {
        val body = request.getBody<MultipartFormDataBody>()

        val os = uploadedApkFile.outputStream()
        val contentLength = request.headers["Content-Length"]?.toLong() ?: 1
        var hasReceived = 0L

        body.setMultipartCallback { part ->
            if (part.isFile) {
                body.setDataCallback { _, bb ->
                    val byteArray = bb.allByteArray
                    hasReceived += byteArray.size
                    Snackbar.show(
                        "正在接收文件: ${(hasReceived * 100f / contentLength).toInt()}%",
                        leadingLoading = true,
                        id = "uploading_apk",
                    )
                    os.write(byteArray)
                }
            }
        }

        body.setEndCallback {
            Snackbar.show("正在准备安装，请稍后...", leadingLoading = true, duration = 10_000)
            body.dataEmitter.close()
            os.flush()
            os.close()
            ApkInstaller.installApk(context, uploadedApkFile.path)
        }

        responseSuccess(response)
    }

    /** 管理台上传引擎源码 zip（multipart 文件字段），收完即异步安装 */
    private fun handleNodeEngineUpload(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
        context: Context,
    ) {
        val body = request.getBody<MultipartFormDataBody>()
        val target = File(context.cacheDir, "node-engine-upload.zip")

        runCatching { target.delete() }
        val os = target.outputStream()

        body.setMultipartCallback { part ->
            if (part.isFile) {
                body.setDataCallback { _, bb ->
                    runCatching { os.write(bb.allByteArray) }
                }
            }
        }

        body.setEndCallback {
            runCatching {
                body.dataEmitter.close()
                os.flush()
                os.close()
            }
            responseSuccess(response)
            Thread {
                runCatching {
                    NodeServerService.stop(context)
                    Thread.sleep(1200)
                    val status = NodeEngine.importZip(context, target, "本地上传")
                    NodeIntegration.onSourcesChanged()
                    Snackbar.show("聚合引擎已导入：v${status.version}")
                }.onFailure {
                    Snackbar.show(
                        "聚合引擎导入失败：${it.message}",
                        type = SnackbarType.ERROR,
                    )
                }
                runCatching { target.delete() }
            }.start()
        }
    }

    /** 按地址导入（仓库地址会自动转 archive zip） */
    private fun installEngineFromUrl(
        context: Context,
        url: String,
        sha256: String,
    ): NodeEngine.Status {
        require(url.isNotBlank()) { "缺少 url" }
        NodeServerService.stop(context)
        Thread.sleep(1200)
        val status = NodeEngine.importUrl(context, url, sha256)
        NodeIntegration.onSourcesChanged()
        return status
    }

    private fun responseJson(response: AsyncHttpServerResponse, json: JSONObject) {
        wrapResponse(response).apply {
            setContentType("application/json; charset=utf-8")
            send(json.toString())
        }
    }

    private fun responseJsonError(response: AsyncHttpServerResponse, message: String) {
        wrapResponse(response).apply {
            code(500)
            setContentType("application/json; charset=utf-8")
            send(JSONObject().put("ok", false).put("error", message).toString())
        }
    }

    private fun handleUploadAllInOne(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = request.getBody<MultipartFormDataBody>()

        val contentLength = request.headers["Content-Length"]?.toLong() ?: 1
        var hasReceived = 0L

        val allinoneFile = File(Globals.fileDir, "uploads/allinone").apply { parentFile?.mkdirs() }

        body.setMultipartCallback { part ->
            if (part.isFile) {
                with(allinoneFile.outputStream()) {

                    body.setDataCallback { _, bb ->
                        val byteArray = bb.allByteArray
                        hasReceived += byteArray.size
                        Snackbar.show(
                            "正在接收文件: ${(hasReceived * 100f / contentLength).toInt()}%",
                            leadingLoading = true,
                            id = "uploading_file",
                        )
                        write(byteArray)
                    }
                }
            }
        }

        body.setEndCallback {
            body.dataEmitter.close()
            Configs.feiyangAllInOneFilePath = allinoneFile.absolutePath
            Snackbar.show("文件接收完成", id = "uploading_file")
        }

        responseSuccess(response)
    }

    private fun handleCloudSyncDataGet(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            setContentType("application/json")
            send(Globals.json.encodeToString(runBlocking { CloudSync.getData() }))
        }
    }

    private fun handleCloudSyncDataPost(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val data = Globals.json.decodeFromString<CloudSyncData>(body.toString())
        runBlocking { data.apply() }

        responseSuccess(response)
    }

    private fun handleAboutGet(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            setContentType("application/json")
            send(
                Globals.json.encodeToString(
                    AppAbout(
                        applicationId = BuildConfig.APPLICATION_ID,
                        flavor = BuildConfig.FLAVOR,
                        buildType = BuildConfig.BUILD_TYPE,
                        versionCode = BuildConfig.VERSION_CODE,
                        versionName = BuildConfig.VERSION_NAME,
                        deviceName = Globals.deviceName,
                        deviceId = Globals.deviceId,
                    )
                )
            )
        }
    }

    private fun handleLogsGet(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            setContentType("application/json")
            send(Globals.json.encodeToString(Logger.history))
        }
    }

    private fun handleFileContentGet(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse
    ) {
        val file = safeTarget(request.query.getString("path"))?.takeIf { it.exists() } ?: run {
            return wrapResponse(response).code(404).send("Not found or not allowed")
        }

        wrapResponse(response).send(file.readText())
    }

    private fun handleFileContentPost(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val content = body.get("content").toString()

        val file = safeTarget(body.get("path").toString()) ?: run {
            return wrapResponse(response).code(403).send("Path not allowed")
        }

        if (!file.exists()) file.parentFile?.mkdirs()
        file.writeText(content)

        responseSuccess(response)
    }

    private fun handleFileContentWithDirPost(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val dir = body.get("dir").toString()
        val filename = body.get("filename").toString()
        val content = body.get("content").toString()

        // `filename` 拼进目录之前先确认它只是个文件名：`../../x` 会跑出私有目录
        if (filename.isBlank() || filename != File(filename).name) {
            return wrapResponse(response).code(400).send("Invalid filename")
        }

        val file = when (dir) {
            "cache" -> File(Globals.cacheDir, filename)
            "file" -> File(Globals.fileDir, filename)
            else -> return response.code(400).send("Invalid dir")
        }

        if (!file.exists()) file.parentFile?.mkdirs()
        file.writeText(content)

        wrapResponse(response).send(file.path)
    }

    private fun getLocalIpAddress(): String {
        val defaultIp = "127.0.0.1"

        try {
            val en = NetworkInterface.getNetworkInterfaces()
            while (en.hasMoreElements()) {
                val intf = en.nextElement()
                val enumIpAddr = intf.inetAddresses
                while (enumIpAddr.hasMoreElements()) {
                    val inetAddress = enumIpAddr.nextElement()
                    if (!inetAddress.isLoopbackAddress && inetAddress is Inet4Address) {
                        val ip = inetAddress.hostAddress ?: defaultIp
                        val isValid = when {
                            ip.startsWith("192.168.") -> true
                            ip.startsWith("10.") -> true
                            ip.startsWith("172.") -> {
                                val parts = ip.split(".")
                                val secondOctet = parts.getOrNull(1)?.toIntOrNull()
                                secondOctet in 16..31
                            }

                            else -> false
                        }

                        if (isValid)
                            return ip
                    }
                }
            }
            return defaultIp
        } catch (ex: SocketException) {
            log.e("IP Address: ${ex.message}", ex)
            return defaultIp
        }
    }

    /** 没带令牌时给人看的说明页，顺带给一个粘贴框（比在电视上抄整条地址省事） */
    private val UNAUTHORIZED_PAGE = """
<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>需要访问令牌</title>
<style>
:root{color-scheme:light dark}
body{margin:0;padding:32px 20px;font:15px/1.7 -apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,"PingFang SC","Microsoft YaHei",sans-serif;background:#f6f7f9;color:#1b1d21}
@media (prefers-color-scheme:dark){body{background:#15171a;color:#e8eaed}}
h1{font-size:18px;margin:0 0 10px}
p{opacity:.78;margin:0 0 16px}
ol{opacity:.78;padding-left:20px;margin:0 0 22px}
li{margin-bottom:6px}
input{width:100%;box-sizing:border-box;padding:12px;border:1px solid #c9cdd4;border-radius:8px;font:inherit;background:transparent;color:inherit}
button{width:100%;margin-top:12px;padding:13px;border:0;border-radius:10px;background:#00897b;color:#fff;font-size:16px;font-weight:600}
code{font-family:ui-monospace,Menlo,Consolas,monospace;font-size:13px}
#err{color:#c62828;margin-top:12px;min-height:20px}
</style>
</head>
<body>
<h1>需要访问令牌</h1>
<p>这个页面能改电视上的配置、读写私有文件，所以加了一道令牌。</p>
<ol>
<li>电视上打开「设置 › 应用 › 进阶设置」，那一行地址里 <code>?t=</code> 后面就是令牌；</li>
<li>或者直接扫「数据推送」页的二维码，整条地址已经带好了。</li>
</ol>
<form id="f">
<input id="t" placeholder="粘贴令牌（16 位小写字母与数字）" autocomplete="off" autocapitalize="off" spellcheck="false"/>
<button type="submit">进入</button>
</form>
<div id="err"></div>
<script>
document.getElementById('f').addEventListener('submit', function (e) {
  e.preventDefault();
  var v = document.getElementById('t').value.trim();
  if (!/^[0-9a-f]{16}$/.test(v)) {
    document.getElementById('err').textContent = '格式不对：应为 16 位十六进制';
    return;
  }
  location.href = location.pathname + '?t=' + encodeURIComponent(v);
});
</script>
</body>
</html>
    """.trimIndent()

    fun startService(context: Context) {
        runCatching {
            context.startService(Intent(context, HttpServerService::class.java))
        }.onFailure { it.printStackTrace() }
    }

    fun stopService(context: Context) {
        runCatching {
            context.stopService(Intent(context, HttpServerService::class.java))
        }.onFailure { it.printStackTrace() }
    }
}

@Serializable
private data class AppInfo(
    val appTitle: String,
    val appRepo: String,
    val logHistory: List<Logger.HistoryItem>,
    val appVersion: String,
    val appVersionCode: Long,
    val deviceModel: String,
    val androidVersion: String,
    val tokenRequired: Boolean,
    val remoteDebugEnabled: Boolean,
)

@Serializable
private data class AppAbout(
    val applicationId: String,
    val flavor: String,
    val buildType: String,
    val versionCode: Int,
    val versionName: String,
    val deviceName: String,
    val deviceId: String,
)




