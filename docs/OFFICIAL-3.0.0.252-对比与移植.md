# 官方 3.0.0.252 功能盘点与移植记录

对照对象：`D:\Downloads\mytv-android-tv-3.0.0.252-armeabi-v7a-sdk23-original.apk`
（`com.github.mytv.android` v3.0.0.252，minSdk 23 / targetSdk 37，19.4MB）

本仓库的前端基座是 `yaoxieyoulei/mytv-android`（天光云影 `feature/ui`，MIT）。
官方包在闭源前提下加了很多东西，下面是拆包得到的实际功能面，以及我们移植了什么。

---

## 一、官方包的结构（拆包结论）

| 组成 | 内容 |
|---|---|
| 脚本运行时 | `assets/python`（`mytv_service.py` + 4 个 ABI 的 `shim-*.so` + requests 等 6 个 wheel）、`assets/lua`（VLC 风格 playlist 解析器）、`assets/php`（`mytv_runner.php`）、`libquickjs-android-wrapper.so`（JS 宿主） |
| 网页面板 | `assets/panel`（4.9MB SPA，页面：app / cast / channels / control / debug / enhance / file / look / network / player / source / sync；i18n 中英阿三语） |
| 原生能力 | `libmytv_core.so`、`libffmpegJNI.so`、`librtmp-jni.so`、`libjnidispatch.so`（JNA）、`ai/onnxruntime` + `assets/model.bin` + `assets/hrtfs`（AI 超分 / 空间音频） |
| 播放内核 | Media3 / IJK / VLC / FSPlayer / MPV 五选一 |
| 权限 | 除常规网络/前台服务外，还要 `MANAGE_EXTERNAL_STORAGE`、`SYSTEM_ALERT_WINDOW`、`ACCESS_FINE_LOCATION`、`READ_PHONE_STATE`、`UPDATE_PACKAGES_WITHOUT_USER_ACTION` |

## 二、官方比上游多出来的功能（按设置域）

| 域 | 能力 |
|---|---|
| **脚本服务** | Python / PHP / JS 三语言服务，可下载运行环境、自检、端口 + 局域网共享、一键加订阅、UA/代理/环境变量/自动更新 |
| **网页面板** | 局域网浏览器管理：订阅源（含 Xtream / Stalker Portal / 聚合配置）、频道、节目单、文件、备份、日志、调试、投屏、外观 |
| **订阅源** | 协议支持 FTP/FTPS/SMB/WebDAV(S)、Xtream、Stalker；分组级参数（DE/SC/HEADERS/SCRIPT/PB/HOST/PBO/IJKAD/EXOBM/TSO）；自动刷新、关闭预览、关闭延迟检测 |
| **频道整理** | 隐藏分组、**按名称隐藏频道（支持正则）**、隐藏频道正则批量、频道别名 JSON 编辑、相似频道合并、**融合频道（画面 A + 声音 B，可调声音偏移）**、收藏失效检测与「换成当前源线路」 |
| **EPG** | 多种格式（XMLTV / DIYP / SPTV / LOVETV）、按链接自动探测、缓存时长、**时间偏移**、缓存到外部存储、EPG 时间轴回看拖动 |
| **播放** | 五内核、**按地址正则指定内核/解码方式**、渲染方式（Surface/Texture/GL）、画面比例、RTSP TCP/UDP、软解、隧道播放、换面重建解码器、自动刷新率、**插帧（RIFE Vulkan / GPU 混合）**、**超分（AI Lite / Anime4K / FSR / Real-ESRGAN / SGSR）**、MPV 滤镜、音量均衡 |
| **网络** | UA、附加请求头、**代理 + 代理规则**、**自定义 DNS**、GitHub 镜像源与自动测速、失败重试次数/间隔 |
| **AI** | **实时字幕（ASR）**：本地模型 / 阿里百炼 / Gemini / Soniox；**字幕翻译**：百度/谷歌/微软/有道/腾讯/MTranServer/LLM；VAD 后端、断句阈值、领先字幕 |
| **投屏** | 接收投屏（手机投到电视）、设备名称 |
| **AI 助手（MCP）** | 局域网 MCP 端点 + 访问令牌 + 三级权限（只读 / 播放控制 / 管理），让 Claude Code、Cherry Studio 等直接换台、回看 |
| **其它** | 本机备份/恢复、导出 logcat、开机静默服务（只跑服务与面板）、替换系统 WebView、屏幕方向、界面大小/字号、自定义主题（base64/URL/本地图）、密码保护分组（`_数字` 结尾）、PLTV→TVOD 回看转换、央视频 Cookie |

## 三、本轮移植了什么

只挑对「单 APK 内嵌聚合源」这个场景真正有价值、且不需要原生库的部分。

### 修复

| 问题 | 修法 |
|---|---|
| 默认节目单指向 `live.fanmingming.com`，连不上要白等 10 秒 | 首次启动把节目单切到内置 `http://127.0.0.1:<port>/playback.xml`，用一次性标记 `epgBuiltinMigrated` 保证只改一次，之后用户手选不会被覆盖 |
| Media3 认不出内置源的裸 ID 地址（`/608807420`，302 后才是 m3u8），报 `None of the available extractors could read the stream` | `Media3VideoPlayer` 对「回环地址 + 纯数字路径」强制 `C.CONTENT_TYPE_HLS`，让 Media3 用 HlsMediaSource 跟跳转 → Media3 内核重新可用，IJK 降为备选 |

### 新增

| 功能 | 说明 |
|---|---|
| **隐藏频道** | 设置 › 直播源 › 隐藏频道：列出全量频道，遥控器勾选即隐藏。规则三种写法 `=频道名`（勾选生成）、`re:正则`、纯关键词（包含匹配）；正则编译失败自动退化为包含判断 |
| **聚合服务状态** | 设置 › 应用 › 聚合服务状态：运行状态、监听端口、频道数、运行时长、重启次数、本机 M3U 地址、局域网管理台地址（可尝试调起浏览器，无浏览器时提示手输）、重启服务。服务进程把运行信息写入 `node-runtime.txt` 供 UI 进程读取；频道数用流式读文件计数，避免 32 位进程 OOM |

## 四、刻意没做的

| 项 | 原因 |
|---|---|
| 五内核 / 插帧 / 超分 / 音量均衡 | 依赖闭源原生库（`libmytv_core.so`、ONNX 模型、Vulkan shader），开源上游没有，等于重做一个播放器 |
| AI 字幕 / 翻译 | 需要模型分发与各家云 API 密钥体系，与「聚合源播放」主目标关系不大 |
| Python / PHP / JS 脚本服务 | 与已内嵌的 Node 聚合服务职责重叠；真要扩展，直接改内嵌的 iptv 工程更省事 |
| 网页面板 | 内嵌的 akiralereal/iptv 自带 `/admin` 管理台，状态页已提供入口，不必再造一个 |
| MCP 助手、投屏接收 | 独立功能线，可后续单独立项 |

---

## 五、第二轮：网络与兼容

官方那三样「需要键盘」的能力（代理、DNS、按地址正则指定内核）在这台电视上是死路——遥控器填不了字符串。这一轮把它们拆成「网页里填 + 电视上选」两半。

### 新增

| 功能 | 落点 | 说明 |
|---|---|---|
| **进阶设置页** | `NodeAdvancedPage` + `HttpServer` 的 `/node` | 手机/电脑打开即可改字符串项。走既有 `/api/configs` 通道（GET 取现值、POST 存 Partial），没有引入第二套配置体系 |
| **出站代理** | `Configs.nodeProxyUrl` → `NodeConfig.writeProxy()` → `iptv-data/system-config.json` 的 `proxy` | 上游本来就读这个键（`config.js` → `utils/outboundProxy.js`），Kotlin 侧只负责把它写对。空值不写，管理台里填的不会被覆盖。改完需重启聚合服务 |
| **流类型规则** | `Configs.mediaStreamRules` + `MediaStreamRules` + `Media3VideoPlayer` | 一行 `hls <正则>` 或 `ts <正则>`；命中则跳过 `Util.inferContentType` 的后缀判断。这是官方「按地址正则指定解码方式」里能落地的那一半 |
| **订阅兼容模式** | `Configs.SubscriptionCompatMode` + `NodeStatus.m3uQuery` + `SettingsSubscriptionCompatScreen` | 标准 / `?relay=1` / `?relay=2` 三档，遥控器直接选。切换后自动重排内置订阅并重载频道 |

### 与官方的差距（明确记录）

| 官方能力 | 本轮状态 |
|---|---|
| 代理 + 代理规则 | 代理已通（服务端全局代理）；**按域名分流的「代理规则」没做** —— 上游 `outboundProxy.js` 是全局一个代理，要分流得改它的 fetch 封装 |
| 自定义 DNS | 不单独做。填 `socks5h://` 让代理解析域名，等价且更彻底：DNS 只有服务端取流时才需要，播放端只连本机 |
| 按地址正则指定内核 | 只做了「流类型」（HLS/TS）。**没有做「按正则切 IJK/Media3」**：内核实例是按 `Configs.videoPlayerCore` 在 Compose 层 remember 的，按地址切要重构播放器生命周期（surface/listener/timeout 全部要跟随重建），在没有真机可测的窗口期做这个不划算。快速切换已有现成入口（长按 OK 的快捷面板） |
| 五内核、插帧、超分、AI 字幕 | 依赖闭源原生库，不做 |
