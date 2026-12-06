# Torch Player yerel timeshift native remux POC

Bu doküman yalnızca Phase 6C.1A kanıt çalışmasının yeniden üretim bilgisidir. Player entegrasyonu içermez.

## Sabitlenen kaynak

- FFmpeg: `7.1.5`
- Kaynak: `https://ffmpeg.org/releases/ffmpeg-7.1.5.tar.xz`
- SHA-256: `de668509caf9e35e3cd162473441fdb29538c6d96ed080292b3cf9e6fc5d558f`
- İmza anahtarı parmak izi: `FCF986EA15E6E293A5644F10B4322F04D67658D8`
- Android NDK: `r29` (`29.0.14206865`)

`tools/timeshift/build_ffmpeg_android.sh` arşiv özetini ve FFmpeg imzasını doğrular. Ardından yalnızca `libavutil`, `libavcodec` ve `libavformat` üretir. GPL ve nonfree bileşenleri etkin değildir; decoder, encoder, ağ protokolü ve FFmpeg CLI uygulamaları paketlenmez.

Etkin POC yetenekleri:

- MPEG-TS demuxer
- HLS ve MPEG-TS muxer
- yerel `file` protokolü
- AAC/LOAS-LATM, H.264, HEVC, MPEG audio ve MPEG video parser
- packet tabanlı stream-copy remux

FFmpeg'in HLS/MPEG-TS bağımlılık çözümü ayrıca ADTS, LATM ve MOV muxer'larını ve AC-3 parser'ını etkinleştirir. Android `config_components.h` çıktısında **0 decoder ve 0 encoder** vardır; ağ desteği kapalıdır. Uygulama yalnızca `.ts` HLS segment yolu kullanır.

## Android build

Host GCC'nin `PATH` içinde bulunduğu MSYS2 MINGW64 ortamında:

```bash
export ANDROID_NDK_ROOT=/c/Users/<kullanıcı>/AppData/Local/Android/Sdk/ndk/29.0.14206865
ANDROID_ABI=arm64-v8a ./tools/timeshift/build_ffmpeg_android.sh
ANDROID_ABI=arm64-v8a ./tools/timeshift/build_timeshift_android.sh

ANDROID_ABI=armeabi-v7a ./tools/timeshift/build_ffmpeg_android.sh
ANDROID_ABI=armeabi-v7a ./tools/timeshift/build_timeshift_android.sh
```

Desteklenen ABI'lar `arm64-v8a` ve `armeabi-v7a`dır. Her ABI ayrı build/install klasöründe üretilir; FFmpeg sürümü ve minimal LGPL bileşen seti aynı kalır. ARMv7 yapısı, NEON'u zorunlu tutmayan geniş uyumluluk ayarı kullanır. Native linker bayrakları 16 KB sayfa boyutu uyumluluğunu ister.

## Host JNI POC doğrulaması

Sentetik fixture üzerinde gerçek JNI çağrısını yeniden çalıştırmak için önce aynı minimal özelliklerle host FFmpeg derlenir:

```bash
./tools/timeshift/build_ffmpeg_host.sh
cmake -S app/src/main/cpp -B build/native-deps/jni-host-minimal -G Ninja \
  -DFFMPEG_ROOT="$PWD/build/native-deps/install-host-minimal"
cmake --build build/native-deps/jni-host-minimal
```

Ardından Windows Gradle test sürecinde `TORCH_TIMESHIFT_POC_ENABLED=true` ve `TORCH_TIMESHIFT_NATIVE_LIBRARY` değişkenleri üretilen `torch_timeshift.dll` dosyasına ayarlanır. Test, `app/src/test/resources/timeshift/synthetic.ts` girdisini gerçek libav JNI koduyla rolling HLS'e dönüştürür; sahte native bridge kullanmaz.

## Sentetik fixture

Fixture, telifli yayın içeriği kullanmadan 12 saniyelik `testsrc2` görüntüsü ve sinüs sesiyle üretildi. 320×180/25 fps MPEG-2 video, 2 saniyelik GOP ve 48 kHz MP2 ses içerir. Üretim aracı yalnızca geliştirme makinesindeki FFmpeg CLI'dır; uygulamaya paketlenmez.

```bash
ffmpeg -f lavfi -i 'testsrc2=size=320x180:rate=25' \
  -f lavfi -i 'sine=frequency=1000:sample_rate=48000' \
  -t 12 -c:v mpeg2video -g 50 -c:a mp2 -f mpegts \
  -fflags +bitexact -flags:v +bitexact -flags:a +bitexact synthetic.ts
```

Repository fixture SHA-256 değeri: `5912fc2508dc96708131b23cfeb4e8ad150be56e5a3eb07ff26714326ac7ed69`.

Gerçek IPTV'de yaygın olan stream-copy kombinasyonlarını kapsayan, yine `testsrc2` ve sinüs
sesiyle üretilmiş 8 saniyelik ek fixture'lar:

- `h264-aac.ts`: H.264 + AAC, `04dbe33fe5acb1049abcfe52c335585f78fe6d357056203dbbaeb95d07545a74`
- `h264-ac3.ts`: H.264 + AC-3, `a7764aa1aec69ea4526a8c557b4a687a42aec5f540b6c4273b36642eca3db1a1`
- `h264-multi-audio.ts`: H.264 + iki AAC ses akışı, `74ee39dc5aca0abbbc23afc7410bac44a9a3f60a5065a7d41bb10e61c30dc4f3`
- `h264-aac-data.ts`: H.264 + AAC + ayrı data PID, `c588ab44e788d6be057e977f841d3f3d46e5326e5e70d842814739c305484cf9`

Bu dosyalar yalnızca geliştirme makinesindeki FFmpeg CLI ile üretilir; production FFmpeg
yapısına encoder/decoder eklenmez. Data PID fixture'ında yalnızca audio/video akışları
HLS'e map edilir.

## Lisans ve dağıtım

FFmpeg bu yapılandırmada LGPL 2.1 veya sonraki sürüm koşullarıyla kullanılır. Uygulama paketinde FFmpeg bildirimi ve LGPL metni bulunur. Dağıtım sırasında bu build scriptleri, kullanılan tam kaynak sürümü ve uygulamaya karşılık gelen yeniden bağlanabilir native nesneler/kaynak erişimi korunmalıdır. Yapılandırmaya GPL/nonfree bileşeni eklenmemelidir.
