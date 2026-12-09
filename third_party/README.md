# third_party —— 构建依赖（不入库）

这两个目录由 `scripts/fetch-deps.sh` 生成，已被 `.gitignore` 排除。

> **上游更新请走 `scripts/sync-upstream.sh <tag>`**，不要用 `fetch-deps.sh`：
> 后者是「从零准备构建环境」，会拉 `main` 的最新代码但**不重放 Android 兼容补丁**
> （内置 libnode 没有 ICU，上游几处 `\p{...}` 正则会在编译期抛 SyntaxError）。
> 完整流程与排查清单见 [docs/上游同步流程.md](../docs/上游同步流程.md)。
> 当前已同步的版本记录在 [UPSTREAM.json](UPSTREAM.json)。

| 目录 | 来源 | 许可 | 用途 |
|---|---|---|---|
| `nodejs-mobile/` | [nodejs-mobile v18.20.4](https://github.com/nodejs-mobile/nodejs-mobile/releases/tag/v18.20.4) | MIT | `bin/{arm64-v8a,armeabi-v7a}/libnode.so` + `include/node/*` 头文件 |
| `iptv-project/` | [akiralereal/iptv](https://github.com/akiralereal/iptv) | GPL-3.0 | 聚合服务源码 + `node_modules` + `bootstrap.mjs`（我们的启动垫片），构建时压成 `assets/nodejs-project.zip` |

## 手动准备（离线 / 复用现成产物）

```bash
mkdir -p third_party
# 1. Node 运行时
unzip nodejs-mobile-v18.20.4-android.zip -d third_party/nodejs-mobile
# 2. 聚合服务（必须带 node_modules，运行时没有 npm）
#    可以直接解包 iptv-player 的 assets/nodejs-project.zip 复用（版本已对齐）
unzip nodejs-project.zip -d third_party/iptv-project
```

> 复用 iptv-player 里的 `nodejs-project.zip` 是最稳的做法：它是作者验证过能在
> nodejs-mobile 18.20.4 上跑起来的那一份，含已裁剪的 `node_modules`。
