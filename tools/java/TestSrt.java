import dev.obrix.dublaj.Srt;
import java.nio.file.*;
import java.util.*;

public class TestSrt {
    public static void main(String[] a) throws Exception {
        String ham = new String(Files.readAllBytes(Paths.get(a[0])), "UTF-8");
        List<Srt.Cue> cues = Srt.oku(ham);
        List<Srt.Grup> g = Srt.grupla(cues, 10.0, 220);
        System.out.println("cue: " + cues.size() + " · grup: " + g.size());
        for (int i = 0; i < Math.min(3, g.size()); i++)
            System.out.printf("  [%d] %.2f-%.2f %s%n", i, g.get(i).bas, g.get(i).son, g.get(i).metin);
        if (cues.size() < 900) throw new AssertionError("cue az: " + cues.size());
        String t = Srt.oku("1\n00:00:01,000 --> 00:00:02,000\n[Music] {\\an8}Merhaba [müzik] dünya\n").get(0).metin;
        System.out.println("temizlenmis: '" + t + "'");
        if (!t.equals("Merhaba dünya")) throw new AssertionError("temizleme hatali: " + t);
        // süslü parantez artığı kalmamalı, TTS metinlerinde [müzik] olmamalı
        int etiket = 0, suslu = 0;
        for (Srt.Grup x : g) {
            if (x.metin.toLowerCase(Locale.ROOT).contains("[müzik]") || x.metin.contains("[kahkaha]")) etiket++;
            if (x.metin.contains("{") || x.metin.contains("}")) suslu++;
        }
        System.out.println("kalan etiket: " + etiket + " · kalan suslu: " + suslu);
        if (etiket != 0 || suslu != 0) throw new AssertionError("etiket/suslu kaldi");
        System.out.println("SRT TESTI GECTI");
    }
}
