#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "${script_dir}/../.." && pwd)"
source "${script_dir}/ffmpeg-version.env"

: "${ANDROID_NDK_ROOT:?ANDROID_NDK_ROOT, Android NDK r29 dizinini göstermeli}"

case "${ANDROID_ABI}" in
  arm64-v8a|armeabi-v7a) ;;
  *)
    echo "Desteklenmeyen Android ABI: ${ANDROID_ABI}" >&2
    exit 1
    ;;
esac

ffmpeg_root="${repo_root}/build/native-deps/install-android-${ANDROID_ABI}"
build_dir="${repo_root}/build/native-deps/jni-android-${ANDROID_ABI}"
output_dir="${repo_root}/app/src/main/jniLibs/${ANDROID_ABI}"
toolchain_file="${ANDROID_NDK_ROOT}/build/cmake/android.toolchain.cmake"

for library in libavutil.so libavcodec.so libavformat.so; do
  if [[ ! -f "${ffmpeg_root}/lib/${library}" ]]; then
    echo "Eksik FFmpeg kitaplığı: ${library}. Önce build_ffmpeg_android.sh çalıştırılmalı." >&2
    exit 1
  fi
done

mkdir -p "${build_dir}" "${output_dir}"
cmake -S "${repo_root}/app/src/main/cpp" -B "${build_dir}" -G Ninja \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_TOOLCHAIN_FILE="${toolchain_file}" \
  -DANDROID_NDK="${ANDROID_NDK_ROOT}" \
  -DANDROID_ABI="${ANDROID_ABI}" \
  -DANDROID_PLATFORM="android-${ANDROID_API}" \
  -DFFMPEG_ROOT="${ffmpeg_root}"
cmake --build "${build_dir}"

cp "${ffmpeg_root}/lib/libavutil.so" "${output_dir}/"
cp "${ffmpeg_root}/lib/libavcodec.so" "${output_dir}/"
cp "${ffmpeg_root}/lib/libavformat.so" "${output_dir}/"
cp "${build_dir}/librectv_timeshift.so" "${output_dir}/"
"${ANDROID_NDK_ROOT}/toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-strip.exe" \
  --strip-unneeded "${output_dir}/librectv_timeshift.so"

printf 'Android JNI kitaplıkları paketlendi: %s\n' "${output_dir}"
