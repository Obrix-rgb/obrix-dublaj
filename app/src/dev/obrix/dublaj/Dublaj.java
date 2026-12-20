package dev.obrix.dublaj;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Dublaj hattı: video sesi → MDX ile konuşma/arka plan ayrımı → SRT grupları →
 * Evren.ai voxcpm2 ile TTS → zamanlama + tempo sıkıştırma → karışım → videoya gömme.
 *
 * Platforma özgü iki adım (ses çözme, video birleştirme) Platform arayüzünden gelir;
 * geri kalan her şey saf Java'dır (masaüstü JVM'de de test edilebilir).
 */
public final class Dublaj {
    public static final int SR = Mdx.SR;

    public interface Platform {
        /** Medyadan sesi 44.1 kHz stereo WAV'a çözer; medya süresini (sn) döndürür. */
        double sesiCoz(String medya, String ciktiWav, Olay o) throws Exception;

        /** Video (medya) + 44.1 stereo karışım WAV → çıktı mp4; video akışı kopyalanır. */
        void birlestir(String medya, String sesWav, String ciktiMp4, Olay o) throws Exception;
    }

    public interface Olay {
        /** @param yuzde 0..100 (aşama içi değil, toplam ilerleme) */
        void rapor(String asama, int yuzde, String metin);

        boolean iptalMi();
    }

    public static final class Ayarlar {
        public String apiUrl = "https://evren-llmapi.ssyz.org.tr/v1/audio/speech";
        public String apiAnahtar = "";
        public String model = "voxcpm2";
        public String sesTarifi = "A clear, warm, natural adult male voice, engaging narrator for a dubbing.";
        public String dilEki = "";       // " The speaker talks in Turkish." gibi dil eki
        public boolean karakterSesi = true; // her konuşmacıya ayrı ses (tarif + tohum)
        public boolean cinsiyet = true;    // F0'a göre kadın/erkek sesi
        public double maksHiz = 1.30;
        public boolean arkaPlanKoru = true;
        public boolean hizliAyirma = true;
        public boolean gpuDene = true;
        public int iplik = 4;
        public String modelYolu;   // .onnx
        public String isKlasoru;
        public String ciktiMp4;
    }

    public static final class Sonuc {
        public String ciktiMp4;
        public int grupSayisi;
        public int hataliGrup;
        public double sureSaniye;
        public String not;
    }

    public static class Iptal extends Exception {
        public Iptal() {
            super("İptal edildi");
        }
    }

    private Dublaj() {
    }

    private static void ilerle(Olay o, String asama, int yuzde, String metin) {
        if (o != null) o.rapor(asama, Math.max(0, Math.min(100, yuzde)), metin);
    }

    public static Sonuc calistir(String medya, String srtYolu, Ayarlar a, Platform p, final Olay o) throws Exception {
        if (a.apiAnahtar == null || a.apiAnahtar.trim().isEmpty()) throw new Exception("API anahtarı girilmemiş");
        if (a.modelYolu == null || !new File(a.modelYolu).isFile()) {
            if (a.arkaPlanKoru) throw new Exception("Ayrım modeli bulunamadı (Ayarlar → modeli indir)");
        }
        File is = new File(a.isKlasoru);
        is.mkdirs();
        File ttsKlasor = new File(is, "tts");
        ttsKlasor.mkdirs();
        Sonuc sonuc = new Sonuc();

        // ------------------------------------------------------------ 1) ses
        ilerle(o, "ses", 2, "Videonun sesi çözülüyor…");
        String sesYol = new File(is, "ses.wav").getAbsolutePath();
        double sure = p.sesiCoz(medya, sesYol, o);
        if (o.iptalMi()) throw new Iptal();
        if (sure <= 1) throw new Exception("Video süresi okunamadı");
        long L;
        try (PcmDosya d = PcmDosya.ac(sesYol)) {
            L = d.uzunluk();
            sure = d.saniye();
        }
        ilerle(o, "ses", 15, "Ses hazır: " + Math.round(sure) + " sn");
        if (o.iptalMi()) throw new Iptal();

        // ------------------------------------------------------------ 2) altyazı
        ilerle(o, "altyazi", 16, "Altyazı okunuyor…");
        String ham = new String(Files.readAllBytes(Paths.get(srtYolu)), StandardCharsets.UTF_8);
        List<Srt.Cue> cues = Srt.oku(ham);
        if (cues.isEmpty()) throw new Exception("Altyazı dosyasında zaman satırı bulunamadı");
        List<Srt.Grup> gruplar = Srt.grupla(cues, 10.0, 220);
        final int n = gruplar.size();
        sonuc.grupSayisi = n;
        ilerle(o, "altyazi", 19, cues.size() + " altyazı satırı → " + n + " cümle grubu");

        // ------------------------------------------------------------ 3) ayırma (arka planı koru)
        // Konuşmacı analizi temiz "konuşma" sinyali istediği için ayırma TTS'ten önce yapılır.
        String zeminYol = new File(is, "zemin.wav").getAbsolutePath();
        if (a.arkaPlanKoru) {
            ilerle(o, "ayirma", 20, "Arka plan ayrılıyor (MDX-Net)… model yükleniyor");
            List<double[]> bolgeler = bolgeler(cues, a.hizliAyirma, sure);
            double toplamOrnek = 0;
            for (double[] b : bolgeler) toplamOrnek += (b[1] - b[0]) * SR;
            try (PcmDosya ses = PcmDosya.ac(sesYol);
                 PcmDosya zemin = PcmDosya.olustur(zeminYol, SR, 2, L);
                 Mdx mdx = Mdx.ac(new File(a.modelYolu), a.gpuDene, a.iplik)) {
                long konum = 0;
                final double[] islenen = {0};
                for (double[] b : bolgeler) {
                    long a0 = Math.max(0, Math.round(b[0] * SR));
                    long b0 = Math.min(L, Math.round(b[1] * SR));
                    if (b0 <= a0) continue;
                    PcmDosya.kopyala(ses, konum, a0, zemin, konum);
                    bolgeAyir(mdx, ses, zemin, a0, b0, bolgeler.size() > 1 || (a0 > 0 || b0 < L),
                            islenen, toplamOrnek, o);
                    konum = b0;
                }
                PcmDosya.kopyala(ses, konum, L, zemin, konum);
            }
            if (o.iptalMi()) throw new Iptal();
            ilerle(o, "ayirma", 54, "Arka plan ayrıldı");
        } else {
            ilerle(o, "ayirma", 54, "Arka plan korunmuyor (yalnız dublaj sesi)");
        }
        if (o.iptalMi()) throw new Iptal();

        // ------------------------------------------------------------ 4) konuşmacılar + cinsiyet
        ilerle(o, "konusmaci", 55, "Konuşmacılar ve cinsiyetler belirleniyor…");
        Konusmacilar.Sonuc ks;
        try (PcmDosya sesD = PcmDosya.ac(sesYol);
             PcmDosya zeminD = a.arkaPlanKoru ? PcmDosya.ac(zeminYol) : null) {
            ks = Konusmacilar.analiz(sesD, zeminD, gruplar, a.cinsiyet, a.karakterSesi, sure);
        }
        ilerle(o, "konusmaci", 57, ks.ozet);
        if (o.iptalMi()) throw new Iptal();

        // ------------------------------------------------------------ 5) TTS
        String[] stem = new String[n];
        for (int i = 0; i < n; i++) stem[i] = new File(ttsKlasor, String.format("g%04d.wav", i)).getAbsolutePath();

        // Ses ataması (konuşmacı → tarif + tohum) degiştiyse eski TTS önbelleği geçersizdir.
        StringBuilder imzaS = new StringBuilder();
        for (int i = 0; i < n; i++) {
            int ki = Math.max(0, Math.min(ks.konusmaci[i], ks.sayi - 1));
            imzaS.append(ki).append(':').append(ks.tohum[ki]).append(';');
        }
        imzaS.append('|').append(a.sesTarifi).append('|').append(a.karakterSesi).append(a.cinsiyet);
        String sesImza = Kripto.sha256Hex(imzaS.toString());
        File imzaDosya = new File(ttsKlasor, ".imza");
        String eskiImza = "";
        if (imzaDosya.isFile()) {
            try {
                eskiImza = new String(Files.readAllBytes(imzaDosya.toPath()), StandardCharsets.UTF_8).trim();
            } catch (Exception ignored) {
            }
        }
        if (!sesImza.equals(eskiImza)) {
            File[] eski = ttsKlasor.listFiles();
            if (eski != null) for (File f : eski) if (f.getName().startsWith("g")) f.delete();
            Files.write(imzaDosya.toPath(), sesImza.getBytes(StandardCharsets.UTF_8));
            ilerle(o, "tts", 57, "Ses ataması değişti — eski seslendirme önbelleği temizlendi");
        }

        final AtomicInteger bitti = new AtomicInteger();
        final AtomicInteger hatali = new AtomicInteger();
        final List<String> hatalar = java.util.Collections.synchronizedList(new ArrayList<>());
        final int izinliHata = Math.max(3, n / 10);
        int calisan = Math.min(4, Math.max(1, n));
        ExecutorService havuz = Executors.newFixedThreadPool(calisan);
        List<Future<?>> isler = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            final int gi = i;
            isler.add(havuz.submit((Runnable) () -> {
                if (o.iptalMi() || hatali.get() > izinliHata) return;
                File f = new File(stem[gi]);
                if (f.isFile() && f.length() > 2000) {
                    bitti.incrementAndGet();
                    return;
                }
                Exception son = null;
                final int ki = Math.max(0, Math.min(ks.konusmaci[gi], ks.sayi - 1));
                String tarif = a.karakterSesi ? ks.tarif[ki] : a.sesTarifi;
                if (a.dilEki != null && !a.dilEki.isEmpty()) tarif = tarif + a.dilEki;
                final String tarifSon = tarif;
                final int tohum = a.karakterSesi ? ks.tohum[ki] : 42;
                for (int d = 0; d < 3; d++) {
                    if (o.iptalMi()) return;
                    try {
                        byte[] ses = ttsIstek(a, gruplar.get(gi).metin, tarifSon, tohum);
                        Wav.Ses s = Wav.oku(ses);
                        float[] mono = monola(s);
                        float[] c = Resample.cevir(mono, s.sr, SR);
                        if (c.length < 400) throw new IOException("TTS sesi çok kısa");
                        Wav.yaz(f.getAbsolutePath(), new float[][]{c}, c.length, SR);
                        bitti.incrementAndGet();
                        return;
                    } catch (Exception e) {
                        son = e;
                        try {
                            Thread.sleep(700L * (d + 1));
                        } catch (InterruptedException ie) {
                            return;
                        }
                    }
                }
                hatali.incrementAndGet();
                hatalar.add("grup " + gi + ": " + (son == null ? "?" : son.getMessage()));
            }));
        }
        havuz.shutdown();
        while (!havuz.awaitTermination(400, TimeUnit.MILLISECONDS)) {
            if (o.iptalMi()) {
                havuz.shutdownNow();
                throw new Iptal();
            }
            ilerle(o, "tts", 58 + 21 * bitti.get() / n,
                    "Seslendiriliyor… " + bitti.get() + "/" + n + (hatali.get() > 0 ? " (" + hatali.get() + " hata)" : ""));
        }
        if (o.iptalMi()) throw new Iptal();
        int yarim = n - bitti.get() - hatali.get();
        if (yarim > 0) {
            throw new Exception("TTS yarıda kaldı: " + yarim + " grup seslendirilemedi (" + (hatalar.isEmpty() ? "ağ?" : hatalar.get(0)) + ")");
        }
        sonuc.hataliGrup = hatali.get();
        ilerle(o, "tts", 79, "Seslendirme tamam: " + (n - hatali.get()) + "/" + n + " grup" + (hatali.get() > 0 ? " (" + hatali.get() + " hata atlandı)" : ""));

        // ------------------------------------------------------------ 6) plan + atempo + seviye
        ilerle(o, "plan", 80, "Zamanlama planı hazırlanıyor…");
        double[][] plan = new double[n][];  // {st, dd}  (st<0 = atla)
        double imlec = 0;
        int hizlandirilan = 0;
        for (int i = 0; i < n; i++) {
            if (o.iptalMi()) throw new Iptal();
            String yol = stem[i];
            if (hatali.get() > 0 && !new File(yol).isFile()) {
                plan[i] = null;
                continue;
            }
            double d = sureOf(yol);
            double st = Math.max(gruplar.get(i).bas, imlec);
            if (st > sure - 0.15) {
                plan[i] = null;
                continue;
            }
            double sonraki = (i + 1 < n) ? gruplar.get(i + 1).bas : sure;
            double alt = Math.max(0.05, sonraki - st);
            double sp = Math.min(Math.max(d / alt, 1.0), a.maksHiz);
            File hazir = new File(ttsKlasor, String.format("g%04d.hazir", i));
            float[] x = okuMono(yol);
            if (!hazir.exists()) {
                if (sp > 1.001) {
                    x = Atempo.degistir(x, sp);
                    hizlandirilan++;
                }
                double r = 0;
                for (float v : x) r += v * v;
                r = Math.sqrt(r / Math.max(1, x.length));
                float kazanc = (float) Math.min(6.0, Math.max(0.25, 0.11 / Math.max(1e-4, r)));
                if (Math.abs(kazanc - 1) > 0.03) for (int j = 0; j < x.length; j++) x[j] *= kazanc;
                Wav.yaz(yol, new float[][]{x}, x.length, SR);
                hazir.createNewFile();
            } else {
                // önceki oturumdan hazır: uzunluk dosyadan
                x = null;
            }
            double dd = sureOf(yol);
            plan[i] = new double[]{st, dd};
            imlec = st + dd;
            if ((i % 25) == 0) ilerle(o, "plan", 80, "Zamanlama planı… " + (i + 1) + "/" + n);
        }
        ilerle(o, "plan", 85, "Plan hazır (" + hizlandirilan + " grup hızlandırıldı)");

        // ------------------------------------------------------------ 7) karışım
        String karisimYol = new File(is, "karisim.wav").getAbsolutePath();
        ilerle(o, "karisim", 86, "Karışım hazırlanıyor…");
        float tepe = karis(a.arkaPlanKoru ? zeminYol : null, gruplar, plan, stem, karisimYol, L, o,
                new int[]{86}, new int[]{96});
        if (o.iptalMi()) throw new Iptal();
        ilerle(o, "karisim", 96, "Karışım hazır (tepe " + String.format("%.2f", tepe) + ")");

        // ------------------------------------------------------------ 8) birleştir
        ilerle(o, "birlestir", 97, "Video birleştiriliyor (görüntü kopyalanıyor)…");
        p.birlestir(medya, karisimYol, a.ciktiMp4, o);
        if (o.iptalMi()) throw new Iptal();
        ilerle(o, "birlestir", 100, "Dublajlı video hazır");
        sonuc.ciktiMp4 = a.ciktiMp4;
        sonuc.sureSaniye = sure;
        sonuc.not = "MDX: " + (a.arkaPlanKoru ? "açık" : "kapalı") + " · " + n + " grup · " + ks.ozet;
        return sonuc;
    }

    // ================================================================ TTS
    static byte[] ttsIstek(Ayarlar a, String metin, String tarif, int tohum) throws IOException {
        String govde = Json.yaz(Json.nesne(
                "model", a.model,
                "input", metin,
                "voice", "default",
                "response_format", "wav",
                "speed", 1.0,
                "instructions", tarif,
                "seed", tohum));
        HttpURLConnection c = (HttpURLConnection) new URL(a.apiUrl).openConnection();
        c.setConnectTimeout(30000);
        c.setReadTimeout(300000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Authorization", "Bearer " + a.apiAnahtar);
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        c.setRequestProperty("Accept", "audio/wav");
        byte[] g = govde.getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(g.length);
        try (OutputStream os = c.getOutputStream()) {
            os.write(g);
        }
        int kod = c.getResponseCode();
        if (kod != 200) {
            String h = "";
            try (InputStream e = c.getErrorStream()) {
                if (e != null) h = new String(e.readAllBytes(), StandardCharsets.UTF_8);
            } catch (Exception ignored) {
            }
            if (h.length() > 400) h = h.substring(0, 400);
            throw new IOException("HTTP " + kod + " " + h.replace('\n', ' '));
        }
        byte[] ses;
        try (InputStream in = c.getInputStream()) {
            ses = in.readAllBytes();
        }
        if (ses.length < 1000) throw new IOException("Ses çok kısa (" + ses.length + " bayt)");
        return ses;
    }

    static float[] monola(Wav.Ses s) {
        if (s.kanal == 1 || s.x.length == 1) return s.x[0];
        float[] m = new float[s.n];
        for (int c = 0; c < s.kanal; c++) {
            float[] x = s.x[c];
            for (int i = 0; i < s.n; i++) m[i] += x[i] / s.kanal;
        }
        return m;
    }

    static double sureOf(String wavYol) throws IOException {
        try (PcmDosya d = PcmDosya.ac(wavYol)) {
            return d.saniye();
        }
    }

    static float[] okuMono(String wavYol) throws IOException {
        try (PcmDosya d = PcmDosya.ac(wavYol)) {
            return d.okuMono(0, (int) d.uzunluk());
        }
    }

    // ================================================================ Ayırma
    /** Bölgeler: [bas, son] (sn). Hızlı modda yalnız konuşma aralıkları (+/- 0.6 sn, 1 sn'den yakın boşluklar birleşir). */
    static List<double[]> bolgeler(List<Srt.Cue> cues, boolean hizli, double sure) {
        List<double[]> b = new ArrayList<>();
        if (!hizli) {
            b.add(new double[]{0, sure});
            return b;
        }
        double pad = 0.6, birlestir = 1.0;
        double curA = -1, curB = -1;
        for (Srt.Cue c : cues) {
            double a = Math.max(0, c.bas - pad), e = Math.min(sure, c.son + pad);
            if (curA < 0) {
                curA = a;
                curB = e;
            } else if (a <= curB + birlestir) {
                curB = Math.max(curB, e);
            } else {
                b.add(new double[]{curA, curB});
                curA = a;
                curB = e;
            }
        }
        if (curA >= 0) b.add(new double[]{curA, curB});
        return b;
    }

    private static final long PARCA = 20L * SR;      // 20 sn'lik parça
    private static final long ORTUSME = 13L * Mdx.HOP; // ~0.30 sn

    static void bolgeAyir(Mdx mdx, PcmDosya ses, PcmDosya zemin, long a, long b, boolean kenarYumusat,
                          double[] islenen, double toplam, final Olay o) throws Exception {
        Mdx.Ilerleme mdxIl = new Mdx.Ilerleme() {
            @Override
            public void rapor(int yuzde) {
            }

            @Override
            public boolean iptalMi() {
                return o.iptalMi();
            }
        };
        long pos = a;
        int fade = 8820; // 0.2 sn
        int sayac = 0;
        while (pos < b) {
            if (o.iptalMi()) return;
            long c0 = pos, c1 = Math.min(b, pos + PARCA);
            long r0 = Math.max(a, c0 - ORTUSME), r1 = Math.min(b, c1 + ORTUSME);
            int n = (int) (r1 - r0);
            float[][] parca = new float[2][n];
            ses.oku(r0, parca, n);
            float[][] inst = mdx.ayir(parca, n, mdxIl);
            if (o.iptalMi()) return;
            int m = (int) (c1 - c0);
            float[][] y = new float[2][m];
            for (int ch = 0; ch < 2; ch++) System.arraycopy(inst[ch], (int) (c0 - r0), y[ch], 0, m);
            if (kenarYumusat) {
                float[][] orig = new float[2][fade];
                if (c0 == a) {
                    int f = Math.min(fade, m);
                    ses.oku(c0, orig, f);
                    for (int i = 0; i < f; i++) {
                        float g = i / (float) f;
                        y[0][i] = orig[0][i] * (1 - g) + y[0][i] * g;
                        y[1][i] = orig[1][i] * (1 - g) + y[1][i] * g;
                    }
                }
                if (c1 == b) {
                    int f = Math.min(fade, m);
                    ses.oku(c1 - f, orig, f);
                    for (int i = 0; i < f; i++) {
                        float g = i / (float) f;
                        y[0][m - f + i] = orig[0][i] * g + y[0][m - f + i] * (1 - g);
                        y[1][m - f + i] = orig[1][i] * g + y[1][m - f + i] * (1 - g);
                    }
                }
            }
            zemin.yaz(c0, y, m);
            islenen[0] += m;
            sayac++;
            ilerle(o, "ayirma", 54 + (int) (34.0 * islenen[0] / Math.max(1, toplam)),
                    "Arka plan ayrılıyor… " + (int) (100.0 * islenen[0] / Math.max(1, toplam)) + "%");
            pos = c1;
        }
    }

    // ================================================================ Karışım
    static float karis(String zeminYol, List<Srt.Grup> gruplar, double[][] plan, String[] stem,
                       String karisimYol, long L, Olay o, int[] yuzdeBas, int[] yuzdeSon) throws Exception {
        final float DUCK = 0.70f;       // konuşma sırasında arka plan -3 dB
        final int RAMP = (int) (0.12 * SR);
        float tepe = 0;
        try (PcmDosya zemin = zeminYol == null ? null : PcmDosya.ac(zeminYol);
             PcmDosya cikti = PcmDosya.olustur(karisimYol, SR, 2, L)) {
            long parca = SR; // 1 sn'lik parçalar
            int n = gruplar.size();
            int gi = 0;
            for (long c0 = 0; c0 < L; c0 += parca) {
                if (o.iptalMi()) throw new Iptal();
                int m = (int) Math.min(parca, L - c0);
                float[][] x = new float[2][m];
                if (zemin != null) zemin.oku(c0, x, m);
                // --- ducking zarfı
                float[] g = new float[m];
                java.util.Arrays.fill(g, 1f);
                for (int i = 0; i < n; i++) {
                    if (plan[i] == null) continue;
                    double st = plan[i][0], ed = st + plan[i][1];
                    if (ed + RAMP / (double) SR < c0 / (double) SR || st - RAMP / (double) SR > (c0 + m) / (double) SR) continue;
                    long s0 = Math.max(0, Math.round(st * SR) - RAMP - c0);
                    long s1 = Math.min(m, Math.round(ed * SR) + RAMP - c0);
                    for (long t = Math.max(0, s0); t < s1; t++) {
                        long abs = c0 + t;
                        double mesafe = Math.min(abs - (Math.round(st * SR) - RAMP), (Math.round(ed * SR) + RAMP) - abs);
                        float k = (float) Math.max(0, Math.min(1, mesafe / (double) RAMP));
                        float hedef = DUCK + (1 - DUCK) * k;
                        if (hedef < g[(int) t]) g[(int) t] = hedef;
                    }
                }
                for (int i = 0; i < m; i++) {
                    x[0][i] *= g[i];
                    x[1][i] *= g[i];
                }
                // --- TTS parçaları
                while (gi < n && plan[gi] != null && (plan[gi][0] + plan[gi][1]) * SR <= c0) gi++;
                for (int i = gi; i < n; i++) {
                    if (plan[i] == null) continue;
                    long s0 = Math.round(plan[i][0] * SR), s1 = s0 + Math.round(plan[i][1] * SR);
                    if (s0 >= c0 + m) break;
                    long kBas = Math.max(s0, c0), kSon = Math.min(s1, c0 + m);
                    if (kSon <= kBas) continue;
                    try (PcmDosya d = PcmDosya.ac(stem[i])) {
                        float[] buf = d.okuMono(kBas - s0, (int) (kSon - kBas));
                        for (int j = 0; j < buf.length; j++) {
                            int t = (int) (kBas - c0) + j;
                            x[0][t] += buf[j];
                            x[1][t] += buf[j];
                        }
                    }
                }
                for (int i = 0; i < m; i++) {
                    float v = Math.abs(x[0][i]);
                    if (v > tepe) tepe = v;
                    v = Math.abs(x[1][i]);
                    if (v > tepe) tepe = v;
                }
                cikti.yaz(c0, x, m);
                int yz = yuzdeBas[0] + (int) ((yuzdeSon[0] - yuzdeBas[0]) * (c0 + m) / (double) L);
                ilerle(o, "karisim", yz, "Karıştırılıyor… " + (int) (100.0 * (c0 + m) / L) + "%");
            }
            // --- tepe kırpma (gerekirse ikinci geçiş)
            if (tepe > 0.97f) {
                float k = 0.97f / tepe;
                try (PcmDosya c = PcmDosya.ac(karisimYol)) {
                    float[][] b = new float[2][(int) parca];
                    for (long p0 = 0; p0 < L; p0 += parca) {
                        int m = (int) Math.min(parca, L - p0);
                        c.oku(p0, b, m);
                        for (int i = 0; i < m; i++) {
                            b[0][i] *= k;
                            b[1][i] *= k;
                        }
                        c.yaz(p0, b, m);
                    }
                }
                tepe = 0.97f;
            }
        }
        return tepe;
    }
}
