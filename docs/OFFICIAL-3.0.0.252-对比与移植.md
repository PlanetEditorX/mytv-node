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

---

## 六、真机实测（2026-12-09，当贝 B3 Pro / Android 9 / v7a）

adb 授权恢复后逐项验证，配置类接口走 `http://<电视IP>:10481/api/configs`，服务端状态走 `http://<电视IP>:1905/api/system-config`。

| 项 | 结果 | 证据 |
|---|---|---|
| 安装启动 | 通过 | 主进程 + `:node` 双进程，`聚合服务已就绪 :1905`，首轮抓源 911 条频道 / 272KB M3U |
| 进阶设置页 `/node` | 通过 | HTTP 200，4710 字节 |
| 订阅兼容模式 | 通过 | 切 `RELAY` 后订阅地址变 `.../interface.m3u?relay=1` |
| **relay 模式的实际效果** | 通过 | 裸 ID `1905/641886683` → `1905/relay/641886683.m3u8`，该端点 200 + `application/vnd.apple.mpegurl`，0.75s 返回清单 |
| 出站代理写入 | 通过 | 写 `socks5h://10.0.0.9:1080`，重启服务后 `/api/system-config` 读到该值，其余 20 个键原样保留 |
| 出站代理清空 | **修复后通过** | 修复前清空是空操作（旧值残留）；修复后重启服务 `proxy` 回空串 |
| 播放 | 通过 | IJK 直出，HEVC 硬解（`AmlogicVideoDecoderAwesome`），CCTV1 960×540 → 换台 1080p，连续 3 次换台无报错 |
| 流类型规则 | 仅验证读写 | 规则串带注释与换行能原样往返；本机源已被 `isBuiltinAggregateUrl` 兜住，规则的实际命中要等第三方裸 ID 源才能验 |

### relay 模式值得当成默认建议

`?relay=1` 不只是「兼容老盒子」的花活，它正好补上了裸 ID 的坑：

- 标准模式导出 `http://<ip>:1905/641886683`，没有后缀。第三方播放器（含 Media3）按后缀猜容器，会当成渐进媒体直接失败；
- relay 模式导出 `http://<ip>:1905/relay/641886683.m3u8`，后缀真的是 m3u8，任何播放器都能自己认出来。

也就是说，之前被迫在 `Media3VideoPlayer` 里对回环地址硬编码 `CONTENT_TYPE_HLS` 的做法，只是解决了「本机播放」这一半；要让用户在手机/别的盒子上用导出的 M3U，还是得开 relay。代价是所有裸 ID 频道经本机中转一次，多一跳。

`?relay=2`（全代理，连分片也转发）更彻底但开销更大，留给分片直连不通的网络。

### 已知不影响使用的小毛病

- 抓源早期部分模块（吉林、山东、内蒙古等）会先报「抓取失败」再「已恢复」，属于上游重试，不是本 App 的问题；
- 服务启动后第一次请求 `/interface.m3u` 若在抓源完成前，返回的只有 12 字节的空 `#EXTM3U`，UI 侧靠「清单里有频道」判断就绪，不受影响。

---

## 七、默认值调整

| 配置 | 原默认 | 现默认 | 理由 |
|---|---|---|---|
| `uiUseClassicPanelScreen`（设置›界面›经典选台界面） | 关 | **开** | 三段式（分组 / 频道 / 节目单）一屏看全，默认列表要多翻一级；老盒子用户的肌肉记忆也是这个 |

`SettingsViewModel` 里这个开关的初始值原来硬编码 `false`，改成读 `Configs`——否则刚进设置页会先显示成「关」，等 `refresh()` 才跳回「开」，看着像设置没保存。

真机（B3 Pro）验证：启动后配置回读 `uiUseClassicPanelScreen=true`、`appStartupScreen=Live`，直接进直播并起播；在界面上按 OK / 上下键走动无崩溃，进程稳定。

---

## 八、清掉上游的两条幽灵源

设置里那条「无效占位订阅源」不是用户配的，也不在 `iptvSourceList` 里——它是 UI 层把 `Constants.IPTV_SOURCE_LIST` 拼进展示列表造出来的：

```kotlin
// 改之前
val iptvSourceList = IptvSourceList(Constants.IPTV_SOURCE_LIST + iptvSourceListProvider())
```

所以「删除」按钮对它无效（删除只作用在用户的列表上），点它去播放则必然失败——`http://1.2.3.4/live.m3u` 是保留地址。节目单页有一条同性质的「默认节目单 fanmingming」，指向 `live.fanmingming.com`，连不上要白等 10 秒。

上游留这两条是为了两件事：让源列表不为空、以及判断用户到底配过源没有。这个 fork 里两件事都有更靠谱的落点：

| 需求 | 上游做法 | 本 fork 做法 |
|---|---|---|
| 列表不为空 | 硬拼占位源 | `NodeIntegration.seedSources()` 启动即注入「内置聚合源（本机）」 |
| 判断用户配过源没有 | 比对占位源 | `NodeIntegration.PLACEHOLDER_HOST = "1.2.3.4"`，只看当前源的 host |

改动：

- 直播源页 / 节目单页不再拼接常量，只显示真实源；两页各加一条空态文案，删光时不再是空白页；
- `Configs.iptvSourceCurrent` / `epgSourceCurrent` 的兜底默认值从占位源改成空源（`IptvSource()` / `EpgSource()`）；
- `MainViewModel.refreshOtherIptvSource()` 遍历时不再带上占位源。

真机（B3 Pro）验证：源列表只剩「内置聚合源（本机）」，节目单只剩「内置节目单（本机）」，起播正常、无异常。

`Constants.IPTV_SOURCE_LIST` / `EPG_SOURCE_LIST` 两个常量保留未删——它们仍记录了上游的默认值，删掉反而让下次 rebase 更容易冲突。

### 补充：两条常量已删除

上一轮把 UI 拼接与 `Configs` 兜底改完之后，`Constants.IPTV_SOURCE_LIST` / `EPG_SOURCE_LIST` 已经没有任何引用，一并删掉（连带 4 个只为它们服务的 import）。删完编译通过，反证确实无残留。

### 还剩两处上游遗留会坏事（待决）

> 已处理，见本文第十一节：三处常量全部改成可配置 + 空值安全，未配置时降级为说明而不是报错。

| 位置 | 现状 | 影响 |
|---|---|---|
| `Constants.GITHUB_PROXY = "https://ghp.ci/"` | 实测 `curl` 返回 **HTTP 000**（连接失败），该加速域名早已停服 | 所有拼了这个前缀的地址都连不上 |
| `Constants.GIT_RELEASE_LATEST_URL` | 指向 `yaoxieyoulei/mytv-android-update`，实测三条地址全 **404** | 「检查更新」100% 失败 |
| `Constants.APP_REPO` | `github.com/mytv-node/mytv-iptv` 实测 **404** | 关于页的仓库链接、推送页二维码都指向不存在的页面 |

补充：`GithubGitReleaseParser` / `CustomGitReleaseParser` 还会把 `GITHUB_PROXY` 拼到下载地址前面，所以就算将来配了更新源，下载也会失败。

`UpdateViewModel.checkUpdate()` 有 try/catch，失败只是把异常信息塞进 `description`，不会崩，但用户看到的是「检查更新失败」。

---

## 九、上游同步（v5.2.0 → v5.14.0）

上游十天发了 15 个版本。已同步到 v5.14.0，并把流程固化成 `scripts/sync-upstream.sh`，完整说明见 [上游同步流程.md](上游同步流程.md)。

### 为什么不能直接覆盖

内置运行时是 nodejs-mobile 18.20.4 的预编译 libnode，**没有编译 ICU**。装机日志实测：

```
[compat] bootstrap 已接管入口 Intl=false unicodePropertyEscape=false
[compat] 运行时无 ICU，已注入最小 Intl.DateTimeFormat 实现
[compat] TextDecoder 无 fatal 支持，已注入兼容实现
```

`unicodePropertyEscape=false` 意味着上游任何 `\p{L}` / `\p{P}` / `\p{Script=Han}` 在**编译正则时**就抛 SyntaxError——不是运行时才失败。v5.14.0 有 10 处、6 个文件（4 个在运行时路径上），必须改写后才能跑。

### 本轮顺带修掉的两个坑

| 问题 | 后果 | 修法 |
|---|---|---|
| `bootstrap.mjs` 从没被执行 | `NodeServerService` 的 args 写的是 `app.js`，垫片躺在目录里。缺 `Intl` 的 shanxi/xinjiang、缺 `TextDecoder.fatal` 的 jlntv/nmtv/liaoning、GBK 回退嗅探全部降级或失效 | 入口改指 `bootstrap.mjs`，文件不存在时退回 `app.js` |
| 解包指纹只有 `versionName` | 它恒为 `1.0.0`，覆盖安装被判「已是最新」跳过解包 → 设备上一直跑首次安装那版服务代码 | 指纹改 `versionName@lastUpdateTime` |

### 装机验证（B3 Pro）

| 项 | 结果 |
|---|---|
| 服务启动 | 1217 个文件重解，端口 1905，无 SyntaxError / 无 Intl 报错 |
| 抓源 | 电视频道 147s、体育 18s，模块逐个成功（广东 17 个频道） |
| 频道表 | 269 条 / 7 组 |
| 播放 | IJK 拉咪咕源，走 `1905/relay/*.m3u8`，3 次 RENDERING_START，无崩溃 |
| 管理台 / EPG | 956KB / 7MB |

**频道从 492 掉到 269 不是抓源失败。** v5.14.0 首启发现 `interface.txt` 缺源归属标记，按上游的升级自愈逻辑重生成了一次播放列表，于是把用户配的 32 条 `deletedGroups`（体育、台湾、国际、影视、少儿、教育、文旅、各省…）与 552 条 `hiddenChannels` **完整应用**了；旧版只应用了一部分，所以看起来「频道更多」。想恢复：聚合服务管理台 › 我的播放列表 › 把分组加回来。

### 包体积

裁掉 `logo-pack/`（19MB，Docker 部署用的静态台标）、`scripts/`（3.3MB 测试）、旧 zip 里那份重复的 `nodejs/` 副本后：

| 包 | 旧 | 新 |
|---|---|---|
| armeabi-v7a | 84MB | **77MB** |
| arm64-v8a | 90MB | 84MB |
| universal | 145MB | 139MB |

---

## 十、给设置服务加访问控制

### 问题

`10481` 上的设置服务是明文的、无鉴权的，而它同时具备这些能力：

| 路由 | 能力 |
|---|---|
| `GET /api/configs` | 读出全部配置，含 GitHub gist token、WebDAV 密码（`desensitized()` 只在云同步上传时调用，HTTP 这条路径没经过） |
| `GET/POST /api/file/content` | `File(path)` **直接读写**，原先没有任何路径校验 |
| `POST /api/upload/apk` | 收一个 APK 就装 |
| `POST /api/configs` | 直接改配置 |

加上响应头里 `Access-Control-Allow-Origin: *`，意味着设备一旦连到访客网络/酒店网络/合租房网络，同网段的任何人（以及他能打开的任意网页）就能：写一个 node 脚本进 `iptv-data`，重启聚合服务 → 在 App 权限内执行任意代码；或者把云同步令牌读走。

官方 3.0.0.252 的 MCP 端点配的是「访问令牌 + 只读/播放控制/管理 三级权限」，说明这不是过度设计。

### 改法

令牌（`AccessToken.kt`）：

| 项 | 取值 |
|---|---|
| 形态 | 16 位十六进制（8 字节 / 64 bit `SecureRandom`），地址栏放得下 |
| 存放 | `files/access-token.txt`，写入走「临时文件 + rename」 |
| 生命周期 | 首次使用时生成，**重启和升级都不变**（用户存过的地址不会失效）；`rotate()` 可作废 |
| 比较 | `MessageDigest.isEqual`，常量时间，不泄露前缀 |

三个入口（`HttpServer.kt`）：

| 入口 | 用途 |
|---|---|
| `X-Auth-Token` 请求头 | 页面内 fetch（`/node` 页注入的 fetch 包装自动带） |
| `?t=` 查询串 | 地址栏 / 二维码 |
| `mytv_token` Cookie | 首次带 `?t=` 打开页面后由服务端种下，同源子资源与 fetch 自动带 |

判据：

- **API**（全部 `/api/*`）—— 三选一命中即放行，否则 `401` + JSON，且不再往下执行。落点是 `getGuarded` / `postGuarded` 两个扩展函数；以后加接口必须走它们。
- **页面入口**（`/`、`/advance`、`/node`）—— 带 `?t=` 就种 Cookie 后放行；只有 Cookie 也行；都没有则返回一张说明页，页里带粘贴框（电视上手抄整条 URL 不现实，抄 16 位码现实）。

### 文件路径白名单

`/api/file/content` 的 `path` 现在必须先过 `safeTarget()`：

1. `File(raw).canonicalFile` —— `..` 与软链接在这一步被解成真实路径；
2. 真实路径必须等于、或以 `files/`、`cache/` 的真实路径为前缀；
3. `content-with-dir` 那条额外要求 `filename == File(filename).name`，挡住 `../../../x`。

越界返回 403，不再区分「不存在」和「不允许」。

### 泄漏面收敛

- `/node` 页加载后立刻 `history.replaceState` 把 `?t=` 从地址栏擦掉，避免进浏览器历史或被「分享链接」带走；
- 「数据推送」页的二维码内容换成带令牌的完整地址，同时把令牌单独显示一行，方便手输；
- 「设置 › 应用 › 进阶设置」里的地址也带好令牌。

### 刻意没做

| 项 | 原因 |
|---|---|
| 多级权限（只读 / 播放控制 / 管理） | 这里只有一个本地页面在用，分级的收益不如官方 MCP 端点明显 |
| 令牌有效期 | 这是家用设备，过期反而让用户找不到入口；要作废手动 `rotate()` |
| 把 CORS `*` 收紧 | 令牌已经把跨站调用挡死了（恶意页面拿不到令牌），改 CORS 反而可能破坏未知用法 |

### 顺带踩到的坑

Kotlin 的块注释**支持嵌套**。KDoc 里写 `` `/api/*` `` 会开一个内层注释，把后面几十行代码一起吞掉，编译器报的是「Unclosed comment」+ 一堆 Unresolved reference，位置全在别处。注释里出现斜杠星号要绕开写法。

---

## 十一、把「检查更新」从三处死链里捞回来

### 三处死链

| 位置 | 实测 | 连累的功能 |
|---|---|---|
| `GITHUB_PROXY = "https://ghp.ci/"` | `curl` 返回 **HTTP 000**，该加速域名早已停服 | 更新包下载地址被拼上这个前缀 → 必然失败；`GithubGitReleaseParser` / `CustomGitReleaseParser` 都受影响 |
| `GIT_RELEASE_LATEST_URL` | 指向 `yaoxieyoulei/mytv-android-update`，stable/beta/dev 三条全 **404** | 「检查更新」100% 失败，`UpdateViewModel` 把异常塞进 `description`，用户看到的是「获取最新发行版失败」 |
| `APP_REPO = "https://github.com/mytv-node/mytv-iptv"` | **404** | 关于页仓库链接、它的二维码、`/api/info` 的 `appRepo` 全指向不存在的页面 |

### 为什么不直接删

摘掉入口确实干净，但会丢掉「以后真发版了想用」的能力；而填一个假仓库只是把 404 藏起来。所以改成**可配置 + 空值安全**：没配就是没有这个功能，而不是有一个坏掉的功能。

### 改法

| 项 | 原来 | 现在 |
|---|---|---|
| 加速前缀 | `Constants.GITHUB_PROXY` 硬编码 | `Configs.githubProxy`，默认空 = 直连；写入前归一化（自动补尾斜杠），同时同步到 `Globals.githubProxy` 供 core 的解析器读 |
| 代码仓库 | `Constants.APP_REPO` 硬编码 | `Configs.appRepoUrl`，默认空；空时关于页不渲染该条目，`/api/info` 返回空串 |
| 更新源 | `Constants.GIT_RELEASE_LATEST_URL`（map，三条硬编码） | `Configs.updateReleaseBaseUrl`，单个可填地址 |

`GITHUB_PROXY` 之所以走 `Globals` 而不是 `Configs`：解析器在 `core/data` 模块，不能反向依赖 `tv` 模块的 `Configs`。`MyTVApplication.onCreate` 里调一次 `Configs.restoreGithubProxy()` 回填。

### 更新源的两种写法

| 写法 | 示例 | 行为 |
|---|---|---|
| 目录形式 | `https://raw.githubusercontent.com/<owner>/<repo>/main` | 拼 `tv-<channel>.json`，沿用上游那套自定义格式（`tag_name` / `assets[0].browser_download_url` / `body`） |
| 直链形式 | `https://api.github.com/repos/<owner>/<repo>/releases/latest` | 原样使用，不分通道 |

判断依据很简单：地址里含 `/releases` 就按直链，否则按目录。逻辑在 `UpdateViewModel.releaseUrlFor()`。

### 未配置时的三处降级

| 位置 | 行为 |
|---|---|
| `MainScreen.checkUpdate` | 直接 return——不 delay 3 秒、不发请求；手动点「检查更新」时给一句「未配置更新源，可在手机的进阶设置页里填」 |
| 关于页 | 「检查更新」条目显示 **未配置**，并在副标题说明去哪填 |
| `UpdateScreen` | 不显示「最新版本: v…」，改成一页说明：两种写法各是什么、留空会怎样 |

`checkUpdate` 读的是 `Configs.updateReleaseBaseUrl` 而不是 ViewModel 字段：启动那一刻 `SettingsViewModel.refresh()` 未必已经跑完，读 VM 会把「已配置」误判成「未配置」。

### 顺带修掉的一个隐性问题

`DefaultGitReleaseParser` 原本只会返回「不支持当前链接」+ `0.0.0`，是纯兜底。这意味着**任何自建更新源都不工作**——`GitReleaseParser.instances` 按顺序匹配，`github.com` / `gitee.com` / `raw.githubusercontent.com` 三个都不命中就落到它，永远解析失败。

现在它按同一套字段尽力解析一次（`runCatching` 包住），有 `tag_name` 与 `assets[0]` 就当可用发行版，缺字段才退回原文案。这样把 `tv-stable.json` 丢到任意静态服务器也能用。

### 加速前缀的落点

`Globals.githubProxy` 只被两个 `*GitReleaseParser` 读取，用于拼 `downloadUrl`。也就是说它**只影响更新包下载**，不影响抓源、不影响播放——这部分一直走的是聚合服务自己的代理配置（`nodeProxyUrl`）。两者别混。

### 真机实测（B3 Pro / v7a）

| 场景 | 操作 | logcat |
|---|---|---|
| 未配置 | 清空后冷启动 | **0 条**更新相关日志——既没请求也没报错 |
| 目录形式 | `updateReleaseBaseUrl = http://192.168.1.190:9/`（故意用死端口） | `开始检查更新（stable）` → `获取最新发行版: http://192.168.1.190:9/tv-stable.json` → `ConnectException`（符合预期，末尾斜杠被 trim 掉了） |
| 直链形式 | `= https://api.github.com/repos/akiralereal/iptv/releases/latest` | `获取最新发行版: https://api.github.com/repos/akiralereal/iptv/releases/latest`（**原样**，没拼通道后缀） |
| 解析成功 | 同上 | `最新版本: 5.14.0` |

第四行顺带暴露了一个真问题：`akiralereal/iptv` 的 release **没有上传 APK**，`assets` 是空数组。原来的 parser 直接 `assets[0]` → `IndexOutOfBoundsException`，于是「检查更新失败」——明明版本号已经拿到了。

改法是把两件事拆开：

| 能力 | 判据 |
|---|---|
| 版本比较 | `tag_name` 读得到就行 |
| 能不能自动更新 | `assets[0].browser_download_url` 存在且非空 |

`JsonObject.assetDownloadUrl()` 统一了取值，`UpdateScreen` 在 `downloadUrl` 为空时显示「该版本未提供安装包」且按钮不可点，而不是给一个点了没反应的「立即更新」。

### 配置三项都走 `/node` 页面

电视上敲不了字，所以三个新字段和代理、流类型规则一起放在那张小表单里（设置 › 应用 › 进阶设置）。走的是既有 `/api/configs` 通道，没有引入第二套配置体系。



