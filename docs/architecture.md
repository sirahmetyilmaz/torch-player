# Torch Player — Teknik notlar

[← README](../README.md)

Kullanıcının kendi uzak M3U/M3U8 veya Xtream Codes kaynaklarını yerel olarak içe aktarıp oynatan Android
uygulamasıdır. Uygulama yayın, abonelik veya içerik sağlamaz.

## Mimari

- Tek Activity, Jetpack Compose ve Navigation Compose
- Media3/ExoPlayer tabanlı, UI katmanından bağımsız oynatıcı controller'ı
- Room üzerinde kaynak, kanal, geçici içe aktarma ve kullanıcı durumu tabloları
- Büyük kanal listeleri için Room `PagingSource` + Paging 3
- Logo yükleme için Coil; liste satırları görünür oldukça istek yapılır
- OkHttp ile response body'yi belleğe bütünüyle almadan M3U ayrıştırma
- İzole Xtream API istemcisi, toleranslı provider JSON normalizasyonu ve kontrollü paralel katalog yükleme
- Türkçe temel Android string resource'ları

## Xtream Codes veri altyapısı

Kaynak profilleri `M3U` ve `XTREAM` türlerini birlikte destekler. Xtream sunucu adresi
kullanıcının seçtiği HTTP/HTTPS protokolünü, portu ve temel path'i koruyarak normalize
edilir. Kullanıcı adı ve parola Android Keystore tarafından korunan AES-GCM anahtarıyla
şifrelenir; uygulama yedekleri kapalıdır. API ve stream URL'leri credential içerdiği için
loglanmaz, hata metinlerine veya Navigation rotalarına yazılmaz. Canlı yayın, film ve
bölüm URL'leri yalnızca playback gerektiğinde üretilir.

`player_api.php` istemcisi hesap doğrulama, canlı/VOD/dizi kategori ve listeleri, film
detayı ve dizi bilgisini destekler. Eksik/null alanlar ile string-number farklılıkları
DTO/parser sınırında normalize edilir; tek bozuk katalog kaydı diğer kayıtların içe
aktarılmasını engellemez. Katalog kategorileri provider response sırasını `sort_order`
ile korur.

Room v3; Xtream hesap, kategori, canlı yayın, film, film detayı, dizi, sezon, bölüm,
detail cache ve içerik kullanıcı durumu tablolarını ekler. Film ve dizi listeleri hafif
katalog verisiyle Paging üzerinden çalışır. Film detayı ile dizi sezon/bölüm verisi,
kullanıcı detay ekranını açtığında alınır ve `fetched_at` ile yerel cache'e yazılır.
Favoriler katalog satırlarından ayrı tutulduğu için refresh sırasında korunur.

Yeni kaynak ekleme ve kaynak düzenleme akışında doğrulama ile tüm katalog önce ağdan
başarıyla alınır. Profil/credential güncellemesi ve yeni generation aktivasyonu bundan
sonra tek Room transaction'ında yapılır. Ağ veya parse hatası boş profil bırakmaz;
mevcut profil, credential ve çalışan kütüphane değiştirilmez.

## Ana ekran ve katalog deneyimi

Telefon ana navigasyonu Ana Sayfa, Canlı TV, Filmler ve Diziler bölümlerinden oluşur.
Aktif kaynak üst çubuktan değiştirilebilir; kaynak yönetimi ve yenileme aynı alandan
erişilebilir. Sekme içerikleri saveable state ile korunur ve katalogdan detaya gidip geri
dönüldüğünde Paging/Lazy liste konumu gereksiz yere sıfırlanmaz.

Ana Sayfa profile-aware Room sorgularıyla çalışır. Her bölüm en fazla 14 kayıt getirir;
büyük kataloglar belleğe alınıp UI katmanında kesilmez. M3U kaynaklarında mevcut canlı,
film ve dizi sınıflandırması; Xtream kaynaklarında canlı yayınlar ile son eklenen film ve
dizi verileri kullanılır. İzleme geçmişi altyapısı olmadığı için sahte bir “İzlemeye Devam
Et” bölümü gösterilmez.

Canlı TV kompakt Paging listesi, film ve dizi katalogları ise adaptive `LazyVerticalGrid`
ile sunulur. Arama, kategori ve favori filtreleri Room/Paging sorgularında uygulanır;
provider kategori sırası korunur. Poster, cover ve kanal logoları Coil ile kart boyutuna
göre sınırlandırılmış isteklerle yüklenir. Loading, boş ve yenileme hata durumları yerel
kütüphaneyi kullanılabilir tutan Türkçe mesajlarla gösterilir.

Xtream kaynak formu boş alanları ağ isteğinden önce doğrular. Şifre varsayılan olarak
gizlidir ve erişilebilir göster/gizle kontrolü içerir; bu UI davranışı credential saklama,
şifreleme veya redaction kurallarını değiştirmez.

## M3U içe aktarma ve yenileme güvenliği

Parser satır satır çalışır; `EXTINF`, `tvg-id`, `tvg-name`, `group-title`, `tvg-logo`,
kanal numarası ve yaygın catch-up alanlarını okur. Kanallar ölçümle seçilen 2.000 satırlık batch'lerle
`channel_staging` tablosuna yazılır. İndirme ve parse bütünüyle tamamlandıktan sonra kısa
bir Room transaction'ı staging generation'ını aktif kütüphaneye geçirir ve eski
generation'ı siler. Ağ, HTTP veya parse hatasında staging temizlenir; çalışan eski
kütüphane değiştirilmez.

Aktivasyon ve eski generation temizliği Room DAO sorguları üzerinden aynı transaction
connection'ında yürür. Böylece `channels` invalidation bildirimi açık PagingSource'lara
ulaşır ve yenileme sonrasında uygulamayı yeniden başlatmak gerekmez.

Favoriler kanal satırından ayrı `channel_user_states` tablosunda, kaynak kimliği ve
kararlı provider anahtarıyla tutulur. Kimlik önceliği `tvg-id`, ardından normalize edilmiş
provider metadata'sı, son çare olarak credential/query içermeyen URL yapısıdır. Anahtar
SHA-256 özetidir; kullanıcı adı, parola veya token anahtarda ya da loglarda tutulmaz.
Bu sayede provider aynı `tvg-id` değerini koruduğu sürece URL ve kanal adı değişse de
favori durumu yenilemeden sonra korunur.

Provider kategorilerinin ilk M3U'da görülme sırası her yenilemede `group_order` alanına
yazılır; kategori sorguları alfabetik sıralama yapmaz. İçerik tipi açık M3U metadata'sı
veya tam `/live/`, `/movie/`, `/series/` URL path segmentleriyle `LIVE`, `MOVIE`,
`SERIES` ya da `UNKNOWN` olarak belirlenir. Tahmin edilemeyen kayıtlar kaybolmamaları
için Canlı TV bölümünde güvenli fallback olarak gösterilir.

Debug build'de yenileme; bağlantı, streaming okuma/parse, kimlik-eşleme, staging insert,
aktivasyon ve eski generation temizliği sürelerini yalnızca kanal sayısı ve sürelerle
loglar. URL, path, query veya credential loglanmaz. UI gerçek yüzde üretmez; bağlantı,
okuma, işlenen kanal sayısı, kütüphane güncelleme ve tamamlanma aşamalarını gösterir.

Player kontrolleri açılışta görünür, yaklaşık üç saniye etkileşim olmadığında gizlenir.
Video dokunuşu görünürlüğü değiştirir; kontrol etkileşimi zamanlayıcıyı yeniler. Geri
tuşu tam ekranda önce tam ekrandan çıkar; canlı yayında desteklenmeyen seek gösterilmez.
Kontroller display cutout, status/navigation bar ve gesture inset'lerini dikkate alır;
dar genişlikte başlık butonların altına geçerek taşmayı önler.

## Ağ güvenliği

IPTV kaynakları önceden bilinmeyen domain, IP ve portlarda `http://` kullanabildiği için
`res/xml/network_security_config.xml` içindeki uygulama-geneli `base-config` cleartext
HTTP trafiğine izin verir ve manifest bu dosyaya açıkça bağlanır. API 23 için
`usesCleartextTraffic` geri dönüşü de bulunur.

Cleartext trafik şifrelenmez; ağdaki üçüncü kişiler tarafından okunabilir veya
değiştirilebilir. Bu izin IPTV uyumluluğu için bilinçli bir karardır. HTTPS tarafında
Android sistem CA deposu ve standart sertifika doğrulaması korunur; özel CA,
sertifika gevşetme veya hostname bypass uygulanmaz.

Oynatıcı `DefaultHttpDataSource`, `IPTVPlayerRec/0.1 Media3` User-Agent'i, Media3
varsayılan LoadControl'u ve same-protocol redirect politikası kullanır. Deneysel
transport, VLC header ve buffer A/B profilleri üretim kaynak ağacından kaldırılmıştır.

## Gizlilik

Tam kaynak/yayın URL'leri yalnızca uygulamanın yedeklemesi kapalı özel Room veritabanında
gerektiği kadar saklanır. Kanal URL'si Navigation rotasına taşınmaz. Kullanıcı adı,
parola, token, query veya tam URL loglanmaz ve hata ekranında gösterilmez. Media3 hata
nedenleri kullanıcıya Türkçe ve güvenli sınıflar halinde sunulur.

## Yerel doğrulama

JDK 17 ve Android SDK 37 gerekir.

```powershell
.\gradlew.bat testDebugUnitTest lint assembleDebug assembleRelease
```

Unit testler M3U streaming parser'ını, içerik türü/count regresyonlarını, Xtream auth ve
toleranslı JSON mapping'ini, kategori sırasını, sezon/bölüm normalizasyonunu, güvenli
stream URL üretimini, credential redaction'ı, atomik sync davranışını, favori
sürekliliğini, source izolasyonunu, Room/Paging sorgularını ve Room 2→3 migration'ını
kapsar. Sentetik benchmark değerleri yalnızca regresyon taban çizgisidir; gerçek cihaz
performans garantisi değildir.
