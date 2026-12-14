#!/usr/bin/env bash
set -euo pipefail

# 在 Ubuntu 22.04 基线环境下从固定 tag 构建仅音频的精简 libmpv.so.2
MPV_VERSION="${MPV_VERSION:-v0.36.0}"
OUT_DIR="${1:-}"
WORK_DIR="${2:-$(mktemp -d)}"

if [ -z "$OUT_DIR" ]; then
  echo "用法: $0 <输出目录> [工作目录]" >&2
  exit 1
fi

mkdir -p "$OUT_DIR" "$WORK_DIR"
SRC_DIR="${WORK_DIR}/mpv-${MPV_VERSION}"
BUILD_DIR="${WORK_DIR}/build-${MPV_VERSION}"

if [ ! -d "$SRC_DIR/.git" ]; then
  git clone --depth 1 --branch "$MPV_VERSION" https://github.com/mpv-player/mpv.git "$SRC_DIR"
fi

# 仅保留 libmpv 与音频后端（pipewire/pulse/alsa），关闭视频输出、脚本与 GUI 组件
meson setup "$BUILD_DIR" "$SRC_DIR" \
  --buildtype=release \
  -Dlibmpv=true \
  -Dcplayer=false \
  -Dtests=false \
  -Dmanpage-build=disabled \
  -Dhtml-build=disabled \
  -Dpdf-build=disabled \
  -Dlua=disabled \
  -Djavascript=disabled \
  -Dlibarchive=disabled \
  -Dlibbluray=disabled \
  -Ddvdnav=disabled \
  -Dcdda=disabled \
  -Dvapoursynth=disabled \
  -Duchardet=disabled \
  -Dlcms2=disabled \
  -Drubberband=disabled \
  -Dlibass=disabled \
  -Dplain-gl=disabled \
  -Dgl=disabled \
  -Dvulkan=disabled \
  -Dx11=disabled \
  -Dwayland=disabled \
  -Ddrm=disabled \
  -Dvaapi=disabled \
  -Dvdpau=disabled \
  -Dlibplacebo=disabled \
  -Dpulse=enabled \
  -Dalsa=enabled \
  -Dpipewire=enabled \
  -Djack=disabled \
  -Dsdl2=disabled \
  -Dopenal=disabled \
  -Doss-audio=disabled

meson compile -C "$BUILD_DIR"

cp -a "${BUILD_DIR}"/libmpv.so.2* "$OUT_DIR/"
ls -lh "$OUT_DIR"
