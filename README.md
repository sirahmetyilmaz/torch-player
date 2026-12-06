<div align="center">

<img src="docs/banner.png" width="640" alt="Torch Player" />

**Android telefon ve Android TV için modern IPTV oynatıcı**

Kendi M3U / Xtream Codes kaynaklarınızı ekleyin. Canlı TV, film ve dizileri yayın akışı,
geri izleme ve çoklu kullanıcı desteğiyle tek uygulamada izleyin.

[![Release](https://img.shields.io/github/v/release/sirahmetyilmaz/torch-player?label=indir&color=7c6cf2)](https://github.com/sirahmetyilmaz/torch-player/releases/latest)
![Platform](https://img.shields.io/badge/platform-Android%206.0%2B%20%7C%20Android%20TV-3ddc84)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7f52ff)
![License](https://img.shields.io/badge/license-MIT-blue)

<img src="docs/screenshots/phone-home.png" width="230" alt="Ana sayfa" />
<img src="docs/screenshots/phone-live.png" width="230" alt="Canlı TV" />
<img src="docs/screenshots/phone-movies.png" width="230" alt="Filmler" />

</div>

> **Not:** Torch Player yalnızca bir oynatıcıdır; içinde hiçbir kanal, yayın, abonelik veya içerik
> yoktur. Kullanıcı, izleme hakkına sahip olduğu kaynakları kendisi ekler.

<details>
<summary><b>English summary</b></summary>

Torch Player is a native Android IPTV player for phones and Android TV, written in Kotlin with
Jetpack Compose and Media3. It imports M3U/M3U8 playlists and Xtream Codes accounts, shows an
XMLTV programme guide with catch-up playback, supports multiple viewer profiles with a kids
mode, programme reminders, a sleep timer, Chromecast, picture-in-picture and local timeshift
built on a minimal FFmpeg remux library. The UI is in Turkish. The app ships no content.

</details>

## Özellikler

- **Kaynaklar:** M3U/M3U8 bağlantısı ve Xtream Codes hesabı, birden fazla kaynak arasında hızlı geçiş
- **Canlı TV:** kategori, arama, favoriler, şu an / sıradaki program ve ilerleme çubuğu
- **Yayın akışı (EPG):** XMLTV (gzip dahil) rehber ızgarası, kanal numarasına göre sıralama
- **Geri izleme (catch-up):** Xtream arşivi ve M3U `catchup` şablonları (shift, append, flussonic, xc…)
- **Timeshift:** canlı yayını durdurup geri sarma, FFmpeg tabanlı yerel remux
- **Film ve diziler:** afişli ızgara, sezon/bölüm detayı, izlemeye kaldığın yerden devam
- **Çoklu kullanıcı:** "Kim izliyor?" ekranı, kullanıcıya özel favoriler, PIN korumalı çocuk profili
- **İçerik güvenliği:** +18 kategori filtresi ve PIN'li çocuk kilidi
- **Hatırlatıcılar:** program başlamadan bildirim
- **Uyku zamanlayıcısı:** süreli veya "program bitince" kapanma
- **Otomatik yenileme:** kanal listesi ve rehber arka planda güncellenir
- **Oynatıcı:** Chromecast, resim içinde resim (PiP), oynatma hızı, ses/altyazı seçimi
- **Android TV:** leanback launcher ve kumandayla tam odak/gezinme desteği

## Ekran görüntüleri

| Ana sayfa | Canlı TV | Yayın akışı |
|:-:|:-:|:-:|
| <img src="docs/screenshots/phone-home.png" width="240" /> | <img src="docs/screenshots/phone-live.png" width="240" /> | <img src="docs/screenshots/phone-guide.png" width="240" /> |
| **Filmler** | **Diziler** | **Kim izliyor?** |
| <img src="docs/screenshots/phone-movies.png" width="240" /> | <img src="docs/screenshots/phone-series.png" width="240" /> | <img src="docs/screenshots/phone-profiles.png" width="240" /> |
| **Ayarlar** | **Kullanıcı ekle** | |
| <img src="docs/screenshots/phone-settings.png" width="240" /> | <img src="docs/screenshots/phone-add-profile.png" width="240" /> | |

**Oynatıcı**

<img src="docs/screenshots/phone-player.png" width="720" alt="Oynatıcı" />

<sub>Ekran görüntülerindeki kanallar ve EPG tamamen kurgusaldır. Film afişleri ve videolar
Blender Foundation'ın Creative Commons lisanslı açık filmleridir (ayrıntılar aşağıda).</sub>

## Kurulum

1. [Releases](https://github.com/sirahmetyilmaz/torch-player/releases/latest) sayfasından son
   `TorchPlayer-vX.Y.Z.apk` dosyasını indirin.
2. Telefonda veya Android TV'de "bilinmeyen kaynaklardan yükleme" iznini verip APK'yı açın.
3. İlk açılışta M3U bağlantınızı veya Xtream Codes bilgilerinizi girin.

Minimum Android 6.0 (API 23). `arm64-v8a` ve `armeabi-v7a` cihazlar desteklenir.

## Mimari

```
app/src/main/java/com/recthor/torchplayer/
├── core/        DI container, ayarlar, kullanıcı profilleri, hatırlatıcılar, otomatik yenileme
├── data/        Room veritabanı, M3U parser, Xtream API istemcisi, XMLTV parser, repository'ler
├── feature/     Compose ekranları: home, live, movies, series, epg, player, settings, source
├── playback/    Media3 oynatıcı controller'ı, catch-up URL üretimi, timeshift, uyku zamanlayıcısı
└── ui/          Tema, ortak bileşenler, TV odak davranışları
```

- **UI:** tek Activity, Jetpack Compose, Material 3, Navigation Compose
- **Veri:** Room + Paging 3; büyük listeler belleğe alınmadan sayfalanır
- **Ağ:** OkHttp; M3U ve XMLTV satır satır stream edilerek ayrıştırılır
- **Oynatma:** Media3 ExoPlayer (HLS, DASH, RTSP, MPEG-TS) ve Media3 Cast
- **Native:** yalnızca remux için derlenmiş minimal FFmpeg (LGPL, decoder/encoder yok)
- **Güvenlik:** Xtream kimlik bilgileri Android Keystore AES-GCM ile şifrelenir; URL ve
  kimlik bilgileri loglanmaz

Yenileme atomiktir: yeni liste önce geçici tabloya yazılır, tamamı başarıyla gelince tek
transaction'da aktifleşir. Ağ hatası mevcut kütüphaneyi bozmaz. Ayrıntılar için
[docs/architecture.md](docs/architecture.md).

## Derleme

JDK 17+ ve Android SDK 37 gerekir.

```powershell
.\gradlew.bat assembleDebug        # debug APK
.\gradlew.bat testDebugUnitTest    # unit testler
```

İmzalı release için repo köküne (git'e girmeyen) bir `keystore.properties` ekleyin:

```properties
storeFile=C:/yol/torch-player-release.jks
storePassword=...
keyAlias=torch
keyPassword=...
```

```powershell
.\gradlew.bat assembleRelease
```

Bu dosya yoksa release derlemesi imzasız üretilir.

## Lisans

Uygulama kodu [MIT](LICENSE) lisanslıdır. Paketlenen FFmpeg kütüphaneleri LGPL v2.1
lisanslıdır; bildirimleri [app/src/main/assets/third_party](app/src/main/assets/third_party)
klasöründedir. Native derleme notları: [docs/native-timeshift-poc.md](docs/native-timeshift-poc.md).

### Ekran görüntülerinde kullanılan açık içerik

- *Big Buck Bunny* © 2008 Blender Foundation, [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/), peach.blender.org
- *Elephants Dream* © 2006 Blender Foundation / Netherlands Media Art Institute, [CC BY](https://creativecommons.org/licenses/by/4.0/), orange.blender.org
- *Sintel* © 2010 Blender Foundation, [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/), durian.blender.org
- *Tears of Steel* © 2012 Blender Foundation, [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/), mango.blender.org
- *Spring* © 2019 Blender Animation Studio, [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), blender.org
- *Caminandes: Llama Drama* © 2013 Pablo Vazquez / Blender Foundation, [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/), caminandes.com

Afiş görselleri Wikimedia Commons'tan alınmış, boyutlandırılmıştır. Kanal logoları ve diğer
afişler bu proje için üretilmiş kurgusal görsellerdir.
