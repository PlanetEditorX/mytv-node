# Kazumi 动漫规则源评估（2026-12-20）

> 目标：把 [Predidit/KazumiRules](https://github.com/Predidit/KazumiRules) 的动漫站点做成本仓库的「动漫点播源」，
> 体验尽量接近 App 内直接播放（无感）。
>
> 结论：**评估后放弃并已回滚**（APK 1.0.138 不含任何 Kazumi 代码）。
> 本文记录已验证可行的部分、三条走不通的路及证据，避免重复投入。

## 1. 规则本身（可行）

规则是 XPath 网页抓取描述，非 CMS 接口：

```json
{ "api": 5, "type": "anime", "name": "AGE",
  "baseURL": "https://www.agedm.io/",
  "searchURL": "https://www.agedm.io/search?query=@keyword",
  "searchList": "//div[2]/div/section/div/div/div/div",
  "searchName": "//div/div[2]/h5/a",
  "searchResult": "//div/div[2]/h5/a",
  "chapterRoads": "//div[2]/div/section/div/div[2]/div[2]/div[2]/div",
  "chapterResult": "//ul/li/a",
  "useWebview": true }
```

已验证可行的实现方式（已删除，可参考）：

- **搜索 / 分集**：`OkHttp` 抓 HTML + `jsoup` + 自写 XPath 遍历（`//tag[n]`、`[@attr='v']`），
  不依赖 WebView 渲染。设备上 80 端口常不通，需自动升级 https。
- 实测结果：
  | 规则 | 搜索 | 分集 |
  |---|---|---|
  | AGE | 2 条 | 7 线路 × 10 集 |
  | DM84 | 2 条 | 3 线路 × 28 集（`parent::/following-sibling::` 轴退化为「节点下所有 `<a>`」）|
  | blbl | 2 条 | 28 集 |
  | 其余 12 条官方规则 | 0 | — |

## 2. 播放：三条死路（含证据）

### 路线 A：WebView 嗅探 m3u8（Kazumi 同款思路）
Kazumi 用 `flutter_inappwebview` 在所有 frame 注入脚本 + 拦网络取 m3u8，再交原生播放器。
在 Android 原生 WebView 上复刻失败：

### 路线 B：对齐本仓库既有「网页直播」实现
照搬 `WebViewScreen` 的配置（layerType、UA、`mediaPlaybackRequiresUserGesture=false`、
iframe 内查 `<video>`、样式全屏、自动 play、JavascriptInterface 上报）后仍拿不到 video。

### 路线 C：X5 内核 + 服务端解析 iframe + 全屏通道
- X5（TBS）能跑 JS：日志可见 `ArtPlayer 5.4.0` 初始化成功
- 用 `javap` 确认全屏回调签名 `IX5WebChromeClient.CustomViewCallback` 并接入 `onShowCustomView`
- `/kazumi/open` 在服务端解析出 iframe 地址后 302，使解析器页面成为顶层页面

仍然失败，三个设备级硬障碍：

```
# 1) 系统 WebView = Chromium 66（2018）
chromium: Uncaught SyntaxError: Unexpected token .   (hls.min.js)

# 2) X5 创建解码器失败
cr_MediaCodecBridge: Cannot start the media codec
android.media.MediaCodec$CodecException: start failed
  at MediaCodecBridgeBuilder.createVideoDecoder

# 3) 跨域 iframe + 懒创建 video
VodWebPlay: x5 video="none"     (播放器在 yyds.wuzhoupai.com:8443 的跨域 iframe 内)
```

补充：AGE 的播放本质是**第三方解析**，不是直链：
`api.agedm.io/v2/detail/<id>` → `player_jx = https://m3u8.wuzhoupai.com:8443/?url=` + `age_<token>`；
解析脚本 `khd_play_age_unzip.js` 575KB 全混淆、`khd_d.js` 106KB 含 CryptoJS/AES，无明文接口。

## 3. 为什么「开源」不等于「能直接搬」

- 开源的是 Flutter 客户端 + 规则仓库；播放能力依赖 `flutter_inappwebview` 的
  **全 frame 脚本注入** 与**新内核**，以及手机端正常的硬解。
- Android 原生 WebView 无法向跨域 iframe 注入脚本；本机内核实测为 Chromium 66 / X5 硬解失败。
- 要完全一致只能内嵌 Flutter 运行时（AGPL、体积大、TV 无触摸），成本不成比例。

## 4. 回滚与现状

- 所有改动已 `git checkout` 回滚，新增文件（`KazumiBridge.kt`、`VodWebPlayScreen.kt`）已删除；
- APK 重新出包 **1.0.138**（`APP_VERSION_CODE=100958`）并安装到 192.168.1.11；
- 验证：`/kazumi/*` 返回 404；点播源仍为「单仓聚合」；应用启动与播放正常。

## 5. 若将来仍要做动漫专源

按性价比排序：

1. **直接用公有 CMS/TVBox 源**（现有方案，零维护）；
2. **只做单站解析适配**（如 AGE）：逆向解析器协议，拿到 m3u8 交 IJK/ExoPlayer——
   与橘汁同类问题，预计 1~3 天且随站点更新失效；
3. 换取一台系统 WebView 较新的设备再评估 WebView 路线（≥ Chromium 100）。
