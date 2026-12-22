# AI Bridge（v1）

设备内 HttpServer（默认 `:10481`）新增语义接口，用于 AI/脚本读取直播状态并控制播放。
鉴权沿用现有令牌：`X-Auth-Token` 请求头、`?t=` 查询参数或 Cookie。

## GET `/v1/state`

```json
{
  "page": "live",
  "channel": {"id": "CCTV13", "name": "CCTV-13 新闻", "no": "13", "group": ""},
  "line": {"index": 1, "total": 9, "url": "http://..."},
  "playback": {"playing": true, "buffering": false, "positionMs": 36093, "durationMs": 0},
  "video": {"width": 1920, "height": 1080},
  "epg": {"now": "东方时空", "next": "新闻联播"}
}
```

## GET `/v1/ui/tree`

返回 `{nodes:[{id,role,text,focused}]}`：`page.live`、`nav.channels`、`channel.<标准名>`（最多 200 个）。
当前 `focused` 仅对当前频道为 true；完整焦点树后续补。

## POST `/v1/actions`

```json
{"action":"play","args":{"channel":"CCTV1"}}
{"action":"play","args":{"index":13}}
{"action":"next"}
{"action":"prev"}
{"action":"switchLine","args":{"index":1}}
{"action":"pause"} / {"action":"resume"} / {"action":"togglePause"}
{"action":"channels","args":{"open":true}}
{"action":"x5Status"}
{"action":"x5InstallLocal","args":{"path":"/sdcard/Android/data/com.mytvnode.app/files/x5core.apk","version":46270}}
{"action":"x5Download","args":{"url":"http://<host>/x5core.apk"}}
{"action":"x5Clear"}
```

返回 `{"ok":true,"action":"next"}`；失败返回 `{"ok":false,"error":"..."}`。

`x5Status` 返回 `{installedVersion, ready, phase, message, lastSource, candidates}`；
`x5Download` 不填 `url` 时按候选链自动下载（构建注入直链 → 管理台 `webviewCoreUrls` 多条 →
仓库内置地址 → 腾讯 TBS 下发），`lastSource` 记录实际成功的那条。
`/v1/state.playback.playing/positionMs` 由页面 `<video>` 轮询回传（每 1s），
所以网页线路现在也能被看门狗与冒烟脚本断言。

## 实现位置

- `tv/.../ai/AiBridge.kt`：状态/UI/动作提供者注册与异常兜底。
- `tv/.../ui/screensold/main/components/MainContent.kt`：注册直播状态与动作。
- `tv/.../utlis/HttpServer.kt`：`/v1/state`、`/v1/ui/tree`、`/v1/actions`（复用 `getGuarded/postGuarded`）。

## 可观测指标与事件

`/v1/state` 额外返回：

```json
"supervisor": {"lineSwitches":0,"failures":0,"watchdogTriggers":0,"recoveries":1,"lastStallMs":0,"events":1}
```

- `watchdog`：播放中 position 连续 8s 不前进记为卡死（`lastStallMs`），自动触发换线并计数。
- `error` / `interrupt` 事件计入 `failures`；自动换线计入 `lineSwitches`；播放就绪计入 `recoveries`。
- `GET /v1/events?sinceSeq=0&limit=100` 返回最近事件环（最多 200 条）：
  `{seq, events:[{seq,ts,type,channel,line,message}]}`。

## EPG 多源健康度

`/v1/state.epgHealth`：

```json
{"warning":"EPG 源时区 +09:00 与设备 +08:00 不一致，节目时间可能偏移",
 "okCount":2,"failedCount":0,
 "sources":[{"name":"...","url":"...","ok":true,"channels":1,"programmes":1,"offsetMinutes":540,"error":null}]}
```

- 加载 `Configs.epgSourceList`（当前源优先），并行拉取；单源失败只记 `failedCount`，成功源继续合并。
- 合并规则：同频道按开始时间去重（高优先级源优先），重叠节目丢弃后出现条目。
- `offsetMinutes` 从源 XML 缓存头部识别；与设备时区不一致时给出 `warning`。

## 诊断包与聚合服务热更新

- `GET /v1/diagnostics/bundle`：下载 zip（`meta.json` / `state.json` / `ui-tree.json` /
  `events.json` / `epg-health.json` / `node-runtime.txt`），响应头含 `X-Digest-Sha256`。
- `POST /v1/actions {"action":"nodeUpdate","args":{"url":"...zip","sha256":"..."}}`：
  下载项目源码 zip（不含 `node_modules`），校验 sha256 后覆盖 `filesDir/node-project`，
  保留 `node_modules`，重启 `:node`；返回 `{"ok":true,"updated":true}`。

## 冒烟回归

```bash
# 设备需在前台直播页；token 见 files/access-token.txt
MYTVNODE_BASE=http://192.168.1.11:10481 MYTVNODE_TOKEN=<token> node tools/ai-smoke/run.mjs
```

覆盖 9 项：state、ui-tree、events、EPG 健康度、supervisor 指标、pause/resume、换台、
诊断包下载、nodeUpdate 参数校验。真机最近一次：9/9 通过。