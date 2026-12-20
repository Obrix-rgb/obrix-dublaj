# Obrix Dublaj

Video + altyazı (`.srt`) alıp videoyu **seçilen dile dublajlayan** Android uygulaması.

- Seslendirme: **Evren.ai** (Örn. `voxcpm2`, OpenAI uyumlu `/v1/audio/speech`) — API anahtarını **sen girersin**, uygulamaya gömülü değildir.
- Arka plan: isteğe bağlı olarak **MDX-Net** (`UVR-MDX-NET-Inst_HQ_3`) cihaz üstünde konuşmayı ayırır; müzik/efektler videoda kalır (model ilk kullanımda indirilir, ~67 MB, SHA-256 doğrulamalı).
- Ayırma mümkünse **GPU/NNAPI** ile (Android NNAPI EP) hızlandırılır; desteklenmezse XNNPACK/CPU'ya düşer.
- **Her karaktere farklı ses**: cümlelerin ses perdesi (F0), parlaklığı ve sesliliği kümelenerek konuşmacılar ayrılır; her konuşmacıya ayrı VoxCPM2 ses tasarımı (tarif + tohum) verilir. **Cinsiyete göre**: medyan F0 ≥ 165 Hz kadın, altı erkek sesi. Ayarlardan kapatılabilir.
- Zamanlama: TTS parçaları altyazı zamanlarına oturtulur, sığmayanlar `atempo` (perde koruyan, WSOLA) ile en çok 1.30× sıkıştırılır.
- Görüntü **yeniden kodlanmaz** (`-c:v copy` mantığı, MediaMuxer): video akışı aynen kopyalanır, yalnız ses AAC 192 kbps olarak yeniden yazılır.
- Çıktı: `Movies/ObrixDublaj/<video adı> - dublaj.mp4`.
- **Zorunlu güncelleme kapısı**: imzalı `update.json` denetlenir; yeni sürüm varsa uygulama kilitlenir ve "İndir" düğmesi APK'yı tarayıcıda açar (kurulumu kullanıcı kendisi yapar; uygulama içi kurulum yoktur).

## Kurulum

1. [Releases](../../releases) sayfasından `ObrixDublaj-<sürüm>.apk` indir ve kur (arm64 telefon).
2. Uygulamayı aç → **Ayarlar**:
   - API anahtarı (Evren.ai) ve gerekirse API adresi,
   - Hedef dil ve ses tarifi (VoxCPM2 "ses tasarımı" İngilizce yazılır),
   - "Arka planı koru" açıksa **Ayrım modeli → İndir** (67 MB, tek seferlik).
3. **1 · Girdiler**: videoyu ve hedef dile çevrilmiş `.srt` dosyasını seç.
4. **Dublajı başlat**. İş sürerken bildirim görünür; uygulamayı kapatma (ön plan servisi süreci ayakta tutar). Uzun videolarda ayırma aşaması cihazın gücüne göre uzun sürebilir.

## Nasıl çalışır (boru hattı)

| Aşama | Yapılan | Kod |
|---|---|---|
| 1 | Videodan ses çözme (MediaCodec) → 44.1 kHz stereo PCM dosyası | `SesCoz.java` |
| 2 | SRT okuma + cümle gruplama (≤10 sn, ≤220 karakter) | `Srt.java` |
| 3 | Grup başına TTS (Evren.ai, paralel 4, 3 denemeli; yarım kalan iş kaldığı yerden sürer) | `Dublaj.java` |
| 4 | Plan: `st = max(altyazı başı, imleç)`, `hız = min(en çok 1.30, süre/boşluk)`, WSOLA ile sıkıştırma, RMS eşitleme | `Atempo.java` |
| 5 | Arka plan ayrımı: 512×15 karma tabanlı FFT (n_fft 7680, hop 1024), MDX-Net ONNX çıkarımı, 20 sn parçalar + 0.3 sn örtüşme | `Fft.java`, `Mdx.java`, `Dublaj.java` |
| 6 | Karışım: konuşma sırasında arka plan −3 dB (yumuşak rampa), TTS ekleme, tepe sınırlama | `Dublaj.java` |
| 7 | AAC kodlama + video akışını kopyalayıp MP4 birleştirme (MediaMuxer) | `SesYaz.java` |

Model girişi: `[1, 4, 3072, 256]` (re/im × 2 kanal), çıkış aynı şekil (enstrümantal spektrum).
Sayısal hat, `dublaj/ayir/mdx_ayir.py` Python referansıyla birebir doğrulandı
(30 sn örnek: korelasyon 0.9989, fark RMS −58 dB).

## Geliştirme

Gradle yok; `build.sh` = aapt2 + javac + d8 (R8.jar) + zipalign + apksigner.
Gereken: Android SDK `android.jar` (API 34), `r8.jar`, `aapt2`, `apksigner`, `zipalign`, JDK 17.
ONNX Runtime Android AAR'ı (1.19.2) Maven'dan indirilir; APK'ya yalnız `arm64-v8a` kütüphaneleri girer.

```sh
./build.sh                 # → /home/agora/ObrixDublaj-<sürüm>.apk
python3 tools/yayinla.py --notlar "• …"   # derle + Release + imzalı update.json
```

Masaüstü testleri (JVM):

```sh
javac -encoding UTF-8 -cp yap/ort/classes.jar -d yap/test app/src/dev/obrix/dublaj/*.java tools/java/*.java
java -cp yap/test TestFft        # 7680 FFT ↔ saf DFT, gidiş-dönüş, hız
java -cp yap/test TestDsp        # resample SNR, atempo frekans/uzunluk
java -cp yap/test:/tmp/ortj/ort.jar dev.obrix.dublaj.Mdx model.onnx giris.wav cikis.wav 4
java -cp yap/test:/tmp/ortj/ort.jar DublajTesti video.mp4 altyazi.srt is_klasoru cikti.mp4
```

## Bilinen sınırlar

- Ayırma CPU'da pahalıdır: telefonda ~4–5× gerçek zaman (34 dk video ≈ 1,5–2 saat). NNAPI destekli cihazlarda daha hızlıdır; "Hızlı ayırma" yalnız konuşma bölgelerini işler.
- `voxcpm2` 30 dili destekler; ses *klonlama* API'de yok — "ses tarifi" (voice design) ile ses seçilir.
- TTS parçaları sığmazsa zaman çizelgesinde birkaç saniyeye kadar kayma olabilir (altyazı temposuna bağlı).
- Geçici dosyalar uygulamanın dış `files/is` klasöründe tutulur (uzun videoda ~0,7–1 GB); "Geçici dosyaları temizle" ile silinir.
- Yalnız `arm64-v8a`.

## Lisans

MIT — bkz. [LICENSE](LICENSE). Kullanılan modeller: UVR-MDX-NET-Inst_HQ_3 (UVR/MDX-Net, MIT),
VoxCPM2 (OpenBMB, Apache-2.0) — Evren.ai üzerinden.
