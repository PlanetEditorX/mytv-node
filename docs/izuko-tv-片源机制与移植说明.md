# izuko-tv 片源机制与 mytv-node 移植说明

> 分析对象：`GrahamZen/izuko-tv`（Animeko 的 Android TV fork，AGPL-3.0），
> 本地参考副本：`C:/Users/DearX/WorkBuddy/spaces/2026_12_16_11-44-24/_ref_izuko`。
> 记录日期：2026-12-18。

## 结论先行

izuko-tv **不是**靠苹果 CMS 采集站（TVBox 那套 `api?ac=detail&wd=`）找片源的。
它的元数据来自 Bangumi，播放资源来自 Animeko 的 `MediaSource` 多源框架，
默认下发一份**订阅源清单**，里面是网页 CSS 选择器规则、JSON API 规则、BT RSS 与网盘分享搜索。
mytv-node 之前只搜采集站，所以「同一个设备同一个网络、源 app 能匹配到而 mytv 匹配不到」
是**两个完全不同的片源池**造成的，不是网络问题。

## 1. izuko-tv 的视频源到底是什么

### 1.1 元数据层（不是片源）

| 用途 | 接口 | 说明 |
|---|---|---|
| 番剧信息 / 放送日历 | `api.bgm.tv/calendar`、`/v0/subjects`、`/v0/search/subjects` | 只提供标题、别名、评分、集数，不提供 mp4 |
| 标题匹配 | `SelectorNameRules` + `searchUseSubjectNamesCount` | 用中文名、日文原名、别名分别搜多个源 |

### 1.2 片源层（`datasource/` 模块）

| 类型 (factoryId) | 实现 | 数据来源 | mytv-node 可否直接复用 |
|---|---|---|---|
| `web-selector` | `datasource/web/web-base` | 抓 HTML + CSS 选择器解析搜索结果、选集、m3u8 嵌套链接 | 否（需一整套选择器运行时） |
| `rule` | `app-data/.../mediasource/rule/` | 三段式规则（搜索/详情/播放），可直接指向 JSON API | **部分可以**（见 §3） |
| `json-api` | `JsonApiMediaSource` | 模板化请求 + JSONPath，如稀饭动漫 `api.xifanacg.com` | 否（需鉴权） |
| `rss` | `datasource/bt/dmhy`、`bt/mikan` | BT 种子 RSS（动漫花园 / Mikan / AniBT） | 否（需 BT 下载器） |
| `cloud-drive` | `datasource/ikaros` + 网盘 | 夸克网盘分享搜索（「夸克动画合集」「玩偶」「闪电」等） | 否（需网盘登录） |
| `jellyfin` / `emby` | `datasource/jellyfin` | 自建媒体库 | 否 |
| `bangumi` | `datasource/bangumi` | 只做元数据与观看记录 | 已在 1.0.71 移植 |

### 1.3 默认下发的源清单（关键数据来源）

izuko 在 `BundledSubscriptions.kt` 里写死了一条**默认订阅**：

```
https://raw.githubusercontent.com/weixianweide/sources/main/subscription.json
```

这条订阅的实际内容（2026-12-18 抓取）包含：

| 源名 | factoryId | 站点 / 接口 |
|---|---|---|
| 夸克网盘 | `cloud-drive` | `pan.quark.cn` |
| 夸克动画合集 / 玩偶 / 飞快 / 蜡笔 / 闪电 / 二小 / PanSou | `cloud-drive-share-search` | 网盘分享聚合 |
| 吐槽弹幕网 | `rule` | `tuicaodanmaku.com` 搜索规则 |
| 稀饭动漫 | `json-api` | `api.xifanacg.com/rest/v1/rpc/*`（需鉴权） |
| 海星动漫 | `web-selector` | `haixingdmx.com` |
| hanime1_1080p / 720p | `web-selector` | `hanime1.me` |
| wedm | `web-selector` | `vdm5.com` |
| girigiri愛動漫 | `rule` | `m3u8.girigirilove.com/api.php/Vod/get_list` / `get_detail` |
| AniBT | `rss` | `anibt.net/rss/magnets.xml` |
| ANi (直链) | `rss` | `resources.ani.rip` |
| 樱花动漫 | `web-selector` | `yinghuazz.com` |

上游 Animeko 的原默认订阅 `https://sub.creamycake.org/v1/css1.json` 已被 izuko 标记为
`retiredUrls`（不再默认给），但仍在线，内容同为 `web-selector` 清单（稀饭动漫、AGE、
girigiri 等）。

仓库根目录还内置一份静态快照 `kazumi-sources.json`（13 个站，由 KazumiRules 转换）：
7sefun、AGE、DM84(dmbus)、LMM、MXdm、akianime、baimao、dalvdm、giriGiriLove、
gugu3、mgnacg、mutefun、xfdmneo。每个条目是 CSS 选择器配置（搜索页 / 详情页 /
`matchVideo` 提取 m3u8），**没有可调用的 JSON 接口**。

### 1.4 为什么 mytv-node 匹配不到

| 维度 | izuko-tv | mytv-node（移植前） |
|---|---|---|
| 片源池 | 网页选择器 13+ 站 + 网盘 + BT + JSON API | 9 个苹果 CMS 聚合站 + 用户 TVBox 配置里的 CMS |
| 冷门番覆盖 | 网盘/BT 聚合，几乎总能搜到 | 采集站没收录就搜不到 |
| 标题匹配 | 中文/日文/别名多轮 + `searchRemoveSpecial` | 中文名为主，别名只在分数不足时补搜 |
| 视频链接 | 从网页嵌套链接提取真实 m3u8 | CMS 直接给 `vod_play_url` |

实测例：在 190 上 `curl` 这 13 个 Kazumi 站的 `api.php/provide/vod/` 几乎全部返回
`closed` / 403 / 404 —— 说明它们只能走 HTML 选择器，不能当 CMS 站塞进 mytv-node。

## 2. 本次移植做了什么（1.0.74）

**唯一能无损耗复用的是 girigiri 的 `rule` 源**：它的 `get_detail` 直接返回苹果 CMS 同构的
`vod_play_from` / `vod_play_url`，且自带繁体/简体两条线路，冷门番覆盖好。

改动：

| 文件 | 改动 |
|---|---|
| `core/data/.../entities/vod/VodCmsModels.kt` | `VodSource` 加 `apiKind`，`BUILTIN_VOD_CMS_SOURCES` 加「girigiri爱动漫」 |
| `core/data/.../repositories/vod/TvBoxVodRepository.kt` | `Site` 带 `apiKind`；`directApi` 分支用源名称 |
| `core/data/.../repositories/vod/VodCmsRepository.kt` | `search` / `detail` 按 `apiKind` 分流；新增 `girigiriSearch` / `girigiriDetail` 解析 `info.rows` / `info`；`probeCms` 协议感知 |

验证（190 侧 curl）：

```
GET /api.php/Vod/get_list?vod_name=葬送的芙莉莲&limit=3&offset=0
→ {"code":1,...,"info":{"total":2,"rows":[{vod_id:26879,vod_name:"葬送的芙莉莲 第二季",...}]}}

GET /api.php/Vod/get_detail?vod_id=26879
→ info.vod_play_from = "girigiri$$$girigiri_jp"
  info.vod_play_url  = "第1集$https://...m3u8#...$$$第1集$https://...m3u8#..."
```

### 2.1 设备侧可达性结论（1.0.82）

- `m3u8.girigirilove.com` 无 `HTTPS(type=65)` 记录，且解析到非 Cloudflare CDN，**ECH 无法套用**（不是配置问题，是服务端不支持）。
- 11 号机系统 TLS 与 Conscrypt 均报 `SSL handshake aborted: Connection reset by peer`；换 IP、HTTP/1.1 无效。
- 只读公共反代 `api.allorigins.win`、`r.jina.ai` 在设备侧均 timeout（190 侧正常）。
- 处理：未配 `VOD_PROXY_URL` 时「girigiri爱动漫」默认关闭；配置点播代理（管理页 `/configs` → 点播出站代理，支持 http/socks5h）后该源自动启用，`GirigiriTransport` 直接走代理，不再尝试公共反代。

**未移植**（成本高、收益低，保持记录）：网盘分享搜索需要登录态；BT RSS 需要BT下载器；
其余 12 个 Kazumi CSS 源需要选择器运行时（要引入 JS DOM 解析 + 反爬，超出本轮范围）。

## 3. 播放页设置（参考 izuko-tv）

izuko 播放器覆盖层提供的能力里，mytv-node 现有内核能直接支撑的已加入播放页：

| 能力 | izuko 位置 | mytv-node 1.0.74 |
|---|---|---|
| OSD 空闲自动隐藏 | `TvPlayerOverlayState.kt` 5s `hideAll()` | 4s，`isPlaying` 作 effect key（见下） |
| 快速换源 | 数据源侧边抽屉 | 上键打开设置 →「片源」左右切上/下一条线路 |
| 倍速 | 播放器下拉「倍速」 | 设置→倍速 0.75/1/1.25/1.5/2x |
| 画面比例 | 播放器下拉「比例」 | 设置→画面 6 档（原始/填充/裁剪/4:3/16:9/2.35:1） |
| 音轨/字幕 | 播放器下拉 | 设置→音轨/字幕，按内核 metadata 列表切换 |
| 快进步长 | 拖拽预览 | 设置→快进步长 5/10/30/60 秒 |
| 跳过 OP/ED | OP/ED 跳过按钮 | 未移植（无章节元数据） |
| 弹幕 | danmaku 模块 | 未移植（直播内核无弹幕渲染） |

## 4. OSD 自动隐藏失效根因与修复

**根因**：1.0.73 的实现是

```kotlin
LaunchedEffect(controlsHideToken) {
    delay(4_000)
    if (playerState.isPlaying) { controlsVisible = false; seekHint = null }
}
```

`delay` 结束时如果视频仍在 buffering（`isPlaying == false`），判断为假就直接结束；
之后没有任何 `controlsHideToken` 变化来重新触发，OSD 于是永远显示。
实机表现正是「点击播放后一直显示」。

**修复**：把 `playerState.isPlaying` 也作为 `LaunchedEffect` 的 key（对应 izuko 的
`playWhenReady`），并在进入时判断：未播放直接返回、不启动计时；`isPlaying` 变 true 会
重启 effect，4s 后收起。暂停时不收（izuko 同款语义），任意按键通过 token 重置计时。

```kotlin
LaunchedEffect(controlsHideToken, playerState.isPlaying) {
    if (!playerState.isPlaying) return@LaunchedEffect
    delay(OSD_HIDE_DELAY_MS)
    controlsVisible = false
    seekHint = null
}
```
