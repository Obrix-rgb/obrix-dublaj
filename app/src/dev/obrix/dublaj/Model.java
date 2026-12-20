package dev.obrix.dublaj;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * Arka plan ayrım modeli (UVR-MDX-NET-Inst_HQ_3, ~67 MB) — APK'ya gömülmez,
 * ilk kullanımda GitHub Releases'ten indirilir ve SHA-256 ile doğrulanır.
 */
public final class Model {
    public static final String AD = "UVR-MDX-NET-Inst_HQ_3.onnx";
    public static final long BOYUT = 66759214L;
    public static final String SHA256 = "317554b07fe1ea5279a77f2b1520a41ea4b93432560c4ffd08792c30fddf9adc";
    public static final String[] KAYNAKLAR = {
            "https://github.com/Obrix-rgb/obrix-dublaj/releases/download/model-v1/UVR-MDX-NET-Inst_HQ_3.onnx"
    };

    public interface Ilerleme {
        void rapor(int yuzde, String metin);
    }

    private Model() {
    }

    public static File dosya(Context c) {
        return new File(c.getFilesDir(), AD);
    }

    private static File isaret(Context c) {
        return new File(c.getFilesDir(), AD + ".ok");
    }

    /** "yok" | "hazir" */
    public static String durum(Context c) {
        File f = dosya(c);
        if (f.isFile() && f.length() == BOYUT && isaret(c).isFile()) {
            try {
                String s = new String(java.nio.file.Files.readAllBytes(isaret(c).toPath())).trim();
                if (SHA256.equals(s)) return "hazir";
            } catch (Exception ignored) {
            }
        }
        return "yok";
    }

    public static boolean indir(Context c, Ilerleme il) throws Exception {
        File hedef = dosya(c);
        File gecici = new File(c.getFilesDir(), AD + ".part");
        Exception sonHata = null;
        for (String u : KAYNAKLAR) {
            HttpURLConnection h = null;
            try {
                h = (HttpURLConnection) new URL(u).openConnection();
                h.setConnectTimeout(20000);
                h.setReadTimeout(60000);
                h.setInstanceFollowRedirects(true);
                h.setRequestProperty("User-Agent", "ObrixDublaj");
                int kod = h.getResponseCode();
                if (kod != 200) throw new Exception("HTTP " + kod);
                long uzun = h.getContentLengthLong();
                try (InputStream in = h.getInputStream(); FileOutputStream out = new FileOutputStream(gecici)) {
                    byte[] b = new byte[1 << 16];
                    long toplam = 0;
                    long son = 0;
                    int r;
                    while ((r = in.read(b)) > 0) {
                        out.write(b, 0, r);
                        toplam += r;
                        long simdi = System.currentTimeMillis();
                        if (il != null && simdi - son > 400) {
                            son = simdi;
                            int yz = uzun > 0 ? (int) (100 * toplam / uzun) : 0;
                            il.rapor(yz, "Model indiriliyor… " + (toplam / 1048576) + " / " + (uzun > 0 ? uzun / 1048576 : 0) + " MB");
                        }
                    }
                    if (il != null) il.rapor(100, "Doğrulanıyor…");
                    if (gecici.length() != BOYUT) throw new Exception("Boyut hatalı: " + gecici.length());
                    String sha = sha256(gecici);
                    if (!SHA256.equals(sha)) throw new Exception("SHA-256 hatalı");
                    if (hedef.exists()) hedef.delete();
                    if (!gecici.renameTo(hedef)) throw new Exception("Dosya taşınamadı");
                    java.nio.file.Files.write(isaret(c).toPath(), SHA256.getBytes());
                    return true;
                }
            } catch (Exception e) {
                sonHata = e;
            } finally {
                if (h != null) h.disconnect();
            }
        }
        throw sonHata == null ? new Exception("Model indirilemedi") : sonHata;
    }

    static String sha256(File f) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new java.io.BufferedInputStream(new java.io.FileInputStream(f), 1 << 20)) {
            byte[] b = new byte[1 << 20];
            int r;
            while ((r = in.read(b)) > 0) d.update(b, 0, r);
        }
        byte[] h = d.digest();
        StringBuilder sb = new StringBuilder();
        for (byte x : h) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
