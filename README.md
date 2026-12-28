# MyTV-IPTV

**一个 APK 的电视直播播放器：不用 Docker、不用 NAS。**
APK 自带 Node.js 运行时与依赖库，可导入第三方「直播源聚合引擎」，在盒子本机把用户自己的源聚合成订阅。

前端是 [天光云影 / mytv-android](https://github.com/yaoxieyoulei/mytv-android)（Kotlin + Compose，MIT），
运行时用 [nodejs-mobile](https://github.com/nodejs-mobile/nodejs-mobile) 的预编译 `libnode.so`（Node 18.20.4，MIT）。
**聚合引擎源码不由本项目分发**：由用户自行导入（本地 zip 或仓库地址），APK 内只带它需要的 npm 依赖树，不含可播放内容。

---

## 它解决什么问题

原来想用服务端聚合，你得先起 Docker：

```
NAS/服务器  →  docker run …  →  :1905  →  电视上的播放器填 http://NAS:1905/interface.m3u
```

现在：

```
APK  ┌─────────────────────────────────────────────┐
     │  UI 层（Compose）  频道 / EPG / 播放器        │
     │        ↓ http://127.0.0.1:1905               │
     │  Node 常驻服务（独立进程 :node）              │
     │    libnode + npm 依赖     ← APK 自带          │
     │    聚合引擎源码           ← 用户导入           │
     └─────────────────────────────────────────────┘
```

导入引擎并添加自己的订阅源后：服务随开机自启 → 抓源 → 注入订阅 → 出频道列表。

## 架构

| 层 | 内容 | 说明 |
|---|---|---|
| `tv/`, `mobile/` | Compose UI、播放器（Media3 / IJK） | 继承自上游，未改动播放链路 |
| `node-service/` | **本项目新增** | JNI 桥 + 服务 + 源码解包 + 就绪探测 |
| `third_party/nodejs-mobile` | `libnode.so`（arm64-v8a / armeabi-v7a） | 构建前由脚本拉取，不进仓库 |
| `third_party/iptv-project` | node_modules 依赖树（源码仅用于生成依赖清单） | 构建前由脚本拉取，打包进 `assets/node-deps.zip`；**源码不进 APK** |

### node-service 做了什么

- `NodeBridge` — JNI 加载 `libnode.so`，起 16MB 栈的 pthread 跑 `node::Start`，阻塞到退出
- `NodeProjectInstaller` — 首启/升级只铺 `assets/node-deps.zip`（node_modules）；服务端源码由用户导入（zip 或仓库地址），拼在 `filesDir/node-project`；**数据目录独立**（`filesDir/iptv-data`），升级不丢配置
- `NodeEngine` — 引擎导入门面：zip 解包、Android 兼容改写、依赖完整性校验、版本/来源记录；没有导入引擎时 `:node` 不启动
- `NodeServerService` — 独立进程 `:node` 的前台服务，退出按 1/2/4/8…60s 指数退避重启，端口探测就绪后更新通知
- `NodePort` — **端口仲裁**：1905 被占（例如同机还跑着 Docker 版 `akiralereal/iptv`）时自动让位到 1906/1907…
- `NodeIntegration`（tv 侧）— 自动注入 `内置聚合源` 的 M3U 与 EPG，仅当用户从未配置过源时切换默认源；首次启动把节目单从外网默认源切到内置 `playback.xml`（一次性标记，之后不覆盖用户选择）
- `NodeRuntime` — 服务进程把状态/端口/启动时间/重启次数落到 `iptv-data/node-runtime.txt`，UI 进程读它，配上「聚合服务状态」页；抓源进度另写 `node-progress.txt`（见下）
- `NodePlaylistRules` — 只读统计 `my-playlist-config.json` 里各类隐藏规则的条数，用来解释「频道为什么变少了」
- `MainViewModel.awaitBuiltinSource()` — 首次启动时先等服务起来再拉频道，避免"加载失败"；等待文案跟着抓源进度走
- `MainViewModel.hideChannels()` — 按名称隐藏频道（`=精确名` / `re:正则` / 关键词包含），设置页勾选即生效

### 抓源进度

首轮抓源要 100～200 秒，之前界面上只有「启动中（首次抓源约 2 分钟）」，用户分不清是在抓源、卡死、还是没起来。

上游的进度其实都打在日志里，但 nodejs-mobile 把 stdout 直接送进 logcat，UI 进程读不到、也不该去读。所以 `bootstrap.mjs` 在 JS 层掐了一道 `process.stdout.write`，只按已知里程碑翻译成几个字段，**原子落盘**（tmp + rename）到 `iptv-data/node-progress.txt`：

| 字段 | 来源日志 | 用途 |
|---|---|---|
| `stage` | `开始更新电视频道...（启动模式）` / `电视频道-获取成功` / `电视频道更新完成！` | `boot → fetch → build → ready`，阶段只许往前 |
| `detail` | `更新外部源: xx` / `抓取模块 xx 更新中` / `分组:xx 更新完成！` / `咪咕取流` | 「正在抓哪个源」「已生成几个分组」 |
| `group` | `分组:x 更新完成！` 累计 | 生成阶段的进度条感 |
| `durationSec` | `电视频道更新耗时: N 秒` | 上一轮完整更新的耗时 |

上游 `app.js` 一行不改——读的是它的日志文本，不是它的代码。上游哪天加了新日志只是少一个粒度，不会出错；匹配不上就停在上一阶段，绝不会误报「已就绪」。上一轮残留的进度文件由 `NodeServerService` 在拉起 node 前删掉，避免 UI 读到「已就绪」的陈旧快照。

消费方两处：「聚合服务状态」页（阶段 + 正在抓什么 + 已耗时 + 已生成分组，未就绪时每 1.5 秒自刷），以及首屏加载文案（`抓取直播源：咪咕视频（已 47 秒）` 这种）。

### 隐藏规则提示

聚合源首轮抓完四五百条，隐藏规则一挂上去界面只剩两百多个台，用户第一反应是「坏了」。实际是配置在按预期生效，但这个事实只写在管理台里。

`NodePlaylistRules` 只读 `my-playlist-config.json`，把四类规则条数摊开：`deletedGroups` / `hiddenChannels` / `hiddenRules` / `disabledSources`（`keepRules` 只在勾了 `keepRuleSources` 时才算，因为上游此时才生效）。

两处呈现：

- 首屏加载完成后弹一次 Snackbar：`原始清单 812 条，显示 269 个频道 · 隐藏规则已应用：删除 36 个分组、隐藏 605 个频道、名字屏蔽 28 条`。**同一条规则只弹一次**——签名（各条数拼接）存进 `node_playlist_rules` 偏好，条数变了才再弹；每次开机都念一遍等于没念
- 「聚合服务状态」页常驻一行「隐藏规则」，随时可查，副标题说明去管理台「已隐藏」恢复

「原始清单」数的是 `interface.txt`（规则生效**前**），「显示」数的是 App 解析出来的最终频道数（已过隐藏规则、相似合并、本 App 自己的隐藏）。两个数字分开报，不把差额全算在规则头上。


### 端口仲裁

默认 1905，和上游 `akiralereal/iptv` 一致。但盒子上很可能已经有一份占着这个端口，撞了就是 `EADDRINUSE` → 无限重启 → 界面上一直转圈。

`NodePort.resolve()` 的顺序：`system-config.json` 里配的端口 → 上次用过的端口 → 1905 → 向上扫到 1935 取第一个能 bind 的。结论同时写进 `filesDir/node-port.txt` 和 `system-config.json`，保证 Kotlin 侧拼出来的订阅地址（`http://127.0.0.1:<port>/interface.m3u`）和 Node 实际监听的是同一个。

UI 进程用 `force=false`（有结论就沿用，避免把「正在运行的自己」误判成冲突），服务进程每次拉起用 `force=true` 重新验证。

### 播放内核

内置服务的频道地址是本机裸 ID（`http://127.0.0.1:1905/608807420`），真实流要 302 之后才是 `.m3u8`。Media3 按 URL 后缀选媒体源，认不出这种地址会当成渐进媒体解析，报 `None of the available extractors could read the stream`。

现在两条路都通了：

- `Media3VideoPlayer` 对「回环地址 + 纯数字路径」强制 `C.CONTENT_TYPE_HLS`，Media3 用 HlsMediaSource 跟随 302
- **默认仍是 IJK**（ffmpeg 系，实测在这台盒子上硬解稳定）。想用 Media3 可以在设置 › 播放里切换

### 电视上的频道管理

聚合源动辄上千个频道，所以除了「频道分组管理」（整组隐藏），还加了「隐藏频道」：列出全量频道，遥控器勾选即隐藏。规则三种写法：

| 写法 | 含义 |
|---|---|
| `=CCTV-1` | 精确名（勾选隐藏时自动写入这种） |
| `re:^CCTV-\d+$` | 正则匹配 |
| `购物` | 包含匹配，用来批量筛关键词 |

正则写错不会让规则失效——编译失败会退回「包含」判断。规则会随云同步/本机备份一起导出导入。

### 影视 / 番剧（点播）

- **电视剧 / 电影**：豆瓣移动端推荐（`m.douban.com/rexxar/api/v2`）出海报列表与详情。
- **番剧**：Bangumi 公开接口（`api.bgm.tv`，无需登录）——新番时间表 `/calendar` 按放送星期筛选，排行榜 `/v0/subjects?type=2&sort=rank`，详情 `/v0/subjects/{id}`（简介、集数、staff）。条目 id 带 `bgm:` 前缀，旧豆瓣番剧历史仍可打开。
- **番剧加密直连（ECH）**：`api.bgm.tv` / `lain.bgm.tv` 在部分网络被 DNS 污染或明文 SNI 阻断。应用内置 Conscrypt（`org.conscrypt:conscrypt-android:2.7.0`）ECH 客户端：不查系统 DNS，直连 Cloudflare 边缘 IP；TLS 外层只露 `cloudflare-ech.com`，真实域名藏在加密 ECH 内层；ECH 配置内置一份并经 `dns.alidns.com` / `doh.360.cn` 等 DoH 按需刷新，握手被拒时自动换配置重试；证书仍按真实域名用系统 CA 校验。ECH 失败的请求自动回退普通直连；旧版接口返回的 `http://lain.bgm.tv` 封面统一升为 https 后走 ECH。
- **播放源**：TVBox 配置里的采集站（type 0/1）+ 9 个内置 CMS 采集源；用条目中文名、日文原名与别名依次去各站 `ac=detail&wd=` 搜索，按「标题匹配 > 年份接近 > 直链比例 > 源顺序」打分取前 5 个候选。详情页可「换源 / 换线路」，播放失败自动沿候选换源，播完自动下一集。
- 代码入口：`VodCatalog`（目录门面）→ `BangumiRepository` / `DoubanRepository`；Bangumi 传输层 `core/data/.../network/BangumiEch.kt`；播放源 `TvBoxVodRepository` + `VodCmsRepository` + `VodPlaybackResolver`；页面 `VodListScreen` / `VodDetailScreen` / `VodPlayerScreen`。

## 网络与兼容

电视遥控器敲不了字，所以需要填字符串的三项统一放到一张小网页上：手机上打开 `http://<电视IP>:10481/node`（电视上路径：设置 › 应用 › 进阶设置，点一下会把地址推给浏览器或显示出来）。

| 项 | 作用 | 生效方式 |
|---|---|---|
| **出站代理** | 写进聚合服务的 `system-config.json` 的 `proxy`，供海外源、YouTube、「经代理转发」的自定义源使用 | 重启聚合服务 |
| **流类型规则** | 一行一条 `hls <正则>` / `ts <正则>`，命中则让 Media3 跳过「按后缀猜格式」 | 下次换台 |
| **订阅兼容模式** | 决定内置订阅下发的地址形态：标准 / `?relay=1`（地址带 `.m3u8`）/ `?relay=2`（连分片转发） | 立即重排订阅 |
| **更新源 / 仓库 / 加速前缀** | 「检查更新」读哪个地址、关于页显示哪个仓库、下载更新包时拼什么加速前缀 | 下次检查更新 |

这三项留空就是「没有这个功能」，不会像以前那样点了必报错：更新源留空则启动完全不检查，仓库留空则关于页不显示该条目，加速前缀留空则直连。

三者的实现位置：

- 代理 —— `NodeConfig.writeProxy()` 只改 `system-config.json` 的 `proxy` 一个键，其余原样保留；空值不写，服务端管理台里填过的配置不会被覆盖。填 `socks5h://` 时域名交给代理解析，可绕开本地 DNS 污染（这比在 App 里做自定义 DNS 更彻底：DNS 是服务端取流时才需要，播放端只连本机）
- 流类型规则 —— `MediaStreamRules` + `Media3VideoPlayer.getMediaSource()`：命中 `hls` → `CONTENT_TYPE_HLS`，命中 `ts` → `CONTENT_TYPE_OTHER`（渐进式，由 extractor 嗅探）
- 订阅兼容模式 —— `NodeStatus.m3uQuery` 拼到 `http://127.0.0.1:<port>/interface.m3u` 后面。上游只对咪咕这类裸 ID 地址改写（`/608807420` → `/relay/608807420.m3u8`），所以这项**只影响导出给第三方播放器的场景**，本 App 自己播用「标准」最快

### 访问控制

设置服务（`10481`）能改配置、读写私有文件、装 APK，原先只靠「在同一个局域网」这层物理隔绝。现在所有 `/api/*` 与三个页面入口都要令牌：

| 项 | 说明 |
|---|---|
| 令牌 | 16 位十六进制（64 bit 随机），首次使用时生成，存在 `files/access-token.txt`，重启/升级不变 |
| 页面入口 | `http://<ip>:10481/node?t=<令牌>`；首次打开后服务端换成 Cookie，之后同源请求自动带上 |
| 接口 | 请求头 `X-Auth-Token`、查询串 `?t=`、Cookie 三选一 |
| 文件读写 | `/api/file/content` 的 `path` 必须落在 `files/` 或 `cache/` 内；`..`、软链接会先解成 canonicalPath 再判 |
| 拿令牌 | 「数据推送」页直接显示；「设置 › 应用 › 进阶设置」里的地址也带好了；没带令牌时页面会给一个粘贴框 |

落点在 `HttpServer.kt` 的 `getGuarded` / `postGuarded` / `gatePage` / `safeTarget`，令牌本身在 `AccessToken.kt`。**加新接口时走 `getGuarded`，别直接写 `server.get("/api/...")`。**

## 构建

```bash
# 0. 依赖（约 150MB，只需一次）
bash scripts/fetch-deps.sh

# 1. 编译
export ANDROID_HOME=/path/to/android-sdk   # 需要 platform 36 + build-tools 36 + NDK 27.2.12479018 + cmake 3.22.1
./gradlew :tv:assembleOriginalRelease
# 产物：tv/build/outputs/apk/original/release/
```

没有本地环境就用 GitHub Actions（`.github/workflows/build.yml`），推 tag 自动出包。

## 兼容性

见 [COMPATIBILITY.md](COMPATIBILITY.md)。要点：

- **Android 6.0 (API 23) 起**。上游 Compose UI 最低 21，但 nodejs-mobile 运行时要求 22+，且实测 23 以下风险高
- **Android 4.x 不可行**：Compose 最低 API 21，Node 18 的运行时也不支持
- **32/64 位都支持**：`armeabi-v7a` + `arm64-v8a`，产物分别出包
- **TV / 手机**：上游 3.x 的 UI 按屏幕尺寸自适应（手机/平板/折叠/双屏/TV 五套布局），同一个 APK 都覆盖
- **iOS / Windows**：本 APK 不覆盖。后端本身是可移植的 Node 工程，见下文

## 实测记录

设备：**当贝 B3 Pro（DBB3 Pro）**，Android 9 / API 28，内核 `armv7l`，`abilist=armeabi-v7a`（纯 32 位系统，只能装 v7a 包）。

| 项目 | 结果 |
|---|---|
| 安装 | ✅ v7a 包 83MB，`install` 5 秒 |
| 运行时 | ✅ `libnode.so` 加载正常，`:node` 进程独立运行 |
| 首启解包 | ✅ 2495 个文件，约 300ms |
| 首轮抓源 | ✅ 116 秒，977 个频道 |
| M3U / EPG | ✅ `/interface.m3u` 977 条，`/playback.xml` 5.5MB |
| App 拉订阅 | ✅ okhttp 成功拉到内置源并解析出频道列表 |
| 播放 | ✅ IJK 拉 HLS 分片，`amlogic.hevc.decoder` 硬解 + `google.aac.decoder` |
| 端口仲裁 | ✅ 1905 被占时自动选 1906，订阅地址同步切换 |

两个实测踩到的坑（已修）：

1. **UI 进程看不到 `:node` 进程的就绪标记**。`NodeStatus` 是进程内状态，主进程永远读到 `STOPPED`，会白等到超时。改成查「频道表文件已生成 + 端口可连」。
2. **用 HTTP 轮询探测就绪会 OOM**。32 位进程堆上限 256MB，反复建连接读响应体实测 2 秒涨 24MB，一路涨到 256MB 崩溃。改成读文件 + 一次 TCP 连接，并给 App 开了 `largeHeap`。

## 关于 iOS / Windows

这个仓库只做 Android。原因很直接：前端是 Kotlin + Compose，跨不到 iOS/Windows。

如果一定要别的平台，两条路：

1. **Windows / macOS / Linux**：直接用官方 Docker 或 `node app.js`，播放器用任意 M3U 客户端 —— 桌面端本来就不缺 Node 环境
2. **iOS**：需要另做一个原生外壳（nodejs-mobile 有 iOS 版预编译库），前端得用 SwiftUI/Flutter 重写，不在本仓库范围

## 许可证（重要）

合并结果**整体 GPL-3.0** —— 因为聚合服务是 GPL-3.0，与 MIT 组合后必须按 GPL 分发。

| 组件 | 许可 |
|---|---|
| akiralereal/iptv（后端） | **GPL-3.0** |
| 天光云影 mytv-android（前端） | MIT |
| nodejs-mobile / Node.js | MIT |
| 本项目新增代码 | GPL-3.0 |

详见 [NOTICE.md](NOTICE.md)。**二次分发必须开源，且需保留上述署名。**

## 已知限制

- 聚合服务里依赖 Chromium 的抓取模块（广东台电台、部分 session 类源）在 Android 上不可用 —— 没有 Chromium 二进制
- 依赖 `python3` / `ffmpeg` CLI 的功能（部分电台转发）同样不可用
- `libnode.so` 约 60MB，加源码后 APK 约 90–110MB，安装占用更大
- 首次启动需要 1–3 分钟完成首轮抓源
- 服务默认绑定 `0.0.0.0:1905`，同网段可访问管理后台。**建议在设置里给后台加访问密码**（`/<密码>/admin`）

## 致谢

- [yaoxieyoulei](https://github.com/yaoxieyoulei/mytv-android) — 天光云影 / mytv-android，MIT
- [aaa1115910](https://github.com/aaa1115910/bv) — 部分 UI 代码，MIT
- [akiralereal](https://github.com/akiralereal/iptv) — 聚合服务，GPL-3.0
- [Janea Systems](https://github.com/nodejs-mobile/nodejs-mobile) — Node.js for Mobile Apps，MIT
