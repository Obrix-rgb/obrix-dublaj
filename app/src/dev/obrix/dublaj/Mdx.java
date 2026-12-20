package dev.obrix.dublaj;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.File;
import java.nio.FloatBuffer;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * MDX-Net (UVR-MDX-NET-Inst_HQ_3) ile konuşma / arka plan (müzik+efekt) ayrımı.
 * Girdi: 44.1 kHz stereo float [2][L]. Çıktı: enstrümantal (konuşmasız) [2][L].
 *
 * Akış Python referansıyla (dublaj/ayir/mdx_ayir.py) birebir aynı sayısal hattı
 * kullanır: n_fft=7680, hop=1024, dim_f=3072, dim_t=256, 512x15 FFT, periyodik Hann,
 * STFT kenar dolgusu N_FFT/2.
 */
public final class Mdx implements AutoCloseable {
    public static final int SR = 44100;
    public static final int N_FFT = 7680, HOP = 1024, DIM_F = 3072, DIM_T = 256;
    /** Çıkış blok uzunluğu (kare) ve her yandaki bağlam marjı. */
    public static final int BLOK = 256, MARJ = 16;

    static final float[] WIN = new float[N_FFT];

    static {
        for (int i = 0; i < N_FFT; i++) {
            WIN[i] = (float) (0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / N_FFT));
        }
    }

    public interface Ilerleme {
        void rapor(int yuzde);

        boolean iptalMi();
    }

    private final OrtEnvironment env;
    private final OrtSession oturum;
    private final String girisAdi;
    private final String cikisAdi;

    private final Fft fft = new Fft();
    private final float[] re = new float[N_FFT], im = new float[N_FFT];
    private final float[] in = new float[4 * DIM_F * DIM_T];
    private final float[] out = new float[4 * DIM_F * DIM_T];
    /** exe düzeni: 0=re sol, 1=im sol, 2=re sağ, 3=im sağ */
    private static final int DILIM = DIM_F * DIM_T;

    /**
     * @param model     .onnx model dosyası
     * @param hizlandir NNAPI (Android'de GPU/NPU hızlandırma) denenecekse true
     * @param iplik     CPU iş parçacığı sayısı
     */
    public Mdx(File model, boolean hizlandir, int iplik) throws OrtException {
        this(model, hizlandir, iplik, false);
    }

    public Mdx(File model, boolean hizlandir, int iplik, boolean xnnpack) throws OrtException {
        env = OrtEnvironment.getEnvironment();
        OrtSession.SessionOptions o = new OrtSession.SessionOptions();
        o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
        int n = Math.max(1, iplik);
        o.setIntraOpNumThreads(n);
        o.setInterOpNumThreads(1);
        if (hizlandir) {
            try {
                o.addNnapi();
            } catch (Throwable t) {
                // NNAPI bu derlemede yoksa CPU ile devam
            }
        } else if (xnnpack) {
            try {
                Map<String, String> ayar = new HashMap<>();
                ayar.put("intra_op_num_threads", String.valueOf(n));
                o.addXnnpack(ayar);
            } catch (Throwable t) {
            }
        }
        oturum = env.createSession(model.getAbsolutePath(), o);
        girisAdi = oturum.getInputNames().iterator().next();
        cikisAdi = oturum.getOutputNames().iterator().next();
    }

    /** Modelin giriş/çıkış adları (tanı için). */
    public String[] adlar() {
        return new String[]{girisAdi, cikisAdi};
    }

    /**
     * Açılış: önce hızlandırma (NNAPI) denenir ve tek karelik deneme çıkarımıyla doğrulanır;
     * olmazsa XNNPACK, o da olmazsa düz CPU ile açılır.
     */
    public static Mdx ac(File model, boolean hizlandir, int iplik) throws OrtException {
        if (hizlandir) {
            try {
                Mdx m = new Mdx(model, true, iplik);
                m.deneme();
                return m;
            } catch (Throwable t) {
                // NNAPI bu cihazda/modelde çalışmıyor → CPU ile devam
            }
        }
        try {
            Mdx m = new Mdx(model, false, iplik, true);
            m.deneme();
            return m;
        } catch (Throwable t) {
            Mdx m = new Mdx(model, false, iplik, false);
            return m;
        }
    }

    /** Tek parçalık (sıfır girdili) deneme çıkarımı: oturumun gerçekten koşabildiğini doğrular. */
    public void deneme() throws OrtException {
        java.util.Arrays.fill(in, 0f);
        calistir();
    }

    @Override
    public void close() {
        try {
            oturum.close();
        } catch (Exception ignored) {
        }
    }

    /**
     * x: 2 x L float (44.1 kHz stereo). inst: 2 x L — konuşmasız hâl.
     */
    public float[][] ayir(float[][] x, int L, Ilerleme il) throws OrtException {
        float[][] inst = new float[2][L];
        int T = 1 + L / HOP;
        int blokSay = (T + BLOK - 1) / BLOK;

        for (int b = 0; b < blokSay; b++) {
            if (il != null && il.iptalMi()) return inst;
            int blokBas = b * BLOK;
            int blokSon = Math.min(T, blokBas + BLOK);
            int f0 = Math.max(0, blokBas - MARJ);
            int f1 = Math.min(T, blokSon + MARJ);
            int nKare = f1 - f0;

            // ---- çıkış spektrumları (model sonucu)
            float[][] sr = new float[2][nKare * DIM_F];
            float[][] si = new float[2][nKare * DIM_F];

            for (int c0 = 0; c0 < nKare; c0 += DIM_T) {
                int m = Math.min(DIM_T, nKare - c0);
                java.util.Arrays.fill(in, 0f);
                for (int k = 0; k < m; k++) {
                    int f = f0 + c0 + k;
                    for (int ch = 0; ch < 2; ch++) {
                        cerceve(x[ch], L, f);
                        int offRe = (ch * 2) * DILIM;
                        int offIm = (ch * 2 + 1) * DILIM;
                        for (int bin = 0; bin < DIM_F; bin++) {
                            in[offRe + bin * DIM_T + k] = re[bin];
                            in[offIm + bin * DIM_T + k] = im[bin];
                        }
                    }
                }
                calistir();
                for (int k = 0; k < m; k++) {
                    int idx = (c0 + k) * DIM_F;
                    for (int ch = 0; ch < 2; ch++) {
                        int offRe = (ch * 2) * DILIM;
                        int offIm = (ch * 2 + 1) * DILIM;
                        float[] or = sr[ch], oi = si[ch];
                        for (int bin = 0; bin < DIM_F; bin++) {
                            or[idx + bin] = out[offRe + bin * DIM_T + k];
                            oi[idx + bin] = out[offIm + bin * DIM_T + k];
                        }
                    }
                }
            }

            // ---- ISTFT (kareler f0..f1) ve blok örneklerinin yerleştirilmesi
            int localBas = f0 * HOP - N_FFT / 2;
            int nLocal = (f1 - 1 - f0) * HOP + N_FFT;
            float[] y0 = new float[nLocal], y1 = new float[nLocal], norm = new float[nLocal];

            for (int k = 0; k < nKare; k++) {
                int f = f0 + k;
                int lo = (f - f0) * HOP;
                int idx = k * DIM_F;
                for (int ch = 0; ch < 2; ch++) {
                    java.util.Arrays.fill(re, 0f);
                    java.util.Arrays.fill(im, 0f);
                    float[] cr = sr[ch], ci = si[ch];
                    for (int bin = 0; bin < DIM_F; bin++) {
                        re[bin] = cr[idx + bin];
                        im[bin] = ci[idx + bin];
                    }
                    // numpy.irfft: negatif frekanslar eşlenik simetrik, 1/N ölçekli
                    fft.geri(re, im);
                    float[] y = ch == 0 ? y0 : y1;
                    for (int j = 0; j < N_FFT; j++) {
                        float w = WIN[j];
                        y[lo + j] += re[j] * w;
                        if (ch == 0) norm[lo + j] += w * w;
                    }
                }
            }

            int t0 = blokBas * HOP;
            int t1 = Math.min(L, blokSon * HOP);
            for (int ch = 0; ch < 2; ch++) {
                float[] y = ch == 0 ? y0 : y1;
                float[] dst = inst[ch];
                for (int t = t0; t < t1; t++) {
                    int j = t - localBas;
                    float nrm = norm[j];
                    if (nrm < 1e-8f) nrm = 1e-8f;
                    float v = y[j] / nrm;
                    if (v > 1f) v = 1f;
                    if (v < -1f) v = -1f;
                    dst[t] = v;
                }
            }
            if (il != null) il.rapor(100 * (b + 1) / blokSay);
        }
        return inst;
    }

    /** f. çerçeveyi yükler, pencereler ve FFT'ler; sonuç re/im (N_FFT). */
    private void cerceve(float[] x, int L, int f) {
        int bas = f * HOP - N_FFT / 2;
        for (int j = 0; j < N_FFT; j++) {
            int p = bas + j;
            float v = (p >= 0 && p < L) ? x[p] : 0f;
            re[j] = v * WIN[j];
            im[j] = 0f;
        }
        fft.ileri(re, im);
    }

    private void calistir() throws OrtException {
        long[] sekil = {1, 4, DIM_F, DIM_T};
        try (OnnxTensor t = OnnxTensor.createTensor(env, FloatBuffer.wrap(in), sekil);
             OrtSession.Result r = oturum.run(Collections.singletonMap(girisAdi, t))) {
            OnnxTensor c = (OnnxTensor) r.get(0);
            FloatBuffer fb = c.getFloatBuffer();
            fb.get(out);
        }
    }

    /** Tek seferlik test/araç: wav dosyasını ayırır. */
    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.out.println("kullanım: Mdx <model.onnx> <giris.wav> <cikis_inst.wav>");
            return;
        }
        int iplik = args.length > 3 ? Integer.parseInt(args[3]) : Runtime.getRuntime().availableProcessors();
        Wav.Ses s = Wav.oku(args[1]);
        if (s.sr != SR || s.kanal != 2) throw new IllegalStateException("44.1 kHz stereo gerekli: " + s.sr + " Hz, " + s.kanal + " kanal");
        long t0 = System.currentTimeMillis();
        try (Mdx m = new Mdx(new File(args[0]), false, iplik)) {
            float[][] inst = m.ayir(s.x, s.n, new Ilerleme() {
                int son = -1;

                @Override
                public void rapor(int yuzde) {
                    if (yuzde / 10 != son) {
                        son = yuzde / 10;
                        System.out.println("  %" + yuzde + " (" + (System.currentTimeMillis() - t0) / 1000 + " sn)");
                    }
                }

                @Override
                public boolean iptalMi() {
                    return false;
                }
            });
            Wav.yaz(args[2], inst, s.n, SR);
            System.out.println("bitti: " + s.n / (double) SR + " sn ses, " + (System.currentTimeMillis() - t0) / 1000 + " sn hesap");
        }
    }
}
