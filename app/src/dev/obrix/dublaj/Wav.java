package dev.obrix.dublaj;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Basit WAV okuyucu/yazıcı (PCM 16/24/32 bit ve float32; 16-bit PCM yazar). */
public final class Wav {
    public static final class Ses {
        public int sr;
        public int kanal;
        public int n;
        public float[][] x; // x[kanal][örnek], [-1, 1]
    }

    private Wav() {
    }

    public static Ses oku(String yol) throws IOException {
        byte[] b;
        try (InputStream in = new FileInputStream(yol)) {
            b = in.readAllBytes();
        }
        return oku(b);
    }

    public static Ses oku(byte[] b) throws IOException {
        if (b.length < 44 || b[0] != 'R' || b[1] != 'I' || b[2] != 'F' || b[3] != 'F'
                || b[8] != 'W' || b[9] != 'A' || b[10] != 'V' || b[11] != 'E') {
            throw new IOException("WAV değil");
        }
        int p = 12;
        int format = 0, kanal = 0, sr = 0, bit = 0;
        int veriBas = -1, veriUzun = 0;
        while (p + 8 <= b.length) {
            String id = new String(b, p, 4, java.nio.charset.StandardCharsets.US_ASCII);
            int uzun = le32(b, p + 4);
            int ic = p + 8;
            if ("fmt ".equals(id)) {
                format = le16(b, ic);
                kanal = le16(b, ic + 2);
                sr = le32(b, ic + 4);
                bit = le16(b, ic + 14);
                if (format == 0xFFFE && uzun >= 26) format = le16(b, ic + 24);
            } else if ("data".equals(id)) {
                veriBas = ic;
                veriUzun = Math.min(uzun, b.length - ic);
                break;
            }
            p = ic + uzun + (uzun & 1);
        }
        if (veriBas < 0 || kanal <= 0 || sr <= 0 || bit <= 0) throw new IOException("WAV başlığı bozuk");
        int baytOrnek = bit / 8;
        int n = veriUzun / (baytOrnek * kanal);
        float[][] x = new float[kanal][n];
        int q = veriBas;
        if (format == 3 && bit == 32) {
            for (int i = 0; i < n; i++) {
                for (int c = 0; c < kanal; c++) {
                    x[c][i] = Float.intBitsToFloat(le32(b, q));
                    q += 4;
                }
            }
        } else if (bit == 16) {
            for (int i = 0; i < n; i++) {
                for (int c = 0; c < kanal; c++) {
                    x[c][i] = (short) le16(b, q) / 32768f;
                    q += 2;
                }
            }
        } else if (bit == 24) {
            for (int i = 0; i < n; i++) {
                for (int c = 0; c < kanal; c++) {
                    int v = (b[q] & 0xff) | ((b[q + 1] & 0xff) << 8) | (b[q + 2] << 16);
                    x[c][i] = v / 8388608f;
                    q += 3;
                }
            }
        } else if (bit == 32) {
            for (int i = 0; i < n; i++) {
                for (int c = 0; c < kanal; c++) {
                    x[c][i] = le32(b, q) / 2147483648f;
                    q += 4;
                }
            }
        } else {
            throw new IOException("Desteklenmeyen WAV biçimi: " + bit + " bit, format " + format);
        }
        Ses s = new Ses();
        s.sr = sr;
        s.kanal = kanal;
        s.n = n;
        s.x = x;
        return s;
    }

    /** 16-bit PCM WAV yazar. */
    public static void yaz(String yol, float[][] x, int n, int sr) throws IOException {
        int kanal = x.length;
        byte[] veri = new byte[n * kanal * 2];
        int q = 0;
        for (int i = 0; i < n; i++) {
            for (int c = 0; c < kanal; c++) {
                float v = x[c][i];
                if (v > 0.9999f) v = 0.9999f;
                if (v < -1f) v = -1f;
                int s = (int) Math.round(v * 32767f);
                veri[q++] = (byte) (s & 0xff);
                veri[q++] = (byte) ((s >> 8) & 0xff);
            }
        }
        try (OutputStream o = new FileOutputStream(yol)) {
            byte[] h = new byte[44];
            ascii(h, 0, "RIFF");
            le32yaz(h, 4, 36 + veri.length);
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
            le32yaz(h, 40, veri.length);
            o.write(h);
            o.write(veri);
        }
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
