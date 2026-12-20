import dev.obrix.dublaj.*;
import java.nio.file.*;
import java.util.*;

public class TestKonusmaciGercek {
    public static void main(String[] a) throws Exception {
        // kullanım: wav [srt]
        try (PcmDosya d = PcmDosya.ac(a[0])) {
            double sure = d.saniye();
            List<Srt.Grup> gs = new ArrayList<>();
            if (a.length > 1) {
                List<Srt.Cue> cues = Srt.oku(new String(Files.readAllBytes(Paths.get(a[1])), "UTF-8"));
                for (Srt.Grup g : Srt.grupla(cues, 10.0, 220)) if (g.son < sure) gs.add(g);
            } else {
                // 3 sn konuş / 1 sn boşluk gibi sabit pencereler
                for (double t = 0.2; t + 2.8 < sure; t += 4.0) {
                    Srt.Grup g = new Srt.Grup();
                    g.bas = t; g.son = t + 2.8; g.metin = "x";
                    gs.add(g);
                }
            }
            System.out.println("grup: " + gs.size() + " · ses " + String.format("%.1f", sure) + " sn");
            long t0 = System.currentTimeMillis();
            Konusmacilar.Sonuc s = Konusmacilar.analiz(d, null, gs, true, true, sure);
            System.out.println("süre " + (System.currentTimeMillis() - t0) + " ms · " + s.ozet);
            int[] say = new int[s.sayi];
            for (int k : s.konusmaci) say[k]++;
            System.out.println("küme dağılımı: " + Arrays.toString(say));
            for (int k = 0; k < s.sayi; k++) System.out.println("  K" + (k + 1) + " " + s.cinsiyet[k] + " seed " + s.tohum[k] + " — " + s.tarif[k]);
            // ikinci yarı oranı
            int degisim = 0;
            for (int i = 1; i < s.konusmaci.length; i++) if (s.konusmaci[i] != s.konusmaci[i-1]) degisim++;
            System.out.println("ardışık konuşmacı değişimi: " + degisim + "/" + (s.konusmaci.length - 1));
        }
    }
}
