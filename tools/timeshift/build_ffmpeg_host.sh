#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "${script_dir}/../.." && pwd)"
source "${script_dir}/ffmpeg-version.env"

deps_root="${repo_root}/build/native-deps"
archive="${deps_root}/downloads/ffmpeg-${FFMPEG_VERSION}.tar.xz"
source_dir="${deps_root}/ffmpeg-${FFMPEG_VERSION}"
build_dir="${deps_root}/ffmpeg-host-minimal"
install_dir="${deps_root}/install-host-minimal"

if [[ ! -f "${archive}" || ! -x "${source_dir}/configure" ]]; then
  echo "Doğrulanmış FFmpeg kaynağı eksik. Önce build_ffmpeg_android.sh çalıştırılmalı." >&2
  exit 1
fi
echo "${FFMPEG_ARCHIVE_SHA256}  ${archive}" | sha256sum --check --strict

mkdir -p "${build_dir}" "${install_dir}"
cd "${build_dir}"
"${source_dir}/configure" \
  --prefix="${install_dir}" \
  --target-os=mingw64 \
  --arch=x86_64 \
  --enable-shared \
  --disable-static \
  --disable-symver \
  --disable-autodetect \
  --disable-everything \
  --enable-avutil \
  --enable-avcodec \
  --enable-avformat \
  --disable-avdevice \
  --disable-avfilter \
  --disable-swscale \
  --disable-swresample \
  --disable-postproc \
  --disable-network \
  --disable-programs \
  --disable-doc \
  --disable-debug \
  --enable-demuxer=mpegts \
  --enable-muxer=hls \
  --enable-muxer=mpegts \
  --enable-protocol=file \
  --enable-parser=aac \
  --enable-parser=aac_latm \
  --enable-parser=h264 \
  --enable-parser=hevc \
  --enable-parser=mpegaudio \
  --enable-parser=mpegvideo \
  --enable-small

make -j"$(nproc)"
make install

printf 'Host FFmpeg kuruldu: %s\n' "${install_dir}"
