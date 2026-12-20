import dev.obrix.dublaj.Konusmacilar;

import java.util.*;

/** Sentetik "konuşma" (harmonik tonal) ile konuşmacı/cinsiyet ayrımını sınar. */
public class TestKonusmaci {
    static float[] ton(double f0, double sn, int sr) {
        int n = (int) (sn * sr);
        float[] x = new float[n];
        Random r = new Random(1);
        for (int i = 0; i < n; i++) {
            double t = i / (double) sr;
            double v = 0;
            for (int h = 1; h <= 8; h++) v += Math.sin(2 * Math.PI * f0 * h * t) / h;
            // hece zarfı (5 Hz)
            double z = 0.5 + 0.5 * Math.sin(2 * Math.PI * 4.0 * t);
            x[i] = (float) (0.25 * v * z + 0.003 * r.nextGaussian());
        }
        return x;
    }

    public static void main(String[] a) throws Exception {
        int sr = 44100;
        // 3 konuşmacı: derin erkek 100 Hz, kadın 215 Hz, genç erkek 135 Hz
        double[][] f0lar = {{100, 1}, {215, 2}, {135, 0}, {100, 1}, {215, 2}, {135, 0}, {215, 2}, {100, 1}};
        // PcmDosya yerine özellik çıkarımını doğrudan çağıramıyoruz (paket içi) → dosya kur
        java.io.File dir = new java.io.File("yap/km");
        dir.mkdirs();
        // her grup 2.5 sn, 5 sn arayla tek kanallı WAV yaz; sonra PcmDosya ile okuyup analiz et
        int grupSn = 2, toplam = 8;
        float[][] hepsi = new float[1][toplam * grupSn * sr];
        List<Integer> kim = new ArrayList<>();
        for (int g = 0; g < toplam; g++) {
            float[] x = ton(f0lar[g][0], grupSn, sr);
            System.arraycopy(x, 0, hepsi[0], g * grupSn * sr, x.length);
            kim.add((int) f0lar[g][1]);
        }
        String wav = new java.io.File(dir, "ses.wav").getAbsolutePath();
        dev.obrix.dublaj.Wav.yaz(wav, hepsi, hepsi[0].length, sr);
        try (dev.obrix.dublaj.PcmDosya d = dev.obrix.dublaj.PcmDosya.ac(wav)) {
            List<dev.obrix.dublaj.Srt.Grup> gs = new ArrayList<>();
            for (int g = 0; g < toplam; g++) {
                dev.obrix.dublaj.Srt.Grup x = new dev.obrix.dublaj.Srt.Grup();
                x.bas = g * grupSn + 0.1;
                x.son = g * grupSn + grupSn - 0.1;
                x.metin = "deneme " + g;
                gs.add(x);
            }
            Konusmacilar.Sonuc s = Konusmacilar.analiz(d, null, gs, true, true, toplam * grupSn);
            System.out.println("ozet: " + s.ozet);
            StringBuilder sb = new StringBuilder("f0: ");
            for (double f : s.f0) sb.append(Math.round(f)).append(' ');
            System.out.println(sb);
            sb = new StringBuilder("etiket: ");
            for (int k : s.konusmaci) sb.append(k).append(' ');
            System.out.println(sb);
            sb = new StringBuilder("cinsiyet: ");
            for (String c : s.cinsiyet) sb.append(c).append(' ');
            System.out.println(sb);
            // beklenen: 3 küme; 100&135 aynı cinste (erkek), 215 kadın
            boolean ok = s.sayi == 3;
            Set<Integer> kadin = new HashSet<>();
            for (int g = 0; g < toplam; g++) if (f0lar[g][0] > 180) kadin.add(g);
            Set<Integer> kadinKume = new HashSet<>();
            for (int g = 0; g < toplam; g++) if ("kadın".equals(s.cinsiyet[s.konusmaci[g]])) kadinKume.add(s.konusmaci[g]);
            System.out.println("kume sayisi " + s.sayi + " | kadin kumeleri " + kadinKume);
            if (s.sayi != 3 || kadinKume.size() != 1) throw new AssertionError("kumeleme hatali");
            // 100 ve 135 aynı kümede mi? aynı kume olmamalı (fark 35 Hz)
            System.out.println("100Hz kume=" + s.konusmaci[0] + " 135Hz kume=" + s.konusmaci[2] + " 215Hz kume=" + s.konusmaci[1]);
            System.out.println("TARİFLER: ");
            for (int k = 0; k < s.sayi; k++) System.out.println("  K" + (k + 1) + " [" + s.cinsiyet[k] + "] seed=" + s.tohum[k] + " " + s.tarif[k]);
            System.out.println("KONUSMACI TESTI GECTI");
        }
    }

    static int grupsn(int grupSn, int sr) { return grupSn * sr; }
}
