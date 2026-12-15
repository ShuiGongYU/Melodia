#!/bin/bash
set -euo pipefail

downloads=$1
icon=$2
out=$3
if [[ $(uname -m) != arm64 ]]; then
    echo "当前仅支持 Apple Silicon" >&2
    exit 1
fi

# media-kit/libmpv-darwin-build 的完整版本，精简包缺少 libass 符号和音量平衡滤镜
version=v0.7.3
name="libmpv-libs_${version}_macos-arm64-video-encodersgpl"
sha256=b8f16a0b0335880f359a8545f1566b9ff5c9da0a29e60576944befe802e7613f
archive="$downloads/$name.tar.gz"
mkdir -p "$downloads" "$out/lib" "$out/Melodia.iconset"
if [[ ! -f "$archive" ]]; then
    curl -fLsS --retry 3 -o "$archive.part" \
        "https://github.com/media-kit/libmpv-darwin-build/releases/download/$version/$name.tar.gz"
    echo "$sha256  $archive.part" | shasum -a 256 --check
    mv "$archive.part" "$archive"
fi
echo "$sha256  $archive" | shasum -a 256 --check
tar -xzf "$archive" --exclude='*/libfftools-ffi.dylib' --exclude='*/libvorbisfile.dylib' -C "$out/lib" --strip-components=1

# 将第三方构建目录替换为相对搜索路径，避免依赖开发机
for lib in libmpv libfreetype; do
    file="$out/lib/$lib.dylib"
    flags=()
    while read -r rpath; do
        if [[ "$rpath" == /nix/store/* ]]; then
            flags+=(-delete_rpath "$rpath")
        fi
    done < <(otool -l "$file" | awk '/cmd LC_RPATH/ {getline; getline; print $2}')
    install_name_tool "${flags[@]}" -add_rpath @loader_path "$file"
    codesign --force --sign - "$file"
done

# 系统播放卡片与媒体键
source_dir="$(dirname "$0")/../../desktopApp/native-src/macos"
xcrun clang -fobjc-arc -dynamiclib -arch arm64 -mmacosx-version-min=12.0 -O2 \
    -framework Foundation -framework MediaPlayer -install_name @rpath/libmelodia_media.dylib \
    "$source_dir/NowPlaying.m" -o "$out/lib/libmelodia_media.dylib"

# 沿用桌面端的图标
for size in 16 32 128 256 512; do
    sips -z "$size" "$size" "$icon" --out "$out/Melodia.iconset/icon_${size}x${size}.png" >/dev/null
    double=$((size * 2))
    sips -z "$double" "$double" "$icon" --out "$out/Melodia.iconset/icon_${size}x${size}@2x.png" >/dev/null
done
iconutil -c icns "$out/Melodia.iconset" -o "$out/Melodia.icns"
