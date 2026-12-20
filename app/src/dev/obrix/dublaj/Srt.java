package dev.obrix.dublaj;

import java.util.ArrayList;
import java.util.List;

/** SRT altyazı okuyucu ve cümle gruplayıcı (TTS için parça üretir). */
public final class Srt {
    public static final class Cue {
        public double bas, son;
        public String metin;
    }

    public static final class Grup {
        public int no;
        public double bas, son;
        public String metin;
    }

    private Srt() {
    }

    public static List<Cue> oku(String ham) {
        List<Cue> sonuc = new ArrayList<>();
        if (ham == null) return sonuc;
        if (ham.startsWith("\uFEFF")) ham = ham.substring(1);
        String s = ham.replace("\r\n", "\n").replace('\r', '\n');
        String[] bloklar = s.split("\n\\s*\n");
        for (String blok : bloklar) {
            String[] satir = blok.split("\n");
            int zamanSatiri = -1;
            for (int i = 0; i < satir.length; i++) {
                if (satir[i].contains("-->")) {
                    zamanSatiri = i;
                    break;
                }
            }
            if (zamanSatiri < 0) continue;
            String[] par = satir[zamanSatiri].split("-->");
            if (par.length < 2) continue;
            Double bas = zaman(par[0]);
            Double son = zaman(par[1]);
            if (bas == null || son == null) continue;
            StringBuilder sb = new StringBuilder();
            for (int i = zamanSatiri + 1; i < satir.length; i++) {
                String t = temizle(satir[i]);
                if (t.isEmpty()) continue;
                if (sb.length() > 0) sb.append(' ');
                sb.append(t);
            }
            String metin = sb.toString().trim();
            if (metin.isEmpty()) continue;
            Cue c = new Cue();
            c.bas = bas;
            c.son = Math.max(son, bas + 0.05);
            c.metin = metin;
            sonuc.add(c);
        }
        return sonuc;
    }

    private static Double zaman(String s) {
        s = s.trim().replace(',', '.');
        String[] p = s.split(":");
        try {
            double sn = Double.parseDouble(p[p.length - 1]);
            double dk = p.length >= 2 ? Double.parseDouble(p[p.length - 2]) : 0;
            double st = p.length >= 3 ? Double.parseDouble(p[p.length - 3]) : 0;
            return st * 3600 + dk * 60 + sn;
        } catch (Exception e) {
            return null;
        }
    }

    private static String temizle(String t) {
        t = t.replaceAll("<[^>]*>", " ");
        // NOT: kapanış süslü parantezi de kaçışlı olmalı — Android'in ICU tabanlı regex'i
        // tek başına "}" görünce PatternSyntaxException atıyor (masaüstü JVM atmıyor).
        t = t.replaceAll("\\{[^}]*\\}", " ");
        t = sesDisiEtiket(t);
        t = t.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
                .replace("&quot;", "\"").replace("&#39;", "'");
        return t.replaceAll("\\s+", " ").trim();
    }

    private static final java.util.Set<String> SES_DISI = new java.util.HashSet<>(java.util.Arrays.asList(
            "müzik", "muzik", "music", "kahkaha", "gülüş", "laugh", "laughter", "inleyerek", "inleme",
            "alkış", "applause", "sessiz", "silence", "sessizlik", "__", "_", "…", "..."));

    /** [müzik], [kahkaha], [applause] gibi konuşulmayan etiketleri atar; [müziğin] gibi kelimeler kalır. */
    static String sesDisiEtiket(String t) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < t.length()) {
            char c = t.charAt(i);
            int kapanis = c == '[' ? t.indexOf(']', i + 1) : -1;
            if (kapanis > i) {
                String ic = t.substring(i + 1, kapanis).trim().toLowerCase(java.util.Locale.ROOT);
                if (SES_DISI.contains(ic)) {
                    sb.append(' ');
                    i = kapanis + 1;
                    continue;
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    /**
     * Cümle gruplaması: kısa parçaları birleştirir (daha doğal prosodi), uzun olanları böler.
     * Kural: toplam süre ≤ maksSure, toplam uzunluk ≤ maksKarakter; cümle sonunda (./!/?/…) kes.
     */
    public static List<Grup> grupla(List<Cue> cues, double maksSure, int maksKarakter) {
        List<Grup> gs = new ArrayList<>();
        Grup g = null;
        for (Cue c : cues) {
            if (g == null) {
                g = new Grup();
                g.bas = c.bas;
                g.son = c.son;
                g.metin = c.metin;
                gs.add(g);
                if (g.metin.length() >= maksKarakter || g.son - g.bas >= maksSure) g = null;
                continue;
            }
            double yeniSon = Math.max(g.son, c.son);
            int yeniUzunluk = g.metin.length() + 1 + c.metin.length();
            boolean sigar = (yeniSon - g.bas) <= maksSure && yeniUzunluk <= maksKarakter;
            boolean oncekiBitti = cumleSonu(g.metin);
            if (sigar && !oncekiBitti) {
                g.metin = g.metin + " " + c.metin;
                g.son = yeniSon;
                if (c.metin.length() >= maksKarakter || g.son - g.bas >= maksSure) g = null;
            } else {
                g = new Grup();
                g.bas = c.bas;
                g.son = c.son;
                g.metin = c.metin;
                gs.add(g);
            }
        }
        int i = 0;
        for (Grup x : gs) x.no = i++;
        return gs;
    }

    private static boolean cumleSonu(String m) {
        if (m.isEmpty()) return false;
        char c = m.charAt(m.length() - 1);
        return c == '.' || c == '!' || c == '?' || c == '…' || c == ':' || c == ';';
    }
}
