package dev.obrix.dublaj;

/**
 * Pencere fonksiyonlu sinc (Kaiser) örnekleme oranı dönüştürücü.
 * Hem tam dizide hem de dosyadan parça parça okurken (mutlak çıkış indeksiyle) kullanılır.
 */
public final class Resample {
    private static final int TAPS = 24;
    private static final int YARI = TAPS / 2;
    private static final double KESIM = 0.94;
    private static final double[] KAISER = new double[TAPS + 1]; // offset -YARI..YARI

    static {
        double beta = 8.0;
        double i0b = besselI0(beta);
        for (int o = -YARI; o <= YARI; o++) {
            double u = (double) o / YARI;
            double r = u * u;
            if (r >= 1.0) {
                KAISER[o + YARI] = 0;
            } else {
                KAISER[o + YARI] = besselI0(beta * Math.sqrt(1.0 - r)) / i0b;
            }
        }
    }

    private Resample() {
    }

    private static double besselI0(double x) {
        double toplam = 1.0, t = 1.0;
        for (int k = 1; k < 30; k++) {
            t *= (x / (2 * k)) * (x / (2 * k));
            toplam += t;
            if (t < 1e-12 * toplam) break;
        }
        return toplam;
    }

    private static double sinc(double x) {
        if (Math.abs(x) < 1e-9) return 1.0;
        double p = Math.PI * x;
        return Math.sin(p) / p;
    }

    public static float[] cevir(float[] x, int girisSr, int cikisSr) {
        if (girisSr == cikisSr) return x.clone();
        long cikisUzun = Math.round((double) x.length * cikisSr / girisSr);
        float[] y = new float[(int) cikisUzun];
        parca(x, 0, girisSr, cikisSr, 0, cikisUzun, y, 0);
        return y;
    }

    public static float[][] cevir(float[][] x, int L, int girisSr, int cikisSr) {
        if (girisSr == cikisSr) {
            float[][] y = new float[x.length][L];
            for (int c = 0; c < x.length; c++) System.arraycopy(x[c], 0, y[c], 0, L);
            return y;
        }
        int n = x.length;
        long cikisUzun = Math.round((double) L * cikisSr / girisSr);
        float[][] y = new float[n][(int) cikisUzun];
        for (int c = 0; c < n; c++) parca(x[c], 0, girisSr, cikisSr, 0, cikisUzun, y[c], 0);
        return y;
    }

    /**
     * Mutlak çıkış indeksleri [tBas, tSon) için çevirir.
     * giris: girisBas mutlak giriş örnek indeksinden başlayan dilim.
     * Eksik giriş örnekleri sıfır sayılır (uçlar).
     */
    public static void parca(float[] giris, long girisBas, int girisSr, int cikisSr,
                             long tBas, long tSon, float[] cikis, int cikisBas) {
        double oran = (double) girisSr / cikisSr;
        double kesim = Math.min(1.0, (double) cikisSr / girisSr) * KESIM;
        int uzun = giris.length;
        for (long t = tBas; t < tSon; t++) {
            double p = t * oran;
            int merkez = (int) Math.floor(p);
            double ak = 0, top = 0;
            int jBas = merkez - YARI + 1;
            int jSon = merkez + YARI;
            for (int j = jBas; j <= jSon; j++) {
                double d = p - j;
                int o = j - merkez; // -YARI+1 .. YARI
                double w = kesim * sinc(kesim * d) * KAISER[o + YARI];
                long idx = (long) j - girisBas;
                if (idx >= 0 && idx < uzun) ak += w * giris[(int) idx];
                top += w;
            }
            float v = top == 0 ? 0f : (float) (ak / top);
            cikis[cikisBas + (int) (t - tBas)] = v;
        }
    }
}
