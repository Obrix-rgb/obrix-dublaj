package dev.obrix.dublaj;

/**
 * Perde koruyan hız değiştirme (WSOLA): 50% örtüşen Hann pencereli ört-ekleme,
 * her çerçevede en iyi devamlılık için çapraz ilinti araması.
 */
public final class Atempo {
    private static final int CERCEVE = 2048;
    private static final int HOP = CERCEVE / 2;
    private static final int ARAMA = 384;
    private static final int ADIM = 4; // ilinti hesabında seyreltme
    private static final float[] HANN = new float[CERCEVE];

    static {
        for (int i = 0; i < CERCEVE; i++) {
            HANN[i] = (float) (0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / CERCEVE));
        }
    }

    private Atempo() {
    }

    /** oran > 1 hızlandırır (kısalır), < 1 yavaşlatır (uzar). */
    public static float[] degistir(float[] x, double oran) {
        if (Math.abs(oran - 1.0) < 0.005 || x.length < CERCEVE * 3) return x.clone();
        int n = x.length;
        double hopGiris = HOP * oran;
        int cikisUzun = Math.max(CERCEVE, (int) Math.round(n / oran));
        float[] y = new float[cikisUzun + CERCEVE];
        long onceki = -1;
        int k = 0;
        while (true) {
            long nominalL = Math.round(k * hopGiris);
            int nominal = (int) nominalL;
            if (nominal + CERCEVE > n) break;
            int enIyi = nominal;
            if (onceki >= 0) {
                double enIyiSkor = -1e300;
                int ilk = (int) (onceki + HOP);
                for (int d = -ARAMA; d <= ARAMA; d += 2) {
                    int p = nominal + d;
                    if (p < 0 || p + CERCEVE > n) continue;
                    double sk = 0;
                    for (int j = 0; j < HOP; j += ADIM) sk += (double) x[p + j] * x[(int) ilk + j];
                    if (sk > enIyiSkor) {
                        enIyiSkor = sk;
                        enIyi = p;
                    }
                }
            }
            int outBas = k * HOP;
            for (int j = 0; j < CERCEVE; j++) {
                y[outBas + j] += x[enIyi + j] * HANN[j];
            }
            onceki = enIyi;
            k++;
            if (outBas + HOP >= cikisUzun) break;
        }
        float[] son = new float[cikisUzun];
        System.arraycopy(y, 0, son, 0, cikisUzun);
        return son;
    }
}
