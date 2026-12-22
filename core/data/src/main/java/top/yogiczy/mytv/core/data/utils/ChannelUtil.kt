package top.yogiczy.mytv.core.data.utils

import top.yogiczy.mytv.core.data.R
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.channel.ChannelLineList


object ChannelUtil {
    /** 随包内置的 WebViewTV 网页源（归一化键 → 网页 URL），合并后默认挂到对应频道 */
    private val builtinWebViewSources by lazy {
        runCatching {
            Globals.json.decodeFromString<Map<String, List<String>>>(
                Globals.resources.openRawResource(R.raw.webviewtv_hybrid_sources)
                    .bufferedReader().use { it.readText() }
            )
        }.getOrElse { emptyMap() }
    }

    private val defaultHybridWebViewUrl by lazy {
        mapOf(
            ChannelAlias.standardChannelName("cctv-1") to listOf(
                "https://tv.cctv.com/live/cctv1/",
                "https://yangshipin.cn/tv/home?pid=600001859",
            ),
            ChannelAlias.standardChannelName("cctv-2") to listOf(
                "https://tv.cctv.com/live/cctv2/",
                "https://yangshipin.cn/tv/home?pid=600001800",
            ),
            ChannelAlias.standardChannelName("cctv-3") to listOf(
                "https://tv.cctv.com/live/cctv3/",
            ),
            ChannelAlias.standardChannelName("cctv-4") to listOf(
                "https://tv.cctv.com/live/cctv4/",
                "https://yangshipin.cn/tv/home?pid=600001814",
            ),
            ChannelAlias.standardChannelName("cctv-5") to listOf(
                "https://tv.cctv.com/live/cctv5/",
                "https://yangshipin.cn/tv/home?pid=600001818",
            ),
            ChannelAlias.standardChannelName("cctv-5+") to listOf(
                "https://tv.cctv.com/live/cctv5plus/",
                "https://yangshipin.cn/tv/home?pid=600001817",
            ),
            ChannelAlias.standardChannelName("cctv6") to listOf(
                "https://tv.cctv.com/live/cctv6/",
            ),
            ChannelAlias.standardChannelName("cctv-7") to listOf(
                "https://tv.cctv.com/live/cctv7/",
                "https://yangshipin.cn/tv/home?pid=600004092",
            ),
            ChannelAlias.standardChannelName("cctv-8") to listOf(
                "https://tv.cctv.com/live/cctv8/",
            ),
            ChannelAlias.standardChannelName("cctv-9") to listOf(
                "https://tv.cctv.com/live/cctvjilu/",
                "https://yangshipin.cn/tv/home?pid=600004078",
            ),
            ChannelAlias.standardChannelName("cctv-10") to listOf(
                "https://tv.cctv.com/live/cctv10/",
                "https://yangshipin.cn/tv/home?pid=600001805",
            ),
            ChannelAlias.standardChannelName("cctv-11") to listOf(
                "https://tv.cctv.com/live/cctv11/",
                "https://yangshipin.cn/tv/home?pid=600001806",
            ),
            ChannelAlias.standardChannelName("cctv-12") to listOf(
                "https://tv.cctv.com/live/cctv12/",
                "https://yangshipin.cn/tv/home?pid=600001807",
            ),
            ChannelAlias.standardChannelName("cctv-13") to listOf(
                "https://tv.cctv.com/live/cctv13/",
                "https://yangshipin.cn/tv/home?pid=600001811",
            ),
            ChannelAlias.standardChannelName("cctv-14") to listOf(
                "https://tv.cctv.com/live/cctvchild/",
                "https://yangshipin.cn/tv/home?pid=600001809",
            ),
            ChannelAlias.standardChannelName("cctv-15") to listOf(
                "https://tv.cctv.com/live/cctv15/",
                "https://yangshipin.cn/tv/home?pid=600001815",
            ),
            ChannelAlias.standardChannelName("cctv-16") to listOf(
                "https://tv.cctv.com/live/cctv16/",
                "https://yangshipin.cn/tv/home?pid=600098637",
            ),
            ChannelAlias.standardChannelName("cctv-17") to listOf(
                "https://tv.cctv.com/live/cctv17/",
            ),
            ChannelAlias.standardChannelName("北京卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002309",
            ),
            ChannelAlias.standardChannelName("江苏卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002521",
            ),
            ChannelAlias.standardChannelName("上海卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002483",
            ),
            ChannelAlias.standardChannelName("浙江卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002520",
            ),
            ChannelAlias.standardChannelName("湖南卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002475",
            ),
            ChannelAlias.standardChannelName("湖北卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002508",
            ),
            ChannelAlias.standardChannelName("广东卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002485",
            ),
            ChannelAlias.standardChannelName("广西卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002509",
            ),
            ChannelAlias.standardChannelName("黑龙江卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002498",
            ),
            ChannelAlias.standardChannelName("海南卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002506",
            ),
            ChannelAlias.standardChannelName("重庆卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002531",
            ),
            ChannelAlias.standardChannelName("深圳卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002481",
            ),
            ChannelAlias.standardChannelName("四川卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002516",
            ),
            ChannelAlias.standardChannelName("河南卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002525",
            ),
            ChannelAlias.standardChannelName("福建卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002484",
            ),
            ChannelAlias.standardChannelName("贵州卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002490",
            ),
            ChannelAlias.standardChannelName("江西卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002503",
            ),
            ChannelAlias.standardChannelName("辽宁卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002505",
            ),
            ChannelAlias.standardChannelName("安徽卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002532",
            ),
            ChannelAlias.standardChannelName("河北卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002493",
            ),
            ChannelAlias.standardChannelName("山东卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600002513",
            ),
            ChannelAlias.standardChannelName("天津卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600152137",
            ),
            ChannelAlias.standardChannelName("吉林卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600190405",
            ),
            ChannelAlias.standardChannelName("陕西卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600190400",
            ),
            ChannelAlias.standardChannelName("甘肃卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600190408",
            ),
            ChannelAlias.standardChannelName("宁夏卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600190737",
            ),
            ChannelAlias.standardChannelName("内蒙古卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600190401",
            ),
            ChannelAlias.standardChannelName("云南卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600190402",
            ),
            ChannelAlias.standardChannelName("山西卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600190407",
            ),
            ChannelAlias.standardChannelName("青海卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600190406",
            ),
            ChannelAlias.standardChannelName("西藏卫视") to listOf(
                "https://yangshipin.cn/tv/home?pid=600190403",
            ),
        )
    }

    /** 原有央视频/央视网线路优先，再追加内置网页源，按 URL 去重 */
    private val hybridWebViewUrl by lazy {
        val keys = defaultHybridWebViewUrl.keys + builtinWebViewSources.keys
        keys.associateWith { key ->
            (defaultHybridWebViewUrl[key].orEmpty() + builtinWebViewSources[key].orEmpty()).distinct()
        }
    }

    /** 网页源信息条标签：识别台方域名，未知域名回退显示主机名 */
    private val webViewProviders by lazy {
        listOf(
            "tv.cctv.com" to "央视网",
            "yangshipin.cn" to "央视频",
            "cctvnews.cctv.com" to "央视新闻",
            "1905.com" to "1905电影网",
            "m.gdtv.cn" to "广东台",
            "static.hntv.tv" to "河南台",
            "hndyjyfw.gov.cn" to "河南广电",
            "sztv.com.cn" to "深圳台",
            "live.fjtv.net" to "福建台",
            "live.kankanews.com" to "看看新闻",
            "yntv.cn" to "云南台",
            "btzx.com.cn" to "兵团电视台",
            "nmtv.cn" to "内蒙古台",
            "btime.com" to "北京时间",
            "jlntv.cn" to "吉林台",
            "sctv.com" to "四川台",
            "ahtv.cn" to "安徽台",
            "v.iqilu.com" to "齐鲁网",
            "sxrtv.com" to "山西台",
            "gxtv.cn" to "广西台",
            "xjtvs.com.cn" to "新疆台",
            "live.jstv.com" to "江苏台",
            "jxntv.cn" to "江西台",
            "hebtv.com" to "河北台",
            "cztv.com" to "浙江台",
            "tc.hnntv.cn" to "海南台",
            "news.hbtv.com.cn" to "湖北台",
            "iptv345.com" to "IPTV345",
            "gstv.com.cn" to "甘肃台",
            "gzstv.com" to "贵州台",
            "xuexi.cn" to "学习强国",
            "sxtvs.com" to "陕西台",
            "qhbtv.com" to "青海台",
            "dbw.cn" to "东北网",
        )
    }

    fun getHybridWebViewLines(channelName: String): ChannelLineList {
        return ChannelLineList(hybridWebViewUrl[ChannelAlias.standardChannelName(channelName)]
            ?.map { ChannelLine(url = "webview://$it") }
            ?: emptyList())
    }

    fun getHybridWebViewUrlProvider(url: String): String {
        val host = runCatching {
            java.net.URI(url.removePrefix("webview://").substringBefore('$')).host.orEmpty()
        }.getOrElse { "" }.removePrefix("www.")
        return webViewProviders.firstOrNull { (domain, _) ->
            host == domain || host.endsWith(".$domain")
        }?.second ?: host.ifBlank { "未知" }
    }

    fun urlSupportPlayback(url: String): Boolean {
        return listOf("pltv", "tvod").any { url.contains(it, ignoreCase = true) }
    }

    fun urlToCanPlayback(url: String): String {
        return url.replace("pltv", "tvod", ignoreCase = true)
    }
}