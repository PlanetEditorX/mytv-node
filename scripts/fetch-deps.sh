#!/usr/bin/env bash
# 准备构建依赖：Node 运行时 + 聚合服务源码
# 用法： bash scripts/fetch-deps.sh [--ref main]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TP="$ROOT/third_party"
NODE_VER="18.20.4"
IPTV_REPO="https://github.com/akiralereal/iptv"
REF="main"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --ref) REF="$2"; shift 2 ;;
    *) echo "未知参数: $1"; exit 1 ;;
  esac
done

mkdir -p "$TP"

# ---------------------------------------------------------------- 1. Node 运行时
if [[ ! -f "$TP/nodejs-mobile/bin/arm64-v8a/libnode.so" ]]; then
  echo "==> 下载 nodejs-mobile v$NODE_VER (MIT)"
  URL="https://github.com/nodejs-mobile/nodejs-mobile/releases/download/v$NODE_VER/nodejs-mobile-v$NODE_VER-android.zip"
  curl -fL --retry 3 -o "$TP/nodejs-mobile.zip" "$URL"
  rm -rf "$TP/nodejs-mobile"
  mkdir -p "$TP/nodejs-mobile"
  unzip -q "$TP/nodejs-mobile.zip" -d "$TP/nodejs-mobile"
  rm -f "$TP/nodejs-mobile.zip"
  echo "    libnode.so: $(du -sh "$TP/nodejs-mobile/bin" | cut -f1)"
else
  echo "==> nodejs-mobile 已存在，跳过"
fi

# ---------------------------------------------------------------- 2. 聚合服务源码
if [[ ! -f "$TP/iptv-project/app.js" ]]; then
  echo "==> 拉取 akiralereal/iptv @ $REF (GPL-3.0)"
  curl -fL --retry 3 -o "$TP/iptv.zip" "$IPTV_REPO/archive/refs/heads/$REF.zip"
  rm -rf "$TP/iptv-project" "$TP/iptv-src"
  mkdir -p "$TP/iptv-src"
  unzip -q "$TP/iptv.zip" -d "$TP/iptv-src"
  mv "$TP"/iptv-src/* "$TP/iptv-project"
  rm -rf "$TP/iptv-src" "$TP/iptv.zip"

  echo "==> 安装生产依赖（跳过 puppeteer 的 Chromium 下载，Android 上无浏览器）"
  ( cd "$TP/iptv-project" \
    && PUPPETEER_SKIP_DOWNLOAD=1 PUPPETEER_SKIP_CHROMIUM_DOWNLOAD=1 \
       npm install --omit=dev --no-audit --no-fund )
else
  echo "==> iptv-project 已存在，跳过"
fi

echo
echo "完成："
echo "  runtime : $TP/nodejs-mobile/bin/{arm64-v8a,armeabi-v7a}/libnode.so"
echo "  service : $TP/iptv-project ($(find "$TP/iptv-project" -name '*.js' | wc -l) js files)"
