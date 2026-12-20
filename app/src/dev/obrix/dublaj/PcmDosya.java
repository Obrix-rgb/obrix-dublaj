package dev.obrix.dublaj;

import java.io.Closeable;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * Diskte 16-bit PCM WAV dosyası üzerinde rastgele erişimli okuyucu/yazıcı.
 * Uzun videolarda belleği sabit tutmak için tüm ses dosyada tutulur.
 */
public final class PcmDosya implements Closeable {
    private static final int BASLIK = 44;

    private final RandomAccessFile f;
    public final int sr;
    public final int kanal;
    private long n;
    private final long veriBas;

    private PcmDosya(RandomAccessFile f, int sr, int kanal, long n, long veriBas) {
        this.f = f;
        this.sr = sr;
        this.kanal = kanal;
        this.n = n;
        this.veriBas = veriBas;
    }

    /** Yeni (sıfır dolu) dosya oluşturur; örnek sayısı baştan bilinir. */
    public static PcmDosya olustur(String yol, int sr, int kanal, long ornekSayisi) throws IOException {
        RandomAccessFile f = new RandomAccessFile(yol, "rw");
        f.setLength(0);
        f.write(baslik(sr, kanal, ornekSayisi));
        f.setLength(BASLIK + ornekSayisi * kanal * 2L);
        return new PcmDosya(f, sr, kanal, ornekSayisi, BASLIK);
    }

    /** Kendi ürettiğimiz biçimdeki WAV'ı açar. */
    public static PcmDosya ac(String yol) throws IOException {
        RandomAccessFile f = new RandomAccessFile(yol, "rw");
        byte[] on = new byte[12];
        f.readFully(on);
        int kanal = 0, sr = 0, bit = 16;
        long veriBas = -1, veriUzun = 0;
        long konum = 12;
        byte[] ch = new byte[8];
        while (konum + 8 <= f.length()) {
            f.seek(konum);
            f.readFully(ch);
            String id = new String(ch, 0, 4, java.nio.charset.StandardCharsets.US_ASCII);
            long uzun = (ch[4] & 0xffL) | ((ch[5] & 0xffL) << 8) | ((ch[6] & 0xffL) << 16) | ((ch[7] & 0xffL) << 24);
            if ("fmt ".equals(id)) {
                byte[] h = new byte[(int) Math.min(uzun, 40)];
                f.readFully(h);
                kanal = le16(h, 2);
                sr = le32(h, 4);
                bit = le16(h, 14);
            } else if ("data".equals(id)) {
                veriBas = konum + 8;
                veriUzun = uzun == 0 ? (f.length() - veriBas) : uzun;
                break;
            }
            konum += 8 + uzun + (uzun & 1);
        }
        if (veriBas < 0 || kanal <= 0 || sr <= 0) throw new IOException("WAV başlığı okunamadı: " + yol);
        if (bit != 16) throw new IOException("Yalnız 16-bit PCM destekleniyor (" + bit + " bit)");
        long n = Math.min(veriUzun, f.length() - veriBas) / (2L * kanal);
        return new PcmDosya(f, sr, kanal, n, veriBas);
    }

    /** Ham int16 PCM dosyasını WAV veri bölgesine doğrudan kopyalar. */
    public static PcmDosya hamdan(String hamYol, String wavYol, int sr, int kanal) throws IOException {
        java.io.File ham = new java.io.File(hamYol);
        long n = ham.length() / (2L * kanal);
        PcmDosya d = olustur(wavYol, sr, kanal, n);
        long konum = 0;
        try (java.io.InputStream in = new java.io.BufferedInputStream(new java.io.FileInputStream(ham), 1 << 20)) {
            byte[] buf = new byte[1 << 20];
            int okunan;
            while ((okunan = in.read(buf)) > 0) {
                int ornek = okunan / (kanal * 2);
                if (ornek == 0) break;
                d.f.seek(d.veriBas + konum * kanal * 2L);
                d.f.write(buf, 0, ornek * kanal * 2);
                konum += ornek;
                if (konum >= n) break;
            }
        }
        return d;
    }

    public long uzunluk() {
        return n;
    }

    public double saniye() {
        return n / (double) sr;
    }

    /** [bas, bas+adet) örneklerini float dizilere okur; kısa okumada kalanlar 0'dır. */
    public void oku(long bas, float[][] hedef, int adet) throws IOException {
        int k = hedef.length;
        for (int c = 0; c < k; c++) java.util.Arrays.fill(hedef[c], 0, adet, 0f);
        if (bas >= n || adet <= 0) return;
        long bas2 = Math.max(0, bas);
        long atla = bas2 - bas;
        long istenen = Math.min(adet - atla, n - bas2);
        if (istenen <= 0) return;
        byte[] buf = new byte[(int) istenen * k * 2];
        f.seek(veriBas + bas2 * k * 2L);
        f.readFully(buf);
        int q = 0;
        int i0 = (int) atla;
        for (long i = 0; i < istenen; i++) {
            int t = i0 + (int) i;
            for (int c = 0; c < k; c++) {
                hedef[c][t] = (short) ((buf[q] & 0xff) | (buf[q + 1] << 8)) / 32768f;
                q += 2;
            }
        }
    }

    public float[] okuMono(long bas, int adet) throws IOException {
        float[][] h = {new float[adet]};
        oku(bas, h, adet);
        return h[0];
    }

    /** [bas, bas+adet) örneklerini yazar. */
    public void yaz(long bas, float[][] x, int adet) throws IOException {
        int k = x.length;
        if (bas >= n || adet <= 0) return;
        long bas2 = Math.max(0, bas);
        long atla = bas2 - bas;
        long yazilacak = Math.min(adet - atla, n - bas2);
        if (yazilacak <= 0) return;
        byte[] buf = new byte[(int) yazilacak * k * 2];
        int q = 0;
        int i0 = (int) atla;
        for (long i = 0; i < yazilacak; i++) {
            int t = i0 + (int) i;
            for (int c = 0; c < k; c++) {
                float v = x[c][t];
                if (v > 0.9999f) v = 0.9999f;
                if (v < -1f) v = -1f;
                int s = (int) Math.round(v * 32767f);
                buf[q++] = (byte) (s & 0xff);
                buf[q++] = (byte) ((s >> 8) & 0xff);
            }
        }
        f.seek(veriBas + bas2 * k * 2L);
        f.write(buf);
    }

    /** kaynaktaki [kBas, kSon) aralığını bu dosyanın konumuna kopyalar (16-bit ham kopya). */
    public static void kopyala(PcmDosya kaynak, long kBas, long kSon, PcmDosya hedef, long hBas) throws IOException {
        if (kaynak.kanal != hedef.kanal) throw new IOException("kanal uyuşmazlığı");
        int k = kaynak.kanal;
        long kalan = Math.max(0, Math.min(kSon, kaynak.n) - kBas);
        byte[] buf = new byte[1 << 20];
        long konum = kBas;
        long hKonum = hBas;
        while (kalan > 0) {
            long parca = Math.min(kalan, buf.length / (2 * k));
            int bayt = (int) (parca * k * 2);
            kaynak.f.seek(kaynak.veriBas + konum * k * 2L);
            kaynak.f.readFully(buf, 0, bayt);
            hedef.f.seek(hedef.veriBas + hKonum * k * 2L);
            hedef.f.write(buf, 0, bayt);
            konum += parca;
            hKonum += parca;
            kalan -= parca;
        }
    }

    @Override
    public void close() throws IOException {
        f.close();
    }

    // ---------------------------------------------------------------- başlık
    private static byte[] baslik(int sr, int kanal, long n) {
        byte[] h = new byte[BASLIK];
        ascii(h, 0, "RIFF");
        le32yaz(h, 4, (int) (36 + n * kanal * 2));
        ascii(h, 8, "WAVE");
        ascii(h, 12, "fmt ");
        le32yaz(h, 16, 16);
        le16yaz(h, 20, 1);
        le16yaz(h, 22, kanal);
        le32yaz(h, 24, sr);
        le32yaz(h, 28, sr * kanal * 2);
        le16yaz(h, 32, kanal * 2);
        le16yaz(h, 34, 16);
        ascii(h, 36, "data");
        le32yaz(h, 40, (int) (n * kanal * 2));
        return h;
    }

    private static void ascii(byte[] b, int o, String s) {
        for (int i = 0; i < s.length(); i++) b[o + i] = (byte) s.charAt(i);
    }

    private static void le16yaz(byte[] b, int o, int v) {
        b[o] = (byte) v;
        b[o + 1] = (byte) (v >> 8);
    }

    private static void le32yaz(byte[] b, int o, int v) {
        b[o] = (byte) v;
        b[o + 1] = (byte) (v >> 8);
        b[o + 2] = (byte) (v >> 16);
        b[o + 3] = (byte) (v >> 24);
    }

    private static int le16(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8);
    }

    private static int le32(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8) | ((b[o + 2] & 0xff) << 16) | ((b[o + 3] & 0xff) << 24);
    }
}
