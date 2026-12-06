#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "${script_dir}/../.." && pwd)"
source "${script_dir}/ffmpeg-version.env"

: "${ANDROID_NDK_ROOT:?ANDROID_NDK_ROOT must point to the Android NDK r29 directory}"

case "${ANDROID_ABI}" in
  arm64-v8a)
    ffmpeg_arch="aarch64"
    ffmpeg_cpu="armv8-a"
    compiler_prefix="aarch64-linux-android"
    abi_configure_flags=()
    ;;
  armeabi-v7a)
    ffmpeg_arch="arm"
    ffmpeg_cpu="armv7-a"
    compiler_prefix="armv7a-linux-androideabi"
    # Android armeabi-v7a doesn't require NEON. Generate generic ARMv7 code so
    # older ARMv7 devices don't hit illegal-instruction crashes.
    abi_configure_flags=(--disable-neon)
    ;;
  *)
    echo "Unsupported Android ABI: ${ANDROID_ABI}" >&2
    exit 1
    ;;
esac

deps_root="${repo_root}/build/native-deps"
downloads_dir="${deps_root}/downloads"
source_dir="${deps_root}/ffmpeg-${FFMPEG_VERSION}"
build_dir="${deps_root}/ffmpeg-android-${ANDROID_ABI}"
install_dir="${deps_root}/install-android-${ANDROID_ABI}"
archive="${downloads_dir}/ffmpeg-${FFMPEG_VERSION}.tar.xz"
signature="${archive}.asc"
signing_key="${downloads_dir}/ffmpeg-devel.asc"
verify_home="${deps_root}/gnupg-verify"

case "${deps_root}" in
  "${repo_root}"/build/native-deps) ;;
  *) echo "Unsafe build path: ${deps_root}" >&2; exit 1 ;;
esac

mkdir -p "${downloads_dir}" "${verify_home}"
chmod 700 "${verify_home}"

curl --fail --location --output "${archive}" \
  "https://ffmpeg.org/releases/ffmpeg-${FFMPEG_VERSION}.tar.xz"
curl --fail --location --output "${signature}" \
  "https://ffmpeg.org/releases/ffmpeg-${FFMPEG_VERSION}.tar.xz.asc"
curl --fail --location --output "${signing_key}" \
  "https://ffmpeg.org/ffmpeg-devel.asc"

echo "${FFMPEG_ARCHIVE_SHA256}  ${archive}" | sha256sum --check --strict
GNUPGHOME="${verify_home}" gpg --batch --import "${signing_key}"
actual_fingerprint="$(GNUPGHOME="${verify_home}" gpg --batch --with-colons --fingerprint \
  | awk -F: '$1 == "fpr" { print $10; exit }')"
if [[ "${actual_fingerprint}" != "${FFMPEG_SIGNING_FINGERPRINT}" ]]; then
  echo "FFmpeg signing key fingerprint did not match." >&2
  exit 1
fi
GNUPGHOME="${verify_home}" gpg --batch --verify "${signature}" "${archive}"

if [[ ! -x "${source_dir}/configure" ]]; then
  tar -C "${deps_root}" -xf "${archive}"
fi

mkdir -p "${build_dir}" "${install_dir}"
toolchain="${ANDROID_NDK_ROOT}/toolchains/llvm/prebuilt/windows-x86_64"

cd "${build_dir}"
"${source_dir}/configure" \
  --prefix="${install_dir}" \
  --target-os=android \
  --arch="${ffmpeg_arch}" \
  --cpu="${ffmpeg_cpu}" \
  --enable-cross-compile \
  --cc="${toolchain}/bin/${compiler_prefix}${ANDROID_API}-clang.cmd" \
  --cxx="${toolchain}/bin/${compiler_prefix}${ANDROID_API}-clang++.cmd" \
  --ar="${toolchain}/bin/llvm-ar.exe" \
  --nm="${toolchain}/bin/llvm-nm.exe" \
  --ranlib="${toolchain}/bin/llvm-ranlib.exe" \
  --strip="${toolchain}/bin/llvm-strip.exe" \
  --sysroot="${toolchain}/sysroot" \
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
  --enable-small \
  --enable-pic \
  --extra-cflags="-fPIC -ffile-prefix-map=${repo_root}=." \
  --extra-ldflags="-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384" \
  "${abi_configure_flags[@]}"

make -j"$(nproc)"
make install

printf 'Android FFmpeg installed: %s\n' "${install_dir}"
