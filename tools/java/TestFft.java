import dev.obrix.dublaj.Fft;

import java.util.Random;

public class TestFft {
    public static void main(String[] a) {
        int N = Fft.N;
        Random r = new Random(7);
        float[] re = new float[N], im = new float[N];
        for (int i = 0; i < N; i++) {
            re[i] = (float) (r.nextGaussian());
            im[i] = (float) (r.nextGaussian());
        }
        float[] xr = re.clone(), xi = im.clone();

        // altın referans: saf DFT (çift hassasiyet)
        double[] refR = new double[N], refI = new double[N];
        for (int k = 0; k < N; k++) {
            double sr = 0, si = 0;
            for (int n = 0; n < N; n++) {
                double ang = -2.0 * Math.PI * ((long) n * k % N) / N;
                double c = Math.cos(ang), s = Math.sin(ang);
                sr += xr[n] * c - xi[n] * s;
                si += xr[n] * s + xi[n] * c;
            }
            refR[k] = sr;
            refI[k] = si;
        }

        Fft f = new Fft();
        f.ileri(re, im);
        double maxHata = 0, refMax = 0;
        for (int k = 0; k < N; k++) {
            double e = Math.hypot(re[k] - refR[k], im[k] - refI[k]);
            if (e > maxHata) maxHata = e;
            refMax = Math.max(refMax, Math.hypot(refR[k], refI[k]));
        }
        System.out.printf("DFT karsilastirma: max mutlak hata=%.6g (ref max=%.4g, oran=%.3g)%n",
                maxHata, refMax, maxHata / refMax);
        if (maxHata / refMax > 1e-4) throw new AssertionError("FFT yanlis");

        // gidiş-dönüş
        f.geri(re, im);
        double maxGeri = 0;
        for (int i = 0; i < N; i++) maxGeri = Math.max(maxGeri, Math.hypot(re[i] - xr[i], im[i] - xi[i]));
        System.out.printf("geri(ileri(x)) max hata=%.6g%n", maxGeri);
        if (maxGeri > 1e-3) throw new AssertionError("ters FFT yanlis");

        // hız
        int tur = 300;
        long t0 = System.nanoTime();
        for (int i = 0; i < tur; i++) {
            f.ileri(re, im);
            f.geri(re, im);
        }
        long t1 = System.nanoTime();
        System.out.printf("hiz: %.3f ms / (ileri+geri) cift%n", (t1 - t0) / 1e6 / tur);
        System.out.println("FFT TESTI GECTI");
    }
}
