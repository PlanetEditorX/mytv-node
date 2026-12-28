# NOTICE / 第三方组件声明

本项目是以下作品的组合衍生，**整体按 GPL-3.0 分发**。

## 1. 天光云影 / mytv-android（前端）

- 上游：https://github.com/yaoxieyoulei/mytv-android （分支 `feature/ui`，快照 commit `00893f8`）
- 许可：MIT License, Copyright (c) 2020-PRESENT yaoxieyoulei
- 使用范围：`core/`、`tv/`、`mobile/`、`allinone/`、`ijkplayer-java/`、`gradle/` 及构建脚本，原样引入
- 另含 [aaa1115910/bv](https://github.com/aaa1115910/bv) 的部分代码：MIT License, Copyright (c) 2022 aaa1115910

MIT 原文见 `LICENSE_MIT_UPSTREAM`。本项目对上述代码的修改已在 git 历史中标注。

## 2. 聚合引擎（第三方 Node.js 服务端，用户自行导入）

- 1.0.178 起，**APK 不再包含任何第三方服务端源码**，也不再随包分发可播放内容。
- APK 仅打包该引擎所需的 `node_modules` 依赖树（`assets/node-deps.zip`），各依赖按其自身 LICENSE 授权；
  具体依赖清单由 `third_party/iptv-project/package.json` 与 `package-lock.json` 固定，可用 `scripts/fetch-deps.sh` 复现。
- 服务端源码由用户在应用内导入（本地 zip 或仓库地址），导入后运行在设备本机；
  该源码的许可证与源码提供义务由提供该源码的第三方/用户承担，本项目不代为分发。
- 本项目自身仍按 GPL-3.0 分发；前端（mytv-android，MIT）等其余组件的声明见下。

## 3. Node.js for Mobile Apps（运行时）

- 上游：https://github.com/nodejs-mobile/nodejs-mobile （v18.20.4）
- 许可：MIT License（Node.js 本体亦为 MIT，另含 OpenSSL/IANA 等第三方条款，见其 LICENSE）
- 使用范围：`bin/{arm64-v8a,armeabi-v7a}/libnode.so` 预编译产物，随 APK 打包
- JNI 桥 `node-service/src/main/cpp/nodejni.cpp` 参考 nodejs-mobile-cordova 的 `native-lib.cpp`（MIT, Janea Systems）重写

## 4. 其他

| 组件 | 许可 |
|---|---|
| AndroidX / Jetpack Compose / Media3 | Apache-2.0 |
| GSYVideoPlayer / ijkplayer | Apache-2.0 / LGPL-2.1 |
| Sentry Android SDK | MIT（本项目默认未配置 DSN，不上报） |
| okhttp / okio | Apache-2.0 |

## 免责

本项目只提供播放器与源聚合的技术封装，不托管、不分发任何音视频内容。聚合结果来自互联网上公开可访问的地址，
"可访问"不等于"已获授权"，请在合法范围内使用。
