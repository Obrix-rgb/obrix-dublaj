# Obrix Dublaj — proje kaydı

**Repo:** https://github.com/Obrix-rgb/obrix-dublaj (public, MIT)
**Paket:** `dev.obrix.dublaj` · **Sürüm:** 1.0.0 (versionCode 10000)
**Kaynak:** `/home/agora/obrix-dublaj` · **APK:** `/home/agora/ObrixDublaj-1.0.0.apk`
(sha256 `688ed23c8a23a29150499f8b95446c113f62b0edeef747bcdbf3b007ae906386`, 18.572.260 bayt)
+ kopya `/storage/emulated/0/Download/ObrixDublaj-1.0.0.apk`

**İmza:** `keys/dublaj.jks` (alias `dublaj`, şifre `dublaj2026`, RSA 2048, 30 yıl).
**Güncelleme imzası:** ECDSA P-256, özel anahtar `keys/guncelleme-ozel.pem`; açık anahtar
`Guncelleme.ACIK_ANAHTAR_B64` içinde gömülü (SPKI base64 `MFkwEwYHKoZIzj0C…`).

## Sürüm geçmişi

- **1.0.0** (10000): ilk sürüm.
- **1.0.1** (10001, 20 Aralık akşamı): **SRT ayrıştırıcı çökmesi düzeltildi.**
  `PatternSyntaxException: Syntax error in regexp pattern near index 8` — `Srt.temizle` içindeki
  `\{[^}]*}` deseninin kapanışı kaçışsızdı; Android'in ICU tabanlı regex'i tek başına `}` görünce
  hata atıyor, masaüstü JVM atmıyor (bu yüzden JVM testleri yakalamadı). Artık `\{[^}]*\}`.
  Ayrıca `[müzik]`, `[kahkaha]`, `[applause]` gibi konuşulmayan etiketler TTS'e gitmiyor
  (`Srt.sesDisiEtiket`, yalnız belirli kelimeler; `[müziğin]` korunur). `TestSrt` eklendi:
  kullanıcının 71 KB'lık SRT'si → 943 cue → 407 grup. APK sha256 `1753b3ba…`.
- **1.0.2** (10002, 20 Aralık akşamı, sha256 `bfb84ca6…`):
  - **DÜZELTME:** ayırma başlarken `NoClassDefFoundError: ai/onnxruntime/OrtEnvironment` —
    ONNX Runtime sınıfları (AAR'ın `classes.jar`'ı) d8 girişine eklenmemişti. `build.sh` artık
    `yap/ort/classes.jar`'ı dex'e katıyor + kapı: `strings yap/dex/*.dex | grep Lai/onnxruntime/OrtEnvironment;`.
  - **YENİ: her karaktere farklı ses** — `Konusmacilar.java`: grup başına F0 medyanı (2048'lik kare,
    otokorelasyon lag 116–630, oktav düzeltmesi), sıfır geçişi oranı, seslilik; z-skor + k-ortalamalar
    (k=1..4, siluet − 0.04·(k−1), küçük küme < max(2, %5) reddi) → kümeler; sonra **birleştirme**: özellik
    uzayında merkez uzaklığı < 0.60 olan kümeler birleşir (yalnız F0 oranına bakmak yanlış: 145/131 Hz
    iki ayrı erkek sesi olabilir, d≈3). Cinsiyet: küme medyan F0 ≥ 165 Hz → kadın.
  - Ses tasarımı: 6 erkek + 6 kadın tarifi (`ERKEK[][]`, `KADIN[][]`), kümeye sırayla farklı tarif +
    tohum (1000 + 137·k). TTS çağrısı artık `(tarif, tohum)` alır.
  - **Sıra değişti:** ayırma artık TTS'ten önce (konuşmacı analizi temiz konuşmayı kullanıyor);
    `tts/.imza` (ses ataması özeti) değişirse eski g TTS önbelleği silinir.
  - Ayarlar: `karakter` ve `cinsiyet` (varsayılan 1). `dilEki` artık Dublaj'da tarife ekleniyor.
  - Ölçüm: VoxCPM2 aynı metinle tarife göre medyan F0 → derin erkek 118 Hz, kadın 211 Hz, genç erkek 148 Hz.
    18 gruplu 3 sesli montaj → 3 konuşmacı doğru; tek anlatıcı podcast (240 sn, 60 grup) → 1 konuşmacı;
    sentetik 3 ses → 3 küme; 6 gruplu mikro montaj → 2 küme (az örnek sınırı).

## GitHub yapısı

| Öğe | Değer |
|---|---|
| Release `v1.0.2` | `ObrixDublaj-1.0.2.apk` + `update.json` (güncel) |
| Release `v1.0.1`, `v1.0.0` | önceki APK'lar |
| Release `model-v1` (prerelease) | `UVR-MDX-NET-Inst_HQ_3.onnx` (66.759.214 bayt, sha256 `317554b07fe1ea5279a77f2b1520a41ea4b93432560c4ffd08792c30fddf9adc`) |
| `main/update.json` | imzalı (DUBLAJ-UPDATE-V1) — uygulama güncelleme kapısının kaynağı |

Güncelleme kaynakları (sırayla): raw.githubusercontent → releases/latest/download → jsDelivr.
Yeni sürüm çıkınca **eski kurulumlar kilitlenir** (kod karşılaştırması), "İndir" APK'yı tarayıcıda açar;
uygulama içi kurulum / `REQUEST_INSTALL_PACKAGES` YOKTUR.

## Yayın akışı

```sh
# manifest'te versionCode/versionName artır, sonra:
python3 tools/yayinla.py --notlar "• …"     # derler, release açar, APK+update.json yükler, commit+push
python3 tools/yayinla.py --model            # (bir kez) modeli model-v1 release'ine yükler
```

## Sınıf haritası (saf Java; Android'e bağlı olanlar işaretli)

| Dosya | İş |
|---|---|
| `Fft.java` | 7680 = 512×15 karma tabanlı FFT (+ ters), yerinde |
| `Resample.java` | Kaiser pencereli sinc örnekleme dönüştürücü (parça parça, mutlak indeks) |
| `Atempo.java` | WSOLA perde koruyan hız değiştirme (2048 çerçeve, ±384 arama, adım 4) |
| `Wav.java`, `PcmDosya.java` | WAV oku/yaz; disk üzerinde rastgele erişimli 16-bit PCM (büyük dosya için) |
| `Srt.java` | SRT okuyucu + cümle gruplama (≤10 sn, ≤220 karakter) |
| `Mdx.java` | MDX-Net STFT/ISTFT + ORT çıkarımı; `Mdx.ac()` NNAPI → XNNPACK → CPU düşüşü |
| `Dublaj.java` | Boru hattı: ses → altyazı → TTS → plan → ayırma → karışım → birleştirme |
| `SesCoz.java` ⚙ | MediaCodec ses çözme → 44.1 kHz stereo WAV (parça parça resample) |
| `SesYaz.java` ⚙ | AAC 192 kbps kodlama + video akışı kopyalama (MediaMuxer), zaman sıralı harman |
| `Model.java` ⚙ | Model indirme (GitHub) + SHA-256 doğrulama |
| `Guncelleme.java` ⚙ | İmzalı update.json denetimi + tarayıcıda açma |
| `Kasa.java`, `Json.java`, `Kripto.java` | SharedPreferences, JSON, ECDSA/SHA-256 |
| `Isci.java` ⚙ | Tek iş yürütücü (arka plan iş parçacığı + ana iş parçacığına olay) |
| `DublajServisi.java` ⚙ | Ön plan servisi (`dataSync`), uzun iş boyunca süreci tutar |
| `Kopru.java`, `MainActivity.java` ⚙ | WebView köprüsü, SAF dosya seçimi, MediaStore kaydı |
| `app/assets/ui/index.html` | Arayüz (tek dosya, gömülü CSS/JS) |

## Doğrulamalar (20 Aralık 2026, JVM/masaüstü)

- `TestFft`: 7680 FFT ↔ saf DFT bağıl hata 2,1e-7; gidiş-dönüş 9,3e-7; 0,99 ms/(ileri+geri).
- `TestDsp`: resample SNR 74,7 dB (48k→44,1k), 74,6 dB (44,1k→48k), 73,0 dB (24k→44,1k);
  atempo 1.25: uzunluk tam, frekans 999,7 Hz (1000), RMS oranı 1,000.
- `Mdx` (Java, ORT 1.19.2 Linux): 30 sn örnek → 115 sn (4 iplik, telefon CPU'su ≈ 4× gerçek zaman).
  Python referansıyla korelasyon **0,9989**, fark RMS −58 dB.
- `DublajTesti` uçtan uca (22 sn test videosu, 3 SRT grubu, ffmpeg platform taklidi):
  TTS 3/3, ayırma, karışım, birleştirme → 547 KB MP4; TTS aralıkları −19 dB, boşluklar −34 dB,
  180 Hz fon tonu korunmuş (FFT tepe).
- `TestImza`: update.json imzası `Kripto.dogrula` ile geçerli; içerik bozulunca reddediliyor.

## Tuzaklar

- **Android regex (ICU) ≠ masaüstü JVM:** desende kaçışsız kapanış `}` (ör. `\{[^}]*}`) Android'de
  `PatternSyntaxException` atar. Sınıf ya da `\{…\}` biçimi kullan. `[a-z]` içindeki `}` sorun değil.
- Python `mdx_ayir.py`'de ISTFT normu iki kanal için iki kez toplanıyor; Java'da bir kez → ölçek
  farkı yok (testle doğrulandı).
- `PcmDosya.ac()` başlığı parça parça tarar: ffmpeg'in yazdığı WAV'da `LIST` bloğu olabilir
  (data bloğu offset 40'ta değil).
- Background shell komutları sandbox'ta tek sırayla işleniyor: uzun işler kabuğu kilitler.
- `build.sh` içinde .so dosyaları `-0` (sıkıştırmasız) ve `lib/arm64-v8a/` yoluyla zip'lenmeli.
- `yayinla.py`'de git commit için `-c user.email/user.name` şart (yoksa commit sessiz düşer ve
  push "Everything up-to-date" der → update.json eski sha ile kalır).

## Bekleyen

- Cihazda test (media codec yolu, NNAPI yolu, MediaStore kaydı, ön plan servisi).
- 1.0.0 → 1.0.1: cihazda 1.0.0 kurulu kullanıcı uygulamayı açınca kapı kilitlenir, "İndir" tarayıcıyı açar.
- NNAPI gerçekten hız veriyor mu ölçülecek (log yok; istenirse `Mdx.ac` sonucu UI'ya yazdırılabilir).
- İsteğe bağlı: otomatik altyazı (ASR), çoklu ses/karakter ataması, altyazıyı videodan çıkarma.
