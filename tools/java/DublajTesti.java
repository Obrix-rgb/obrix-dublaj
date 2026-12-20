import dev.obrix.dublaj.Dublaj;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Paths;

/** Masaüstü uçtan uca test: Platform adımları ffmpeg ile taklit edilir. */
public class DublajTesti {
    static String komut(String... c) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(c);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String s;
            while ((s = r.readLine()) != null) sb.append(s).append('\n');
        }
        int kod = p.waitFor();
        if (kod != 0) throw new RuntimeException("komut başarısız: " + String.join(" ", c) + "\n" + sb);
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        String video = args[0], srt = args[1], isKlasor = args[2], cikti = args[3];
        Dublaj.Ayarlar ay = new Dublaj.Ayarlar();
        ay.apiAnahtar = new String(Files.readAllBytes(Paths.get(System.getProperty("user.home"), ".config", "evren_key"))).trim();
        ay.modelYolu = "/home/agora/dublaj/mdx/UVR-MDX-NET-Inst_HQ_3.onnx";
        ay.isKlasoru = isKlasor;
        ay.ciktiMp4 = cikti;
        ay.iplik = 4;
        ay.arkaPlanKoru = !"0".equals(System.getProperty("arkaplan", "1"));
        ay.hizliAyirma = !"0".equals(System.getProperty("hizli", "1"));
        ay.gpuDene = false;

        Dublaj.Platform plat = new Dublaj.Platform() {
            @Override
            public double sesiCoz(String medya, String ciktiWav, Dublaj.Olay o) throws Exception {
                komut("ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-i", medya, "-vn",
                        "-ac", "2", "-ar", "44100", "-c:a", "pcm_s16le", ciktiWav);
                String s = komut("ffprobe", "-v", "error", "-show_entries", "format=duration",
                        "-of", "default=nw=1:nk=1", medya).trim();
                return Double.parseDouble(s);
            }

            @Override
            public void birlestir(String medya, String sesWav, String ciktiMp4, Dublaj.Olay o) throws Exception {
                komut("ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-i", medya, "-i", sesWav,
                        "-map", "0:v:0", "-map", "1:a:0", "-c:v", "copy", "-c:a", "aac", "-b:a", "192k",
                        "-movflags", "+faststart", ciktiMp4);
            }
        };

        Dublaj.Olay olay = new Dublaj.Olay() {
            String sonAsama = "";

            @Override
            public void rapor(String asama, int yuzde, String metin) {
                if (!asama.equals(sonAsama) || yuzde % 10 == 0 || "tts".equals(asama) && yuzde % 4 == 0) {
                    System.out.println(String.format("[%3d%%] %-9s %s", yuzde, asama, metin));
                    sonAsama = asama;
                }
            }

            @Override
            public boolean iptalMi() {
                return false;
            }
        };
        Dublaj.Sonuc s = Dublaj.calistir(video, srt, ay, plat, olay);
        System.out.println("SONUC: " + s.ciktiMp4 + " | grup=" + s.grupSayisi + " | hatali=" + s.hataliGrup
                + " | sure=" + String.format("%.1f", s.sureSaniye) + " sn | " + s.not);
        System.out.println("dosya: " + new File(cikti).length() + " bayt");
    }
}
