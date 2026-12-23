package top.yogiczy.mytv.tv.dlna

import android.content.Context
import android.net.wifi.WifiManager
import com.koushikdutta.async.AsyncServer
import com.koushikdutta.async.http.Headers
import com.koushikdutta.async.http.body.AsyncHttpRequestBody
import com.koushikdutta.async.http.body.StringBody
import com.koushikdutta.async.http.server.AsyncHttpServer
import com.koushikdutta.async.http.server.AsyncHttpServerRequest
import com.koushikdutta.async.http.server.AsyncHttpServerResponse
import top.yogiczy.mytv.core.data.utils.Logger
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.util.UUID

/**
 * 最小可用的 DLNA MediaRenderer（DMR）接收端。
 *
 * - SSDP：监听 1900，响应 M-SEARCH（MediaRenderer / upnp:rootdevice / ssdp:all / UUID），启动时发 NOTIFY alive。
 * - HTTP：在 8199 提供设备描述、SCPD、AVTransport / RenderingControl / ConnectionManager 控制。
 * - 收到 SetAVTransportURI 后写入 [DlnaCastState]，由投屏全屏页实际播放。
 *
 * 只做接收端，不实现完整事件订阅推送（SUBSCRIBE 返回 200 + SID 占位）。
 */
object DlnaRenderer {

    private const val HTTP_PORT = 8199
    private const val SSDP_ADDR = "239.255.255.250"
    private const val SSDP_PORT = 1900

    private const val SVC_AVT = "urn:schemas-upnp-org:service:AVTransport:1"
    private const val SVC_RCS = "urn:schemas-upnp-org:service:RenderingControl:1"
    private const val SVC_CMS = "urn:schemas-upnp-org:service:ConnectionManager:1"

    private const val SINK_PROTOCOLS =
        "http-get:*:video/mp4:*,http-get:*:video/x-matroska:*,http-get:*:video/mp2t:*," +
            "http-get:*:application/vnd.apple.mpegurl:*,http-get:*:application/x-mpegurl:*," +
            "http-get:*:application/vnd.ms-sstr+xml:*,http-get:*:audio/mpeg:*,http-get:*:audio/mp4:*," +
            // 部分手机端（如央视频/乐播）会先按 Sink 能力校验 URL，不认具体 MIME 时直接拒绝投屏；
            // 通配兜底，实际解码能力由播放器决定。
            "http-get:*:*:*,https-get:*:*:*"

    private val log = Logger.create("DlnaRenderer")

    @Volatile
    private var running = false

    private var httpServer: AsyncHttpServer? = null
    private var ssdpSocket: DatagramSocket? = null
    private var ssdpThread: Thread? = null
    private var notifyThread: Thread? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    private var deviceUuid = ""
    private var localIp = ""

    private val friendlyName = "MyTV 投屏"

    fun start(context: Context) {
        if (running) return
        running = true

        deviceUuid = runCatching {
            android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ANDROID_ID,
            )
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()

        localIp = localIpv4().orEmpty()
        if (localIp.isBlank()) {
            log.e("DLNA 未获取到局域网 IPv4，投屏可能不可用")
        }

        acquireMulticastLock(context)
        startHttp()
        startSsdp()
        log.i("DLNA MediaRenderer 已启动: http://$localIp:$HTTP_PORT/dd.xml")
    }

    fun stop() {
        running = false
        runCatching { ssdpThread?.interrupt() }
        runCatching { notifyThread?.interrupt() }
        runCatching { ssdpSocket?.close() }
        runCatching { httpServer?.stop() }
        runCatching { multicastLock?.release() }
        ssdpThread = null
        notifyThread = null
        ssdpSocket = null
        httpServer = null
        multicastLock = null
        log.i("DLNA MediaRenderer 已停止")
    }

    // ------------------------------------------------------------------ HTTP

    private fun startHttp() {
        runCatching {
            val server = DlnaHttpServer()
            server.get("/dd.xml") { _, response -> sendXml(response, deviceDescription()) }
            server.get("/scpd/(.*)") { request, response ->
                sendXml(response, scpd(request.path.substringAfterLast('/')))
            }
            server.get("/") { _, response ->
                response.setContentType("text/plain; charset=utf-8")
                response.send("MyTV DLNA MediaRenderer\nLOCATION: http://$localIp:$HTTP_PORT/dd.xml\n")
            }
            server.post("/control/(.*)") { request, response -> handleControl(request, response) }
            server.addAction("SUBSCRIBE", ".*") { _, response -> handleSubscribe(response) }
            server.addAction("NOTIFY", ".*") { _, response -> response.send("") }
            server.listen(AsyncServer.getDefault(), HTTP_PORT)
            httpServer = server
        }.onFailure { log.e("DLNA HTTP 服务启动失败", it) }
    }

    private fun handleControl(request: AsyncHttpServerRequest, response: AsyncHttpServerResponse) {
        val service = when {
            request.path.contains("RenderingControl", true) -> SVC_RCS
            request.path.contains("ConnectionManager", true) -> SVC_CMS
            else -> SVC_AVT
        }
        val body = runCatching { request.getBody<StringBody>().get() }.getOrNull() ?: ""
        val headerAction = runCatching { request.headers.get("SOAPACTION") }
            .getOrNull()?.trim('"', ' ')?.substringAfterLast('#')
        val action = headerAction?.takeIf { it.isNotBlank() } ?: extractAction(body)
        log.d("DLNA $action ($service)")

        val inner = when (service) {
            SVC_AVT -> avTransport(action, body)
            SVC_RCS -> renderingControl(action, body)
            else -> connectionManager(action)
        }
        if (inner == null) {
            sendXml(response, soapFault())
        } else {
            sendXml(response, soapResponse(action, service, inner))
        }
    }

    private fun handleSubscribe(response: AsyncHttpServerResponse) {
        runCatching {
            response.headers.set("SID", "uuid:${UUID.randomUUID()}")
            response.headers.set("TIMEOUT", "Second-1800")
        }
        response.setContentType("text/xml; charset=utf-8")
        response.send("")
    }

    private fun sendXml(response: AsyncHttpServerResponse, xml: String) {
        response.setContentType("text/xml; charset=utf-8")
        response.send(xml)
    }

    // -------------------------------------------------------------- UPnP SOAP

    private fun avTransport(action: String, body: String): String? = when (action) {
        "SetAVTransportURI" -> {
            val uri = tag(body, "CurrentURI").orEmpty()
            val meta = tag(body, "CurrentURIMetaData").orEmpty()
            val title = tag(meta, "dc:title") ?: tag(meta, "title") ?: ""
            if (uri.isNotBlank()) DlnaCastState.setUri(uri, title)
            emptyResponse()
        }

        "Play" -> {
            DlnaCastState.transport.value = "PLAYING"
            DlnaCastState.play()
            emptyResponse()
        }

        "Pause" -> {
            DlnaCastState.transport.value = "PAUSED"
            DlnaCastState.pause()
            emptyResponse()
        }

        "Stop" -> {
            DlnaCastState.stop()
            emptyResponse()
        }

        "Seek" -> {
            val target = tag(body, "Target").orEmpty()
            DlnaCastState.seekTo(parseTime(target))
            emptyResponse()
        }

        "GetTransportInfo" -> "<CurrentTransportState>${DlnaCastState.transport.value}" +
            "</CurrentTransportState><CurrentTransportStatus>OK</CurrentTransportStatus>" +
            "<CurrentSpeed>1</CurrentSpeed>"

        "GetPositionInfo" -> {
            val duration = DlnaCastState.durationMs.value
            val position = DlnaCastState.positionMs.value
            "<Track>1</Track><TrackDuration>${formatTime(duration)}</TrackDuration>" +
                "<TrackMetaData></TrackMetaData>" +
                "<TrackURI>${escape(DlnaCastState.activeUrl.value.orEmpty())}</TrackURI>" +
                "<RelTime>${formatTime(position)}</RelTime><AbsTime>${formatTime(position)}</AbsTime>" +
                "<RelCount>2147483647</RelCount><AbsCount>2147483647</AbsCount>"
        }

        "GetMediaInfo" -> "<NrTracks>1</NrTracks><MediaDuration>00:00:00</MediaDuration>" +
            "<CurrentURI>${escape(DlnaCastState.activeUrl.value.orEmpty())}</CurrentURI>" +
            "<CurrentURIMetaData></CurrentURIMetaData><NextURI></NextURI>" +
            "<NextURIMetaData></NextURIMetaData><PlayMedium>NETWORK</PlayMedium>" +
            "<RecordMedium>NOT_IMPLEMENTED</RecordMedium><WriteStatus>NOT_IMPLEMENTED</WriteStatus>"

        "GetTransportSettings" -> "<PlayMode>NORMAL</PlayMode>" +
            "<RecQualityMode>NOT_IMPLEMENTED</RecQualityMode>"

        "GetDeviceCapabilities" -> "<PlayMedia>NETWORK</PlayMedia>" +
            "<RecMedia>NOT_IMPLEMENTED</RecMedia>" +
            "<RecQualityModes>NOT_IMPLEMENTED</RecQualityModes>"

        "GetCurrentTransportActions" -> "<Actions>Play,Pause,Stop,Seek</Actions>"

        "Next", "Previous", "SetPlayMode", "SetNextAVTransportURI" -> emptyResponse()

        else -> null
    }

    private fun renderingControl(action: String, body: String): String? = when (action) {
        "GetVolume" -> "<CurrentVolume>${(DlnaCastState.volume.value * 100).toInt()}</CurrentVolume>"
        "SetVolume" -> {
            val v = tag(body, "DesiredVolume")?.toIntOrNull()
            if (v != null) DlnaCastState.setVolume(v / 100f)
            emptyResponse()
        }

        "GetMute" -> "<CurrentMute>${if (DlnaCastState.mute.value) 1 else 0}</CurrentMute>"
        "SetMute" -> {
            val m = tag(body, "DesiredMute")
            if (m != null) DlnaCastState.setMute(m == "1" || m.equals("true", true))
            emptyResponse()
        }

        "GetVolumeDB" -> "<CurrentVolume>0</CurrentVolume>"
        "SetVolumeDB" -> emptyResponse()
        "ListPresets" -> "<CurrentPresetNameList>FactoryDefaults</CurrentPresetNameList>"
        "SelectPreset" -> emptyResponse()
        "GetVolumeDBRange" -> "<MinValue>-32768</MinValue><MaxValue>32767</MaxValue>"
        else -> null
    }

    private fun connectionManager(action: String): String? = when (action) {
        "GetProtocolInfo" -> "<Source></Source><Sink>${escape(SINK_PROTOCOLS)}</Sink>"
        "GetCurrentConnectionIDs" -> "<ConnectionIDs>0</ConnectionIDs>"
        "GetCurrentConnectionInfo" -> "<RcsID>0</RcsID><AVTransportID>0</AVTransportID>" +
            "<ProtocolInfo></ProtocolInfo><PeerConnectionManager></PeerConnectionManager>" +
            "<PeerConnectionID>-1</PeerConnectionID><Direction>Input</Direction>" +
            "<Status>OK</Status>"

        "PrepareForConnection" -> "<ConnectionID>0</ConnectionID><AVTransportID>0</AVTransportID>" +
            "<RcsID>0</RcsID>"

        "ConnectionComplete" -> emptyResponse()
        else -> null
    }

    private fun soapResponse(action: String, service: String, inner: String): String =
        """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:${action}Response xmlns:u="$service">$inner</u:${action}Response></s:Body></s:Envelope>"""

    private fun soapFault(): String =
        """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><s:Fault><faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail><UPnPError xmlns="urn:schemas-upnp-org:control-1-0"><errorCode>401</errorCode><errorDescription>Invalid Action</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>"""

    private fun emptyResponse(): String = ""

    private fun extractAction(body: String): String {
        Regex("<u:([A-Za-z]+)").find(body)?.let { return it.groupValues[1] }
        Regex("<([A-Za-z]+)[ >]").findAll(body)
            .map { it.groupValues[1] }
            .firstOrNull { it != "Envelope" && it != "Body" }
            ?.let { return it }
        return ""
    }

    // ------------------------------------------------------------- descriptions

    private fun deviceDescription(): String =
        """<?xml version="1.0" encoding="utf-8"?>
<root xmlns="urn:schemas-upnp-org:device-1-0"><specVersion><major>1</major><minor>0</minor></specVersion><device><deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType><friendlyName>$friendlyName</friendlyName><manufacturer>MyTV</manufacturer><manufacturerURL>https://github.com/PlanetEditorX/mytv-node</manufacturerURL><modelDescription>MyTV DLNA MediaRenderer</modelDescription><modelName>MyTV Node</modelName><modelNumber>1.0</modelNumber><dlna:X_DLNADOC xmlns:dlna="urn:schemas-dlna-org:device-1-0">DMR-1.50</dlna:X_DLNADOC><UDN>uuid:$deviceUuid</UDN><serviceList><service><serviceType>$SVC_AVT</serviceType><serviceId>urn:upnp-org:serviceId:AVTransport</serviceId><SCPDURL>/scpd/AVTransport.xml</SCPDURL><controlURL>/control/AVTransport</controlURL><eventSubURL>/event/AVTransport</eventSubURL></service><service><serviceType>$SVC_RCS</serviceType><serviceId>urn:upnp-org:serviceId:RenderingControl</serviceId><SCPDURL>/scpd/RenderingControl.xml</SCPDURL><controlURL>/control/RenderingControl</controlURL><eventSubURL>/event/RenderingControl</eventSubURL></service><service><serviceType>$SVC_CMS</serviceType><serviceId>urn:upnp-org:serviceId:ConnectionManager</serviceId><SCPDURL>/scpd/ConnectionManager.xml</SCPDURL><controlURL>/control/ConnectionManager</controlURL><eventSubURL>/event/ConnectionManager</eventSubURL></service></serviceList></device></root>"""

    /**
     * 完整 SCPD：Cling 系的手机端（央视频、乐播等）按 SCPD 声明构建/校验 SOAP 参数，
     * 只给 <action><name> 不声明 argumentList 时，它们调用 SetAVTransportURI 会因
     * 找不到 CurrentURI/InstanceID 参数而失败——表现为能发现设备但投屏不上来。
     * 因此这里补齐 action 参数表与 serviceStateTable（含 relatedStateVariable 引用）。
     */
    private fun scpd(file: String): String {
        val (actions, states) = when {
            file.startsWith("AVTransport") -> avTransportScpd()
            file.startsWith("RenderingControl") -> renderingControlScpd()
            else -> connectionManagerScpd()
        }
        return """<?xml version="1.0" encoding="utf-8"?>
<scpd xmlns="urn:schemas-upnp-org:service-1-0"><specVersion><major>1</major><minor>0</minor></specVersion><actionList>$actions</actionList><serviceStateTable>$states</serviceStateTable></scpd>"""
    }

    private fun avTransportScpd(): Pair<String, String> {
        val actions = listOf(
            action(
                "SetAVTransportURI",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("CurrentURI", "in", "AVTransportURI"),
                arg("CurrentURIMetaData", "in", "AVTransportURIMetaData"),
            ),
            action(
                "SetNextAVTransportURI",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("NextURI", "in", "NextAVTransportURI"),
                arg("NextURIMetaData", "in", "NextAVTransportURIMetaData"),
            ),
            action(
                "GetMediaInfo",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("NrTracks", "out", "NumberOfTracks"),
                arg("MediaDuration", "out", "CurrentMediaDuration"),
                arg("CurrentURI", "out", "AVTransportURI"),
                arg("CurrentURIMetaData", "out", "AVTransportURIMetaData"),
                arg("NextURI", "out", "NextAVTransportURI"),
                arg("NextURIMetaData", "out", "NextAVTransportURIMetaData"),
                arg("PlayMedium", "out", "PlaybackStorageMedium"),
                arg("RecordMedium", "out", "RecordStorageMedium"),
                arg("WriteStatus", "out", "RecordMediumWriteStatus"),
            ),
            action(
                "GetTransportInfo",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("CurrentTransportState", "out", "TransportState"),
                arg("CurrentTransportStatus", "out", "TransportStatus"),
                arg("CurrentSpeed", "out", "TransportPlaySpeed"),
            ),
            action(
                "GetPositionInfo",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("Track", "out", "CurrentTrack"),
                arg("TrackDuration", "out", "CurrentTrackDuration"),
                arg("TrackMetaData", "out", "CurrentTrackMetaData"),
                arg("TrackURI", "out", "CurrentTrackURI"),
                arg("RelTime", "out", "RelativeTimePosition"),
                arg("AbsTime", "out", "AbsoluteTimePosition"),
                arg("RelCount", "out", "RelativeCounterPosition"),
                arg("AbsCount", "out", "AbsoluteCounterPosition"),
            ),
            action(
                "GetDeviceCapabilities",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("PlayMedia", "out", "PossiblePlaybackStorageMedia"),
                arg("RecMedia", "out", "PossibleRecordStorageMedia"),
                arg("RecQualityModes", "out", "PossibleRecordQualityModes"),
            ),
            action(
                "GetTransportSettings",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("PlayMode", "out", "CurrentPlayMode"),
                arg("RecQualityMode", "out", "CurrentRecordQualityMode"),
            ),
            action("Stop", arg("InstanceID", "in", "A_ARG_TYPE_InstanceID")),
            action(
                "Play",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("Speed", "in", "TransportPlaySpeed"),
            ),
            action("Pause", arg("InstanceID", "in", "A_ARG_TYPE_InstanceID")),
            action(
                "Seek",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("Unit", "in", "A_ARG_TYPE_SeekMode"),
                arg("Target", "in", "A_ARG_TYPE_SeekTarget"),
            ),
            action("Next", arg("InstanceID", "in", "A_ARG_TYPE_InstanceID")),
            action("Previous", arg("InstanceID", "in", "A_ARG_TYPE_InstanceID")),
            action(
                "GetCurrentTransportActions",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("Actions", "out", "CurrentTransportActions"),
            ),
        ).joinToString("")

        val states = listOf(
            state(
                "TransportState", "string",
                allowed = listOf("STOPPED", "PLAYING", "PAUSED", "TRANSITIONING", "NO_MEDIA_PRESENT"),
            ),
            state("TransportStatus", "string", allowed = listOf("OK", "ERROR_OCCURRED")),
            state("PlaybackStorageMedium", "string", allowed = listOf("NONE", "NETWORK")),
            state("RecordStorageMedium", "string", allowed = listOf("NOT_IMPLEMENTED")),
            state("PossiblePlaybackStorageMedia", "string"),
            state("PossibleRecordStorageMedia", "string"),
            state("CurrentPlayMode", "string", allowed = listOf("NORMAL")),
            state("TransportPlaySpeed", "string", allowed = listOf("1")),
            state("RecordMediumWriteStatus", "string", allowed = listOf("NOT_IMPLEMENTED")),
            state("CurrentRecordQualityMode", "string", allowed = listOf("NOT_IMPLEMENTED")),
            state("PossibleRecordQualityModes", "string"),
            state("NumberOfTracks", "ui4"),
            state("CurrentTrack", "ui4"),
            state("CurrentTrackDuration", "string"),
            state("CurrentMediaDuration", "string"),
            state("CurrentTrackMetaData", "string"),
            state("CurrentTrackURI", "string"),
            state("AVTransportURI", "string"),
            state("AVTransportURIMetaData", "string"),
            state("NextAVTransportURI", "string"),
            state("NextAVTransportURIMetaData", "string"),
            state("RelativeTimePosition", "string"),
            state("AbsoluteTimePosition", "string"),
            state("RelativeCounterPosition", "i4"),
            state("AbsoluteCounterPosition", "i4"),
            state("CurrentTransportActions", "string"),
            state("LastChange", "string", evented = true),
            state(
                "A_ARG_TYPE_SeekMode", "string",
                allowed = listOf("TRACK_NR", "REL_TIME", "ABS_TIME"),
            ),
            state("A_ARG_TYPE_SeekTarget", "string"),
            state("A_ARG_TYPE_InstanceID", "ui4"),
        ).joinToString("")
        return actions to states
    }

    private fun renderingControlScpd(): Pair<String, String> {
        val actions = listOf(
            action(
                "ListPresets",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("CurrentPresetNameList", "out", "PresetNameList"),
            ),
            action(
                "SelectPreset",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("PresetName", "in", "A_ARG_TYPE_PresetName"),
            ),
            action(
                "GetMute",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("Channel", "in", "A_ARG_TYPE_Channel"),
                arg("CurrentMute", "out", "Mute"),
            ),
            action(
                "SetMute",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("Channel", "in", "A_ARG_TYPE_Channel"),
                arg("DesiredMute", "in", "Mute"),
            ),
            action(
                "GetVolume",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("Channel", "in", "A_ARG_TYPE_Channel"),
                arg("CurrentVolume", "out", "Volume"),
            ),
            action(
                "SetVolume",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("Channel", "in", "A_ARG_TYPE_Channel"),
                arg("DesiredVolume", "in", "Volume"),
            ),
            action(
                "GetVolumeDB",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("Channel", "in", "A_ARG_TYPE_Channel"),
                arg("CurrentVolume", "out", "VolumeDB"),
            ),
            action(
                "SetVolumeDB",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("Channel", "in", "A_ARG_TYPE_Channel"),
                arg("DesiredVolume", "in", "VolumeDB"),
            ),
            action(
                "GetVolumeDBRange",
                arg("InstanceID", "in", "A_ARG_TYPE_InstanceID"),
                arg("Channel", "in", "A_ARG_TYPE_Channel"),
                arg("MinValue", "out", "VolumeDB"),
                arg("MaxValue", "out", "VolumeDB"),
            ),
        ).joinToString("")

        val states = listOf(
            state("PresetNameList", "string"),
            state("LastChange", "string", evented = true),
            state("Mute", "boolean"),
            state("Volume", "ui2"),
            state("VolumeDB", "i2"),
            state("A_ARG_TYPE_Channel", "string", allowed = listOf("Master")),
            state("A_ARG_TYPE_InstanceID", "ui4"),
            state("A_ARG_TYPE_PresetName", "string", allowed = listOf("FactoryDefaults")),
        ).joinToString("")
        return actions to states
    }

    private fun connectionManagerScpd(): Pair<String, String> {
        val actions = listOf(
            action(
                "GetProtocolInfo",
                arg("Source", "out", "SourceProtocolInfo"),
                arg("Sink", "out", "SinkProtocolInfo"),
            ),
            action(
                "GetCurrentConnectionIDs",
                arg("ConnectionIDs", "out", "CurrentConnectionIDs"),
            ),
            action(
                "GetCurrentConnectionInfo",
                arg("ConnectionID", "in", "A_ARG_TYPE_ConnectionID"),
                arg("RcsID", "out", "A_ARG_TYPE_RcsID"),
                arg("AVTransportID", "out", "A_ARG_TYPE_AVTransportID"),
                arg("ProtocolInfo", "out", "A_ARG_TYPE_ProtocolInfo"),
                arg("PeerConnectionManager", "out", "A_ARG_TYPE_ConnectionManager"),
                arg("PeerConnectionID", "out", "A_ARG_TYPE_ConnectionID"),
                arg("Direction", "out", "A_ARG_TYPE_Direction"),
                arg("Status", "out", "A_ARG_TYPE_ConnectionStatus"),
            ),
            action(
                "PrepareForConnection",
                arg("RemoteProtocolInfo", "in", "A_ARG_TYPE_ProtocolInfo"),
                arg("PeerConnectionManager", "in", "A_ARG_TYPE_ConnectionManager"),
                arg("PeerConnectionID", "in", "A_ARG_TYPE_ConnectionID"),
                arg("Direction", "in", "A_ARG_TYPE_Direction"),
                arg("ConnectionID", "out", "A_ARG_TYPE_ConnectionID"),
                arg("AVTransportID", "out", "A_ARG_TYPE_AVTransportID"),
                arg("RcsID", "out", "A_ARG_TYPE_RcsID"),
            ),
            action(
                "ConnectionComplete",
                arg("ConnectionID", "in", "A_ARG_TYPE_ConnectionID"),
            ),
        ).joinToString("")

        val states = listOf(
            state("SourceProtocolInfo", "string", evented = true),
            state("SinkProtocolInfo", "string", evented = true),
            state("CurrentConnectionIDs", "string", evented = true),
            state(
                "A_ARG_TYPE_ConnectionStatus", "string",
                allowed = listOf(
                    "OK", "ContentFormatMismatch", "InsufficientBandwidth",
                    "UnreliableChannel", "Unknown",
                ),
            ),
            state("A_ARG_TYPE_ConnectionManager", "string"),
            state("A_ARG_TYPE_Direction", "string", allowed = listOf("Input", "Output")),
            state("A_ARG_TYPE_ProtocolInfo", "string"),
            state("A_ARG_TYPE_ConnectionID", "i4"),
            state("A_ARG_TYPE_AVTransportID", "i4"),
            state("A_ARG_TYPE_RcsID", "i4"),
        ).joinToString("")
        return actions to states
    }

    private fun arg(name: String, direction: String, related: String): String =
        "<argument><name>$name</name><direction>$direction</direction>" +
            "<relatedStateVariable>$related</relatedStateVariable></argument>"

    private fun action(name: String, vararg args: String): String =
        "<action><name>$name</name><argumentList>${args.joinToString("")}</argumentList></action>"

    private fun state(
        name: String,
        dataType: String,
        evented: Boolean = false,
        allowed: List<String>? = null,
    ): String {
        val allowedXml = if (allowed.isNullOrEmpty()) {
            ""
        } else {
            "<allowedValueList>${allowed.joinToString("") { "<allowedValue>$it</allowedValue>" }}</allowedValueList>"
        }
        val sendEvents = if (evented) "yes" else "no"
        return "<stateVariable sendEvents=\"$sendEvents\"><name>$name</name>" +
            "<dataType>$dataType</dataType>$allowedXml</stateVariable>"
    }

    // ------------------------------------------------------------------- SSDP

    private fun startSsdp() {
        runCatching {
            val socket = MulticastSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(SSDP_PORT))
            }
            ssdpSocket = socket

            runCatching {
                val group = InetSocketAddress(InetAddress.getByName(SSDP_ADDR), SSDP_PORT)
                NetworkInterface.getNetworkInterfaces().toList()
                    .filter { it.isUp && !it.isLoopback }
                    .forEach { nif ->
                        nif.interfaceAddresses.forEach { ia ->
                            if (ia.address is Inet4Address) {
                                runCatching { socket.joinGroup(group, nif) }
                            }
                        }
                    }
            }

            ssdpThread = Thread {
                val buffer = ByteArray(2048)
                while (running) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        val message = String(packet.data, 0, packet.length)
                        if (message.startsWith("M-SEARCH", true)) {
                            respondSearch(socket, packet, message)
                        }
                    } catch (oom: OutOfMemoryError) {
                        // 堆碎片到连 2KB 包都分配不出来时，停掉 SSDP 降级运行，
                        // 不要让它继续在失败路径里反复分配把进程带走
                        running = false
                        runCatching { socket.close() }
                        break
                    } catch (_: Throwable) {
                        // socket 关闭或超时，循环退出
                        if (!running) break
                    }
                }
            }.apply { isDaemon = true; name = "dlna-ssdp"; start() }

            notifyThread = Thread {
                while (running) {
                    sendNotify()
                    try {
                        Thread.sleep(15 * 60 * 1000L)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }.apply { isDaemon = true; name = "dlna-notify"; start() }
        }.onFailure { log.e("DLNA SSDP 启动失败", it) }
    }

    private fun respondSearch(socket: DatagramSocket, packet: DatagramPacket, message: String) {
        val st = Regex("(?i)^ST:\\s*(.+)$", RegexOption.MULTILINE)
            .find(message)?.groupValues?.get(1)?.trim()
            ?.substringBefore("\r") ?: "ssdp:all"

        val targets = when {
            st.equals("ssdp:all", true) -> listOf(
                "upnp:rootdevice",
                "urn:schemas-upnp-org:device:MediaRenderer:1",
                "uuid:$deviceUuid",
            )

            st.contains("MediaRenderer", true) || st.equals("upnp:rootdevice", true) ||
                st.contains(deviceUuid, true) -> listOf(st)

            else -> return
        }

        val location = "http://$localIp:$HTTP_PORT/dd.xml"
        targets.forEach { target ->
            val usn = if (target.startsWith("uuid:")) target else "uuid:$deviceUuid::$target"
            val response = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("CACHE-CONTROL: max-age=1800\r\n")
                append("DATE: ${java.util.Date()}\r\n")
                append("EXT:\r\n")
                append("LOCATION: $location\r\n")
                append("SERVER: Android/1.0 UPnP/1.0 MyTV/1.0\r\n")
                append("ST: $target\r\n")
                append("USN: $usn\r\n")
                append("\r\n")
            }
            runCatching {
                val bytes = response.toByteArray()
                socket.send(DatagramPacket(bytes, bytes.size, packet.address, packet.port))
            }
        }
    }

    private fun sendNotify() {
        val socket = ssdpSocket ?: return
        val location = "http://$localIp:$HTTP_PORT/dd.xml"
        val targets = listOf(
            "upnp:rootdevice",
            "urn:schemas-upnp-org:device:MediaRenderer:1",
            "uuid:$deviceUuid",
        )
        targets.forEach { target ->
            val usn = if (target.startsWith("uuid:")) target else "uuid:$deviceUuid::$target"
            val notify = buildString {
                append("NOTIFY * HTTP/1.1\r\n")
                append("HOST: $SSDP_ADDR:$SSDP_PORT\r\n")
                append("CACHE-CONTROL: max-age=1800\r\n")
                append("LOCATION: $location\r\n")
                append("NT: $target\r\n")
                append("NTS: ssdp:alive\r\n")
                append("SERVER: Android/1.0 UPnP/1.0 MyTV/1.0\r\n")
                append("USN: $usn\r\n")
                append("\r\n")
            }
            runCatching {
                val bytes = notify.toByteArray()
                socket.send(
                    DatagramPacket(
                        bytes,
                        bytes.size,
                        InetAddress.getByName(SSDP_ADDR),
                        SSDP_PORT,
                    ),
                )
            }
        }
    }

    // ------------------------------------------------------------------ utils

    private fun acquireMulticastLock(context: Context) {
        runCatching {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicastLock = wifi.createMulticastLock("mytv-dlna").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun localIpv4(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }
            ?.hostAddress
    }.getOrNull()

    private fun tag(xml: String, name: String): String? =
        Regex("<$name[^>]*>(.*?)</$name>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .find(xml)?.groupValues?.get(1)?.let { unescape(it.trim()) }

    private fun escape(value: String): String =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun unescape(value: String): String =
        value.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&apos;", "'").replace("&amp;", "&")

    private fun parseTime(value: String): Long {
        val parts = value.trim().split(":")
        return runCatching {
            when (parts.size) {
                3 -> parts[0].toLong() * 3600_000 + parts[1].toLong() * 60_000 +
                    (parts[2].toDouble() * 1000).toLong()

                2 -> parts[0].toLong() * 60_000 + (parts[1].toDouble() * 1000).toLong()
                else -> 0L
            }
        }.getOrDefault(0L)
    }

    private fun formatTime(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return String.format("%02d:%02d:%02d", h, m, s)
    }
}

/**
 * androidasync 默认只对 application/json、text/plain 等已知类型建 body；
 * DLNA 控制请求通常是 `text/xml; charset="utf-8"`，不重写的话 getBody() 为 null、
 * 读不到 CurrentURI。这里对未知类型统一按字符串 body 解析。
 */
private class DlnaHttpServer : AsyncHttpServer() {
    override fun onUnknownBody(headers: Headers): AsyncHttpRequestBody<*>? = StringBody()
}
