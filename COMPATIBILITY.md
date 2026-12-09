# 兼容性矩阵

## Android 版本

| 版本 | API | 状态 | 原因 |
|---|---|---|---|
| 4.0 – 4.4W | 14–20 | ❌ **不可行** | Jetpack Compose 最低 API 21；Node 18 运行时同样不支持 |
| 5.0 – 5.1 | 21–22 | ⚠️ 不保证 | Compose 勉强支持（21），但 nodejs-mobile 官方要求 22 起，Android 5.x 上 libnode 加载/ART 兼容性风险高，未测试 |
| **6.0 – 7.1** | **23–25** | ✅ 目标下限 | 与官方 mytv-android 发布包一致（`-sdk23-`），本项目实测基线 |
| 8.0 – 11 | 26–30 | ✅ | 上游主力支持区间 |
| 12 – 13 | 31–33 | ✅ | 需授予通知权限才能显示服务通知；后台启动前台服务受限，故**默认不做开机自启**，随 App 启动 |
| 14 – 16 | 34–36 | ✅ | targetSdk 36 |

> 结论：**Android 6.0 起**。要求 Android 4.x 不是"改个 minSdk"能解决的 —— 得把整个 Compose 前端换成 View 体系，并且自编译一个支持旧 ART 的 Node 运行时，属于另一个项目。

## CPU 架构

| ABI | 状态 | 说明 |
|---|---|---|
| `arm64-v8a` | ✅ 主推 | 现代电视盒子 / 手机，`libnode.so` 62MB |
| `armeabi-v7a` | ✅ 支持 | 老盒子，`libnode.so` 58MB；**ARM64 设备不要装这个包** |
| `x86` | ❌ | nodejs-mobile 无预编译库 |
| `x86_64` | ⚠️ 可加 | 有预编译库，适合模拟器调试，默认未开启（见 `node-service/build.gradle.kts` 的 `abiFilters`） |

判断设备该装哪个：设置页 → 关于 → 系统信息，或 `adb shell getprop ro.product.cpu.abi`。

## 形态

| 形态 | 模块 | 状态 |
|---|---|---|
| Android TV / 盒子 | `:tv` | ✅ 主目标，遥控器 / 焦点导航 |
| Android 手机 / 平板 | `:tv` | ✅ 同一个 APK。上游 3.x 的 UI 按屏幕尺寸自适应（手机/平板/折叠/双面屏/TV 五套布局），实测手机可用 |
| ~~`:mobile` 模块~~ | — | ⚠️ 上游留的空壳（110 行 MainActivity、无设置页/无播放链路），**不用它出包** |

## 平台

| 平台 | 状态 | 方案 |
|---|---|---|
| Android | ✅ 本仓库 | 一个 APK 全包 |
| Windows / macOS / Linux | ➖ 不在本仓库 | 官方 Docker 镜像，或直接 `node app.js`，播放器用任意 M3U 客户端 |
| iOS | ❌ 不在本仓库 | 前端是 Kotlin/Compose，无法复用；nodejs-mobile 有 iOS 预编译库，但需 SwiftUI/Flutter 重写前端 |

**为什么不做一个"全平台"方案**：后端（Node 服务）天然跨平台，瓶颈只在前端。Android 前端与 iOS/桌面前端没有共享代码的可能，硬做一个"跨平台壳"（Flutter/RN）等于把上游 235 个 Kotlin 文件的 UI 全部重写，收益远小于成本。

## 运行时约束

| 项 | 值 |
|---|---|
| Node.js | 18.20.4（nodejs-mobile 预编译，已 EOL，不接收安全更新） |
| 聚合服务 | akiralereal/iptv v5.14.0（版本与补丁清单见 `third_party/UPSTREAM.json`，用 `scripts/sync-upstream.sh` 升级） |
| 端口 | 1905（与 Docker 版一致，可在服务配置里改） |
| 数据目录 | `filesDir/iptv-data`（`mdataDir` 环境变量） |
| 不可用能力 | puppeteer/Chromium 相关抓取、`python3`/`ffmpeg` CLI 依赖的功能 |
