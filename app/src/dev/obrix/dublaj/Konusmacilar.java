package dev.obrix.dublaj;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Konuşmacı ayrımı (hafif, model gerektirmez): her cümle grubunun konuşma sesinden
 * temel frekans (F0, otokorelasyon), sesli kare oranı ve parlaklık (sıfır geçişi) çıkarılır;
 * özellik vektörleri k-ortalamalar ile kümelenir. Her kümeye bir "konuşmacı" düşer.
 *
 * Cinsiyet: kümenin medyan F0'ı ≥ 165 Hz ise kadın, değilse erkek (bir cümlede konuşan tek
 * kişidir; eşik F0 dağılımlarının ortasındadır). Kadın/erkek havuzlarından her kümeye
 * farklı bir VoxCPM2 "ses tasarımı" tarifi ve farklı bir tohum atanır.
 */
public final class Konusmacilar {
    public static final double KADIN_ESIK = 165.0;
    private static final int KARE = 2048, ATLAMA = 1024;
    private static final int LAG_BAS = 116, LAG_SON = 630; // 44100/116≈380 Hz, 44100/630≈70 Hz

    public static final String[][] ERKEK = {
            {"A warm, deep adult male voice, calm and confident, documentary narrator.", "erkek", "derin, sakin yetişkin erkek"},
            {"A bright, energetic young adult male voice, friendly and quick, like a YouTube host.", "erkek", "genç, canlı erkek"},
            {"A mature, slightly raspy male voice with a storyteller's tone.", "erkek", "olgun, hafif boğuk erkek"},
            {"A soft, gentle young male voice, cheerful and light.", "erkek", "yumuşak, genç erkek"},
            {"A loud, expressive adult male voice, excited and playful.", "erkek", "yüksek, neşeli erkek"},
            {"A low, slow, serious adult male voice, news-anchor style.", "erkek", "kalın, ciddi erkek"},
    };
    public static final String[][] KADIN = {
            {"A clear, warm adult female voice, confident and expressive.", "kadın", "net, sıcak yetişkin kadın"},
            {"A bright, cheerful young female voice, energetic and friendly.", "kadın", "genç, neşeli kadın"},
            {"A calm, mature female voice, low and soothing, documentary style.", "kadın", "olgun, sakin kadın"},
            {"A bright, playful young female voice, light and lively.", "kadın", "şımarık, canlı genç kadın"},
            {"A soft, gentle adult female voice, warm and empathetic.", "kadın", "yumuşak, şefkatli kadın"},
            {"A crisp, professional adult female voice, news-anchor style.", "kadın", "profesyonel, net kadın"},
    };

    public static final class Sonuc {
        /** Grup başına konuşmacı kimliği (0..sayi-1). */
        public int[] konusmaci;
        /** Grup başına medyan F0 (Hz; 0 = bulunamadı). */
        public double[] f0;
        public int sayi;
        public String[] cinsiyet;
        public String[] tarif;
        public int[] tohum;
        public String ozet = "";
    }

    private Konusmacilar() {
    }

    /**
     * @param ses    videonun tam sesi (44.1 kHz, stereo veya mono)
     * @param zemin  arka plan (varsa); konuşma = ses - zemin. null ise ses olduğu gibi kullanılır.
     */
    public static Sonuc analiz(PcmDosya ses, PcmDosya zemin, List<Srt.Grup> gruplar,
                               boolean cinsiyetAyir, boolean karakterAyir, double sure) {
        int n = gruplar.size();
        Sonuc s = new Sonuc();
        s.konusmaci = new int[n];
        Arrays.fill(s.konusmaci, -1);
        s.f0 = new double[n];
        if (!karakterAyir || n < 2) {
            s.sayi = 1;
            s.cinsiyet = new String[]{"erkek"};
            s.tarif = new String[]{ERKEK[0][0]};
            s.tohum = new int[]{42};
            s.ozet = "tek ses";
            return s;
        }
        // ---- özellikler
        double[][] oz = new double[n][];
        boolean[] gecerli = new boolean[n];
        int gecerliSayi = 0;
        for (int i = 0; i < n; i++) {
            Srt.Grup g = gruplar.get(i);
            double bas = Math.max(0, g.bas - 0.05), son = Math.min(sure, g.son + 0.10);
            int adet = (int) Math.min(20 * Dublaj.SR, Math.round((son - bas) * Dublaj.SR));
            if (adet < Dublaj.SR / 3) continue;
            float[] x;
            try {
                x = parca(ses, zemin, (long) (bas * Dublaj.SR), adet);
            } catch (IOException e) {
                continue;
            }
            double[] f = ozellik(x);
            s.f0[i] = f[0];
            if (f[0] > 0) {
                oz[i] = new double[]{Math.log(f[0] / 120.0) / Math.log(2.0), f[1], f[2]};
                gecerli[i] = true;
                gecerliSayi++;
            }
        }
        if (gecerliSayi < 4) {
            // ses bulunamadı: tek erkek ses
            s.sayi = 1;
            s.cinsiyet = new String[]{"erkek"};
            s.tarif = new String[]{ERKEK[0][0]};
            s.tohum = new int[]{42};
            s.ozet = "perde bulunamadı → tek ses";
            return s;
        }
        // ---- normalleştir
        double[] orto = new double[3], std = new double[3];
        for (int d = 0; d < 3; d++) {
            double t = 0;
            for (int i = 0; i < n; i++) if (gecerli[i]) t += oz[i][d];
            orto[d] = t / gecerliSayi;
            double q = 0;
            for (int i = 0; i < n; i++) if (gecerli[i]) q += (oz[i][d] - orto[d]) * (oz[i][d] - orto[d]);
            std[d] = Math.sqrt(q / gecerliSayi) + 1e-6;
        }
        double[][] X = new double[n][];
        for (int i = 0; i < n; i++) {
            if (!gecerli[i]) continue;
            X[i] = new double[3];
            for (int d = 0; d < 3; d++) X[i][d] = (oz[i][d] - orto[d]) / std[d];
        }
        // ---- k = 1..4, siluet ile seç
        // Küçük kümeler (birkaç uç grup) sahte bölünmedir → o k reddedilir.
        int enKucuk = Math.max(2, (int) Math.ceil(0.05 * gecerliSayi));
        int enIyiK = 1;
        double enIyiSkor = -2;
        int[] enIyiEtiket = new int[n];
        Arrays.fill(enIyiEtiket, -1);
        double enIyiKumeF0 = orto[0];
        double[] enIyiF0 = null;
        for (int k = 1; k <= 4 && k <= gecerliSayi; k++) {
            if (k > 1 && k * enKucuk > gecerliSayi) break;
            int[] et = kumele(X, gecerli, k);
            if (k > 1) {
                int[] boyut = new int[k];
                for (int i = 0; i < n; i++) if (gecerli[i]) boyut[et[i]]++;
                boolean kucukVar = false;
                for (int q = 0; q < k; q++) if (boyut[q] < enKucuk) kucukVar = true;
                if (kucukVar) continue;
            }
            double sk = k == 1 ? 0.0 : siluet(X, gecerli, et, k);
            // hafif ceza: gereksiz bölmeyi engelle
            double puan = sk - 0.04 * (k - 1);
            if (k == 1 || puan > enIyiSkor) {
                enIyiSkor = puan;
                enIyiK = k;
                enIyiEtiket = et;
            }
        }
        s.konusmaci = enIyiEtiket;
        s.sayi = enIyiK;

        // ---- boş kalan grupları (perde bulunamayan) komşusuna ya da 0'a bağla
        int son = 0;
        for (int i = 0; i < n; i++) {
            if (s.konusmaci[i] >= 0) son = s.konusmaci[i];
            else s.konusmaci[i] = son;
        }

        // ---- birleştirme: aynı konuşmacının cümleleri arasındaki doğal oynamayı yeni konuşmacı
        // sayma. Ölçüt: (log F0, parlaklık, seslilik) uzayında küme merkezleri çok yakınsa birleştir.
        double[] kumeF0 = new double[enIyiK];
        double[][] merkez = new double[enIyiK][];
        boolean[] dolu = new boolean[enIyiK];
        for (int k = 0; k < enIyiK; k++) {
            kumeF0[k] = kumeMedyan(s.konusmaci, s.f0, n, k);
            double[] c = new double[3];
            int say = 0;
            for (int i = 0; i < n; i++) if (s.konusmaci[i] == k && gecerli[i]) {
                for (int d = 0; d < 3; d++) c[d] += X[i][d];
                say++;
            }
            if (say > 0) {
                for (int d = 0; d < 3; d++) c[d] /= say;
                merkez[k] = c;
                dolu[k] = true;
            }
        }
        boolean birlesti = true;
        while (birlesti && enIyiK > 1) {
            birlesti = false;
            dis:
            for (int x1 = 0; x1 < enIyiK; x1++) {
                if (!dolu[x1]) continue;
                for (int x2 = x1 + 1; x2 < enIyiK; x2++) {
                    if (!dolu[x2]) continue;
                    // Ölçüt: özellik uzayında çok yakın kümeler (aynı sesin iki parçası) birleşir.
                    // Yalnızca F0 oranına bakmak yanlış olur: iki farklı erkek sesi (ör. 145/131 Hz)
                    // perdede yakın ama parlaklık/seslilikte uzaktır (d ≈ 3) ve ayrı kalmalıdır.
                    double d = Math.sqrt(dist2(merkez[x1], merkez[x2]));
                    if (d < 0.60) {
                        for (int i = 0; i < n; i++) if (s.konusmaci[i] == x2) s.konusmaci[i] = x1;
                        kumeF0[x1] = kumeMedyan(s.konusmaci, s.f0, n, x1);
                        double[] c = new double[3];
                        int say = 0;
                        for (int i = 0; i < n; i++) if (s.konusmaci[i] == x1 && gecerli[i]) {
                            for (int dd = 0; dd < 3; dd++) c[dd] += X[i][dd];
                            say++;
                        }
                        if (say > 0) {
                            for (int dd = 0; dd < 3; dd++) c[dd] /= say;
                            merkez[x1] = c;
                        }
                        kumeF0[x2] = 0;
                        dolu[x2] = false;
                        birlesti = true;
                        break dis;
                    }
                }
            }
        }
        // ---- yeniden numaralandır (boşalan kimlikleri atla)
        int[] yeni = new int[enIyiK];
        Arrays.fill(yeni, -1);
        int yeniSayi = 0;
        for (int i = 0; i < n; i++) {
            int k = s.konusmaci[i];
            if (yeni[k] < 0) yeni[k] = yeniSayi++;
            s.konusmaci[i] = yeni[k];
        }
        int eskiK = enIyiK;
        enIyiK = yeniSayi;
        double[] kumeF0b = new double[enIyiK];
        for (int k = 0; k < eskiK; k++) if (yeni[k] >= 0) kumeF0b[yeni[k]] = kumeF0[k];
        kumeF0 = kumeF0b;
        s.sayi = enIyiK;

        // ---- her kümenin cinsiyeti ve sesi
        s.cinsiyet = new String[enIyiK];
        s.tarif = new String[enIyiK];
        s.tohum = new int[enIyiK];
        int erkekSira = 0, kadinSira = 0;
        StringBuilder ozet = new StringBuilder();
        for (int k = 0; k < enIyiK; k++) {
            boolean kadin = cinsiyetAyir && kumeF0[k] >= KADIN_ESIK;
            String[][] havuz = kadin ? KADIN : ERKEK;
            int sira = kadin ? kadinSira++ : erkekSira++;
            String[] sec = havuz[sira % havuz.length];
            s.cinsiyet[k] = kadin ? "kadın" : "erkek";
            s.tarif[k] = sec[0];
            s.tohum[k] = 1000 + k * 137;
            if (ozet.length() > 0) ozet.append(", ");
            ozet.append("K").append(k + 1).append(": ").append(kadin ? "kadın" : "erkek")
                    .append(kumeF0[k] > 0 ? String.format(" %dHz", Math.round(kumeF0[k])) : " ?")
                    .append(" (").append(sec[2]).append(")");
        }
        s.ozet = enIyiK + " konuşmacı — " + ozet;
        return s;
    }

    /** Belirli bir kümenin üyelerinin medyan F0'ı (yoksa 0). */
    static double kumeMedyan(int[] etiket, double[] f0, int n, int kume) {
        double[] v = new double[n];
        int c = 0;
        for (int i = 0; i < n; i++) if (etiket[i] == kume && f0[i] > 0) v[c++] = f0[i];
        if (c == 0) return 0;
        Arrays.sort(v, 0, c);
        return v[c / 2];
    }

    /** ses (ve zemin) dosyasından [bas, bas+adet) mono konuşma sinyali. */
    static float[] parca(PcmDosya ses, PcmDosya zemin, long bas, int adet) throws IOException {
        float[] m = new float[adet];
        if (ses.kanal == 1) {
            ses.oku(bas, new float[][]{m}, adet);
        } else {
            float[][] st = new float[ses.kanal][adet];
            ses.oku(bas, st, adet);
            for (int i = 0; i < adet; i++) {
                float v = 0;
                for (int c = 0; c < ses.kanal; c++) v += st[c][i];
                m[i] = v / ses.kanal;
            }
        }
        if (zemin != null && zemin.kanal == ses.kanal && zemin.uzunluk() > 0) {
            float[][] z = new float[zemin.kanal][adet];
            zemin.oku(bas, z, adet);
            for (int i = 0; i < adet; i++) {
                float v = 0;
                for (int c = 0; c < zemin.kanal; c++) v += z[c][i];
                m[i] -= v / zemin.kanal;
            }
        }
        return m;
    }

    /** {medyanF0 (Hz, 0=yok), sıfır geçişi oranı (0..1), sesli kare oranı} */
    static double[] ozellik(float[] x) {
        int kareSay = Math.max(0, (x.length - KARE) / ATLAMA + 1);
        double[] f0lar = new double[kareSay];
        int f0Say = 0, sesli = 0;
        long zc = 0;
        for (int k = 0; k < kareSay; k++) {
            int o = k * ATLAMA;
            double e = 0;
            for (int i = 0; i < KARE; i++) e += x[o + i] * x[o + i];
            if (e / KARE < 1e-6) continue;
            // sıfır geçişi
            for (int i = 1; i < KARE; i++) if ((x[o + i - 1] < 0) != (x[o + i] < 0)) zc++;
            double en = otokorelasyonF0(x, o);
            if (en > 0) {
                f0lar[f0Say++] = en;
                sesli++;
            }
        }
        double f0 = 0;
        if (f0Say >= 4) {
            Arrays.sort(f0lar, 0, f0Say);
            f0 = f0lar[f0Say / 2];
        }
        double zcr = kareSay > 0 ? (double) zc / ((double) kareSay * KARE) : 0;
        double sesliOran = kareSay > 0 ? (double) sesli / kareSay : 0;
        return new double[]{f0, zcr, sesliOran};
    }

    /** Bir kare (2048 örnek) için otokorelasyonla F0; yoksa 0. */
    static double otokorelasyonF0(float[] x, int o) {
        // DC'yi at
        double ort = 0;
        for (int i = 0; i < KARE; i++) ort += x[o + i];
        ort /= KARE;
        double[] v = new double[KARE];
        double e0 = 0;
        for (int i = 0; i < KARE; i++) {
            v[i] = x[o + i] - ort;
            e0 += v[i] * v[i];
        }
        if (e0 < 1e-6) return 0;
        int enIyiLag = -1;
        double enIyi = 0;
        double[] r = new double[LAG_SON + 1];
        for (int lag = LAG_BAS; lag <= LAG_SON; lag++) {
            double num = 0, e1 = 0;
            int n = KARE - lag;
            for (int i = 0; i < n; i++) {
                num += v[i] * v[i + lag];
                e1 += v[i + lag] * v[i + lag];
            }
            double rr = num / Math.sqrt(e0 * e1 + 1e-12);
            r[lag] = rr;
            if (rr > enIyi) {
                enIyi = rr;
                enIyiLag = lag;
            }
        }
        if (enIyiLag < 0 || enIyi < 0.55) return 0;
        // oktav hatası: en büyüğün %88'ine ulaşan daha kısa gecikme (daha yüksek perde) varsa onu seç
        for (int lag = LAG_BAS + 2; lag < enIyiLag; lag++) {
            if (r[lag] >= r[enIyiLag] * 0.88 && r[lag] >= r[lag - 1] && r[lag] >= r[lag + 1]) {
                enIyiLag = lag;
                break;
            }
        }
        double f = (double) Dublaj.SR / enIyiLag;
        if (f < 70 || f > 380) return 0;
        return f;
    }

    // ------------------------------------------------------------- k-ortalamalar
    static int[] kumele(double[][] X, boolean[] gecerli, int k) {
        int n = X.length;
        List<Integer> gecerliIdx = new ArrayList<>();
        for (int i = 0; i < n; i++) if (gecerli[i]) gecerliIdx.add(i);
        int m = gecerliIdx.size();
        double[][] c = new double[k][3];
        // deterministik başlangıç: ilk merkez ilk geçerli, sonrakiler en uzak nokta
        c[0] = X[gecerliIdx.get(0)].clone();
        boolean[] sec = new boolean[m];
        sec[0] = true;
        for (int j = 1; j < k; j++) {
            int enUzak = -1;
            double enUzakD = -1;
            for (int t = 0; t < m; t++) {
                if (sec[t]) continue;
                double dmin = 1e300;
                for (int q = 0; q < j; q++) dmin = Math.min(dmin, dist2(X[gecerliIdx.get(t)], c[q]));
                if (dmin > enUzakD) {
                    enUzakD = dmin;
                    enUzak = t;
                }
            }
            sec[enUzak] = true;
            c[j] = X[gecerliIdx.get(enUzak)].clone();
        }
        int[] et = new int[n];
        Arrays.fill(et, -1);
        for (int tur = 0; tur < 40; tur++) {
            boolean degisti = false;
            for (int t = 0; t < m; t++) {
                int i = gecerliIdx.get(t);
                int enIyi = 0;
                double enIyiD = 1e300;
                for (int q = 0; q < k; q++) {
                    double d = dist2(X[i], c[q]);
                    if (d < enIyiD) {
                        enIyiD = d;
                        enIyi = q;
                    }
                }
                if (et[i] != enIyi) {
                    et[i] = enIyi;
                    degisti = true;
                }
            }
            double[][] t = new double[k][3];
            int[] say = new int[k];
            for (int tt = 0; tt < m; tt++) {
                int i = gecerliIdx.get(tt);
                int q = et[i];
                for (int d = 0; d < 3; d++) t[q][d] += X[i][d];
                say[q]++;
            }
            for (int q = 0; q < k; q++) {
                if (say[q] > 0) for (int d = 0; d < 3; d++) c[q][d] = t[q][d] / say[q];
            }
            if (!degisti) break;
        }
        return et;
    }

    static double dist2(double[] a, double[] b) {
        double s = 0;
        for (int i = 0; i < a.length; i++) s += (a[i] - b[i]) * (a[i] - b[i]);
        return s;
    }

    /** Basit siluet (ortalama siluet skoru, -1..1). */
    static double siluet(double[][] X, boolean[] gecerli, int[] et, int k) {
        int n = X.length;
        double toplam = 0;
        int say = 0;
        for (int i = 0; i < n; i++) {
            if (!gecerli[i]) continue;
            int ki = et[i];
            double a = 0, b = 1e300;
            int ai = 0, bi = 0;
            for (int j = 0; j < n; j++) {
                if (j == i || !gecerli[j]) continue;
                double d = Math.sqrt(dist2(X[i], X[j]));
                if (et[j] == ki) {
                    a += d;
                    ai++;
                } else b = Math.min(b, d);
            }
            if (ai == 0 || b > 1e299) continue;
            a /= ai;
            toplam += (b - a) / Math.max(a, b);
            say++;
        }
        return say == 0 ? 0 : toplam / say;
    }
}
