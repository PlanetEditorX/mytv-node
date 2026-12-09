# NOTICE / 第三方组件声明

本项目是以下作品的组合衍生，**整体按 GPL-3.0 分发**。

## 1. 天光云影 / mytv-android（前端）

- 上游：https://github.com/yaoxieyoulei/mytv-android （分支 `feature/ui`，快照 commit `00893f8`）
- 许可：MIT License, Copyright (c) 2020-PRESENT yaoxieyoulei
- 使用范围：`core/`、`tv/`、`mobile/`、`allinone/`、`ijkplayer-java/`、`gradle/` 及构建脚本，原样引入
- 另含 [aaa1115910/bv](https://github.com/aaa1115910/bv) 的部分代码：MIT License, Copyright (c) 2022 aaa1115910

MIT 原文见 `LICENSE_MIT_UPSTREAM`。本项目对上述代码的修改已在 git 历史中标注。

## 2. akiralereal/iptv（聚合服务 / 后端）

- 上游：https://github.com/akiralereal/iptv
- 许可：**GNU General Public License v3.0**
- 使用范围：整份 Node.js 工程以 `assets/nodejs-project.zip` 形式打包进 APK，运行时解包执行
- 该组件是 **copyleft 传染源**：与本项目结合后，整体分发必须遵循 GPL-3.0，并随二进制提供完整对应源码

为履行 GPL-3.0 的源码提供义务，本项目：

1. 完整源码公开在本仓库（含所有修改）
2. APK 内置的 `nodejs-project.zip` 即上游源码快照（含其 README / LICENSE / CHANGELOG），可在应用内导出
3. `scripts/fetch-deps.sh` 记录了确切的上游来源与 ref，可完整复现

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
