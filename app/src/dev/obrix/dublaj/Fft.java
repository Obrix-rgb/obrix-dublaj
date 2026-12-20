package dev.obrix.dublaj;

/**
 * 7680 noktalı (512 x 15) karma tabanlı FFT — MDX-Net'in n_fft'si.
 * Saf Java: Android'de de masaüstü JVM'de de aynı çalışır. Örnek başına bir örnek
 * (thread-safe değil); gerekiyorsa iş parçacığı başına bir tane kullanılır.
 */
public final class Fft {
    public static final int N = 7680;
    private static final int A = 512, B = 15;

    private static final float[] C7680 = new float[N], S7680 = new float[N];
    private static final float[] C512 = new float[A], S512 = new float[A];
    private static final float[] C15 = new float[B], S15 = new float[B];
    private static final float[] C5 = new float[5], S5 = new float[5];
    private static final float[] C3 = new float[3], S3 = new float[3];
    private static final int[] BIT = new int[A];

    static {
        for (int k = 0; k < N; k++) {
            double a = 2.0 * Math.PI * k / N;
            C7680[k] = (float) Math.cos(a);
            S7680[k] = (float) Math.sin(a);
        }
        for (int k = 0; k < A; k++) {
            double a = 2.0 * Math.PI * k / A;
            C512[k] = (float) Math.cos(a);
            S512[k] = (float) Math.sin(a);
        }
        for (int k = 0; k < B; k++) {
            double a = 2.0 * Math.PI * k / B;
            C15[k] = (float) Math.cos(a);
            S15[k] = (float) Math.sin(a);
        }
        for (int k = 0; k < 5; k++) {
            double a = 2.0 * Math.PI * k / 5;
            C5[k] = (float) Math.cos(a);
            S5[k] = (float) Math.sin(a);
        }
        for (int k = 0; k < 3; k++) {
            double a = 2.0 * Math.PI * k / 3;
            C3[k] = (float) Math.cos(a);
            S3[k] = (float) Math.sin(a);
        }
        int bit = 9; // 512 = 2^9
        for (int i = 0; i < A; i++) {
            int r = 0;
            for (int b = 0; b < bit; b++) if ((i & (1 << b)) != 0) r |= 1 << (bit - 1 - b);
            BIT[i] = r;
        }
    }

    // ana iş tamponları
    private final float[] tr = new float[N], ti = new float[N];
    private final float[] xr = new float[B], xi = new float[B];
    private final float[] yr = new float[B], yi = new float[B];
    private final float[] gr = new float[3 * 5], gi = new float[3 * 5];

    /** İleri FFT (X[k] = sum x[n] e^{-2pi i nk/N}), yerinde. */
    public void ileri(float[] re, float[] im) {
        // Aşama 1: her n1 için 15 noktalı DFT + burulma
        for (int n1 = 0; n1 < A; n1++) {
            for (int n2 = 0; n2 < B; n2++) {
                xr[n2] = re[n1 + A * n2];
                xi[n2] = im[n1 + A * n2];
            }
            dft15();
            for (int k2 = 0; k2 < B; k2++) {
                int tw = (n1 * k2) % N;
                float c = C7680[tw], s = S7680[tw];
                // (yr + i yi) * (c - i s)
                tr[k2 * A + n1] = yr[k2] * c + yi[k2] * s;
                ti[k2 * A + n1] = yi[k2] * c - yr[k2] * s;
            }
        }
        // Aşama 2: her k2 satırı 512'lik radix-2 FFT
        for (int k2 = 0; k2 < B; k2++) fft512(tr, ti, k2 * A);
        // Çıktı permütasyonu: X[k2 + 15 k1] = tr[k2][k1]
        for (int k2 = 0; k2 < B; k2++) {
            int base = k2 * A;
            for (int k1 = 0; k1 < A; k1++) {
                re[k2 + B * k1] = tr[base + k1];
                im[k2 + B * k1] = ti[base + k1];
            }
        }
    }

    /** Ters FFT (1/N ölçekli), yerinde. */
    public void geri(float[] re, float[] im) {
        for (int i = 0; i < N; i++) im[i] = -im[i];
        ileri(re, im);
        float k = 1f / N;
        for (int i = 0; i < N; i++) {
            re[i] *= k;
            im[i] = -im[i] * k;
        }
    }

    // --------------------------------------------------------------- iç işler
    /** 15 noktalı DFT: xr/xi -> yr/yi (ileri, W15^{nk}). */
    private void dft15() {
        // G_b[k'] = sum_a x[b+3a] W5^{a k'}
        for (int b = 0; b < 3; b++) {
            for (int k = 0; k < 5; k++) {
                float sr = 0, si = 0;
                for (int a = 0; a < 5; a++) {
                    int idx = b + 3 * a;
                    int t = (a * k) % 5;
                    float c = C5[t], s = S5[t];
                    float vr = xr[idx], vi = xi[idx];
                    sr += vr * c + vi * s;
                    si += vi * c - vr * s;
                }
                gr[b * 5 + k] = sr;
                gi[b * 5 + k] = si;
            }
        }
        // X[k'+5j] = sum_b (W15^{b k'} G_b[k']) W3^{b j}
        for (int kp = 0; kp < 5; kp++) {
            float u0r = gr[kp], u0i = gi[kp];
            int t = kp % 15;
            float c = C15[t], s = S15[t];
            float g1r = gr[5 + kp], g1i = gi[5 + kp];
            float u1r = g1r * c + g1i * s, u1i = g1i * c - g1r * s;
            int t2 = (2 * kp) % 15;
            float c2 = C15[t2], s2 = S15[t2];
            float g2r = gr[10 + kp], g2i = gi[10 + kp];
            float u2r = g2r * c2 + g2i * s2, u2i = g2i * c2 - g2r * s2;

            // j = 0: u0+u1+u2
            yr[kp] = u0r + u1r + u2r;
            yi[kp] = u0i + u1i + u2i;
            // j = 1: u0 + u1 W3 + u2 W3^2
            float w1r = C3[1], w1s = S3[1]; // W3 = c - i s
            float w2r = C3[2], w2s = S3[2];
            float a1r = u1r * w1r + u1i * w1s, a1i = u1i * w1r - u1r * w1s;
            float a2r = u2r * w2r + u2i * w2s, a2i = u2i * w2r - u2r * w2s;
            yr[kp + 5] = u0r + a1r + a2r;
            yi[kp + 5] = u0i + a1i + a2i;
            // j = 2: u0 + u1 W3^2 + u2 W3^4
            float b1r = u1r * w2r + u1i * w2s, b1i = u1i * w2r - u1r * w2s;
            float b2r = u2r * w1r + u2i * w1s, b2i = u2i * w1r - u2r * w1s;
            yr[kp + 10] = u0r + b1r + b2r;
            yi[kp + 10] = u0i + b1i + b2i;
        }
    }

    /** 512'lik yerinde radix-2 FFT (off tabanlı). */
    private static void fft512(float[] re, float[] im, int off) {
        for (int i = 0; i < A; i++) {
            int j = BIT[i];
            if (j > i) {
                float r = re[off + i], m = im[off + i];
                re[off + i] = re[off + j];
                im[off + i] = im[off + j];
                re[off + j] = r;
                im[off + j] = m;
            }
        }
        for (int len = 2; len <= A; len <<= 1) {
            int half = len >> 1;
            int step = A / len;
            for (int i = 0; i < A; i += len) {
                for (int j = 0, t = 0; j < half; j++, t += step) {
                    float c = C512[t], s = S512[t];
                    int p = off + i + j, q = p + half;
                    float qr = re[q], qi = im[q];
                    float br = qr * c + qi * s;
                    float bi = qi * c - qr * s;
                    float pr = re[p], pi = im[p];
                    re[q] = pr - br;
                    im[q] = pi - bi;
                    re[p] = pr + br;
                    im[p] = pi + bi;
                }
            }
        }
    }
}
