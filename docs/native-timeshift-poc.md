# Torch Player local timeshift: native remux

How to reproduce the native FFmpeg remux libraries that back local timeshift.

## Pinned source

- FFmpeg: `7.1.5`
- Source: `https://ffmpeg.org/releases/ffmpeg-7.1.5.tar.xz`
- SHA-256: `de668509caf9e35e3cd162473441fdb29538c6d96ed080292b3cf9e6fc5d558f`
- Signing key fingerprint: `FCF986EA15E6E293A5644F10B4322F04D67658D8`
- Android NDK: `r29` (`29.0.14206865`)

`tools/timeshift/build_ffmpeg_android.sh` verifies the archive digest and the FFmpeg
signature, then builds only `libavutil`, `libavcodec` and `libavformat`. GPL and nonfree
components are disabled; no decoders, encoders, network protocols or FFmpeg CLI programs
are packaged.

Enabled capabilities:

- MPEG-TS demuxer
- HLS and MPEG-TS muxers
- local `file` protocol
- AAC/LOAS-LATM, H.264, HEVC, MPEG audio and MPEG video parsers
- packet-based stream-copy remux

FFmpeg's HLS/MPEG-TS dependency resolution also enables the ADTS, LATM and MOV muxers and
the AC-3 parser. The Android `config_components.h` output has **0 decoders and 0
encoders**, and networking is disabled. The app only uses the `.ts` HLS segment path.

## Android build

In an MSYS2 MINGW64 shell with a host GCC on `PATH`:

```bash
export ANDROID_NDK_ROOT=/c/Users/<user>/AppData/Local/Android/Sdk/ndk/29.0.14206865
ANDROID_ABI=arm64-v8a ./tools/timeshift/build_ffmpeg_android.sh
ANDROID_ABI=arm64-v8a ./tools/timeshift/build_timeshift_android.sh

ANDROID_ABI=armeabi-v7a ./tools/timeshift/build_ffmpeg_android.sh
ANDROID_ABI=armeabi-v7a ./tools/timeshift/build_timeshift_android.sh
```

The supported ABIs are `arm64-v8a` and `armeabi-v7a`. Each ABI is built into its own
build/install folder with the same FFmpeg version and minimal LGPL component set. The ARMv7
build uses a broad-compatibility setting that doesn't require NEON. The native linker flags
request 16 KB page size compatibility.

## Host JNI verification

To run the real JNI code against the synthetic fixtures, first build a host FFmpeg with the
same minimal feature set:

```bash
./tools/timeshift/build_ffmpeg_host.sh
cmake -S app/src/main/cpp -B build/native-deps/jni-host-minimal -G Ninja \
  -DFFMPEG_ROOT="$PWD/build/native-deps/install-host-minimal"
cmake --build build/native-deps/jni-host-minimal
```

Then, in the Windows Gradle test process, set `TORCH_TIMESHIFT_POC_ENABLED=true` and point
`TORCH_TIMESHIFT_NATIVE_LIBRARY` at the generated `torch_timeshift.dll`. The test turns
`app/src/test/resources/timeshift/synthetic.ts` into rolling HLS through the real libav JNI
code; it doesn't use a fake native bridge.

## Synthetic fixtures

The fixture was generated without any copyrighted broadcast content, from 12 seconds of
`testsrc2` video and a sine tone. It contains 320×180/25 fps MPEG-2 video with a 2-second
GOP and 48 kHz MP2 audio. It was produced with the FFmpeg CLI on the development machine
only; the CLI isn't packaged with the app.

```bash
ffmpeg -f lavfi -i 'testsrc2=size=320x180:rate=25' \
  -f lavfi -i 'sine=frequency=1000:sample_rate=48000' \
  -t 12 -c:v mpeg2video -g 50 -c:a mp2 -f mpegts \
  -fflags +bitexact -flags:v +bitexact -flags:a +bitexact synthetic.ts
```

Fixture SHA-256: `5912fc2508dc96708131b23cfeb4e8ad150be56e5a3eb07ff26714326ac7ed69`.

Additional 8-second fixtures, also generated from `testsrc2` and a sine tone, cover the
stream-copy combinations common in real IPTV:

- `h264-aac.ts`: H.264 + AAC, `04dbe33fe5acb1049abcfe52c335585f78fe6d357056203dbbaeb95d07545a74`
- `h264-ac3.ts`: H.264 + AC-3, `a7764aa1aec69ea4526a8c557b4a687a42aec5f540b6c4273b36642eca3db1a1`
- `h264-multi-audio.ts`: H.264 + two AAC audio streams, `74ee39dc5aca0abbbc23afc7410bac44a9a3f60a5065a7d41bb10e61c30dc4f3`
- `h264-aac-data.ts`: H.264 + AAC + a separate data PID, `372be4c388d5efb67374b342b3d5e6bea7fd5dd45c2062e6cda5e385043a3206`

These files are produced only with the FFmpeg CLI on the development machine; no encoders
or decoders are added to the production FFmpeg build. In the data PID fixture only the
audio/video streams are mapped to HLS.

## License and distribution

In this configuration FFmpeg is used under the LGPL 2.1 or later. The app package includes
the FFmpeg notice and the LGPL text. When distributing, keep these build scripts, the exact
source version used and access to the relinkable native objects/sources that match the app.
No GPL or nonfree components should be added to the configuration.
