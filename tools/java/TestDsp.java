import dev.obrix.dublaj.Atempo;
import dev.obrix.dublaj.Resample;

public class TestDsp {
    static double snr(float[] y, double sr, double f, int bas, int n) {
        double a = 0, b = 0, e = 0;
        for (int i = 0; i < n; i++) {
            double t = (bas + i) / sr;
            double c = Math.cos(2 * Math.PI * f * t), s = Math.sin(2 * Math.PI * f * t);
            a += y[bas + i] * c;
            b += y[bas + i] * s;
        }
        double amp = 2 * Math.hypot(a, b) / n;
        double ph = Math.atan2(b, a);
        for (int i = 0; i < n; i++) {
            double t = (bas + i) / sr;
            double ideal = amp * Math.cos(2 * Math.PI * f * t - ph);
            e += (y[bas + i] - ideal) * (y[bas + i] - ideal);
        }
        double rms = 0;
        for (int i = 0; i < n; i++) rms += y[bas + i] * y[bas + i];
        return 10 * Math.log10((rms / n) / (e / n + 1e-20));
    }

    public static void main(String[] args) {
        double f = 997.0;
        // 48k -> 44.1k
        int nin = 48000;
        float[] x = new float[nin];
        for (int i = 0; i < nin; i++) x[i] = (float) (0.5 * Math.sin(2 * Math.PI * f * i / 48000.0));
        float[] y = Resample.cevir(x, 48000, 44100);
        System.out.println("48k->44.1k uzunluk " + y.length + " (beklenen 44100)");
        System.out.printf("SNR(48k->44.1k) = %.1f dB%n", snr(y, 44100, f, 2000, 40000));
        // 44.1k -> 48k
        float[] z = Resample.cevir(y, 44100, 48000);
        System.out.println("44.1k->48k uzunluk " + z.length + " (beklenen 48000)");
        System.out.printf("SNR(44.1k->48k) = %.1f dB%n", snr(z, 48000, f, 2000, 44000));
        // 24k -> 44.1k (TTS olabilir)
        float[] w = new float[24000];
        for (int i = 0; i < 24000; i++) w[i] = (float) (0.5 * Math.sin(2 * Math.PI * f * i / 24000.0));
        float[] q = Resample.cevir(w, 24000, 44100);
        System.out.printf("SNR(24k->44.1k) = %.1f dB%n", snr(q, 44100, f, 2000, 40000));

        // atempo
        int n2 = 66150; // 1.5 sn
        float[] s2 = new float[n2];
        for (int i = 0; i < n2; i++) s2[i] = (float) (0.5 * Math.sin(2 * Math.PI * 1000.0 * i / 44100.0));
        float[] h = Atempo.degistir(s2, 1.25);
        System.out.println("atempo 1.25: " + s2.length + " -> " + h.length + " (beklenen ~" + Math.round(n2 / 1.25) + ")");
        int gecis = 0;
        for (int i = 2000; i < h.length - 2000; i++) if (h[i - 1] < 0 && h[i] >= 0) gecis++;
        double sure = (h.length - 4000) / 44100.0;
        System.out.printf("atempo sonrasi frekans ~ %.1f Hz (beklenen 1000)%n", gecis / sure);
        double rms = 0, rmsk = 0;
        for (int i = 2000; i < h.length - 2000; i++) rms += h[i] * h[i];
        for (int i = 2000; i < n2 - 2000; i++) rmsk += s2[i] * s2[i];
        System.out.printf("RMS orani = %.3f (1.0 olmali)%n", Math.sqrt(rms / (h.length - 4000)) / Math.sqrt(rmsk / (n2 - 4000)));
    }
}
