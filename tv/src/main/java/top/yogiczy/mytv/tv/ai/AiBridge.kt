package top.yogiczy.mytv.tv.ai

import org.json.JSONObject

/**
 * AI Bridge 状态/动作注册表：UI 层注册实时状态与动作处理器，
 * HttpServer 暴露 /v1/state、/v1/ui/tree、/v1/actions（沿用 HttpServer 的令牌校验）。
 */
object AiBridge {
    @Volatile
    private var stateProvider: (() -> JSONObject)? = null

    @Volatile
    private var uiProvider: (() -> JSONObject)? = null

    @Volatile
    private var actionHandler: ((String, JSONObject) -> JSONObject)? = null

    fun register(
        state: () -> JSONObject,
        ui: () -> JSONObject,
        actions: (String, JSONObject) -> JSONObject,
    ) {
        stateProvider = state
        uiProvider = ui
        actionHandler = actions
    }

    fun unregister() {
        stateProvider = null
        uiProvider = null
        actionHandler = null
    }

    fun stateJson(): String =
        runCatching { stateProvider?.invoke()?.toString() ?: """{"ready":false}""" }
            .getOrElse { """{"ready":false,"error":"${it.message}"}""" }

    fun uiTreeJson(): String =
        runCatching { uiProvider?.invoke()?.toString() ?: """{"nodes":[]}""" }
            .getOrElse { """{"nodes":[],"error":"${it.message}"}""" }

    fun action(
        action: String,
        args: JSONObject,
    ): String {
        val handler = actionHandler
        val result =
            if (handler == null) {
                JSONObject().put("ok", false).put("error", "bridge not ready")
            } else {
                runCatching { handler(action, args) }
                    .getOrElse {
                        JSONObject().put("ok", false).put("error", it.message ?: "action failed")
                    }
            }
        return result.toString()
    }
}
