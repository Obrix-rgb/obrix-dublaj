package dev.obrix.dublaj;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MainActivity extends Activity {
    private static final int ISTEK_VIDEO = 101;
    private static final int ISTEK_SRT = 102;

    WebView web;
    Kasa kasa;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        kasa = new Kasa(this);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setTextZoom(100);
        web.setBackgroundColor(0xFF0B1220);
        web.setWebViewClient(new WebViewClient());
        web.addJavascriptInterface(new Kopru(this), "Dublaj");
        setContentView(web);
        web.loadUrl("file:///android_asset/ui/index.html");

        Isci.ornek().dinleyici(new Isci.Dinleyici() {
            @Override
            public void olay(String asama, int yuzde, String metin) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("asama", asama);
                m.put("yuzde", yuzde);
                m.put("metin", metin);
                new Kopru(MainActivity.this).olay("ilerleme", m);
            }

            @Override
            public void durum(String durum, String mesaj) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("durum", durum);
                m.put("mesaj", mesaj);
                if ("bitti".equals(durum)) {
                    new Thread(() -> {
                        String sonuc = kaydetVeAc(mesaj);
                        m.put("kayit", sonuc);
                        new Kopru(MainActivity.this).olay("durum", m);
                    }, "kaydet").start();
                } else {
                    new Kopru(MainActivity.this).olay("durum", m);
                }
            }
        });
        guncellemeKontrol(false);
    }

    void jsCalistir(final String js) {
        runOnUiThread(() -> {
            try {
                web.evaluateJavascript(js, null);
            } catch (Exception ignored) {
            }
        });
    }

    // ------------------------------------------------------------ bilgi
    int surumKod() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    String surumAd() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    File isKlasoru() {
        File d = getExternalFilesDir(null);
        File is = new File(d == null ? getFilesDir() : d, "is");
        is.mkdirs();
        return is;
    }

    String bilgiJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("surum", surumAd());
        m.put("kod", surumKod());
        m.put("model", Model.durum(this));
        Map<String, Object> g = Guncelleme.kayitli(this, surumKod());
        m.put("guncelleme", g);
        Map<String, Object> video = new LinkedHashMap<>();
        video.put("ad", kasa.videoAd());
        video.put("var", !kasa.videoUri().isEmpty());
        m.put("video", video);
        Map<String, Object> srt = new LinkedHashMap<>();
        srt.put("ad", kasa.srtAd());
        String sy = kasa.srtYol();
        int cue = 0;
        if (!sy.isEmpty() && new File(sy).isFile()) {
            try {
                cue = Srt.oku(new String(java.nio.file.Files.readAllBytes(new File(sy).toPath()))).size();
            } catch (Exception ignored) {
            }
        }
        srt.put("var", !sy.isEmpty() && new File(sy).isFile());
        srt.put("cue", cue);
        m.put("srt", srt);
        Map<String, Object> is2 = new LinkedHashMap<>();
        is2.put("calisiyor", Isci.ornek().calisiyor());
        is2.put("durum", Isci.ornek().sonDurum());
        is2.put("mesaj", Isci.ornek().sonMesaj());
        m.put("is", is2);
        m.put("ayarlar", ayarlarJson());
        m.put("sonCikti", kasa.sonCikti());
        return Json.yaz(m);
    }

    Map<String, Object> ayarlarJson() {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("api", kasa.ayar("api", ""));
        a.put("url", kasa.ayar("url", "https://evren-llmapi.ssyz.org.tr/v1/audio/speech"));
        a.put("dil", kasa.ayar("dil", "Türkçe"));
        a.put("karakter", kasa.ayar("karakter", "1"));
        a.put("cinsiyet", kasa.ayar("cinsiyet", "1"));
        a.put("tarifi", kasa.ayar("tarifi", "A clear, warm, natural adult male voice, engaging narrator for a dubbing."));
        a.put("maksHiz", kasa.ayar("maksHiz", "1.30"));
        a.put("arkaPlan", kasa.ayar("arkaPlan", "1"));
        a.put("hizli", kasa.ayar("hizli", "1"));
        a.put("gpu", kasa.ayar("gpu", "1"));
        a.put("iplik", kasa.ayar("iplik", "0"));
        return a;
    }

    // ------------------------------------------------------------ dosya seçimi
    void videoSec() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("video/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"video/*"});
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, ISTEK_VIDEO);
    }

    void altyaziSec() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/*", "application/x-subrip", "application/octet-stream"});
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivityForResult(i, ISTEK_SRT);
    }

    String adSorgu(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String s = c.getString(0);
                if (s != null) return s;
            }
        } catch (Exception ignored) {
        }
        return uri.getLastPathSegment() == null ? "dosya" : uri.getLastPathSegment();
    }

    @Override
    protected void onActivityResult(int ist, int sonuc, Intent veri) {
        super.onActivityResult(ist, sonuc, veri);
        if (sonuc != RESULT_OK || veri == null || veri.getData() == null) return;
        Uri uri = veri.getData();
        if (ist == ISTEK_VIDEO) {
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            kasa.videoYaz(uri.toString(), adSorgu(uri));
            jsCalistir("window.__d && window.__d.yenile();");
        } else if (ist == ISTEK_SRT) {
            try {
                File hedef = new File(getFilesDir(), "altyazi.srt");
                try (InputStream in = getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(hedef)) {
                    byte[] b = new byte[1 << 16];
                    int r;
                    while ((r = in.read(b)) > 0) out.write(b, 0, r);
                }
                kasa.srtYaz(hedef.getAbsolutePath(), adSorgu(uri));
            } catch (Exception e) {
                jsCalistir("window.__d && window.__d.hata(" + Json.yaz("Altyazı kopyalanamadı: " + e.getMessage()) + ");");
            }
            jsCalistir("window.__d && window.__d.yenile();");
        }
    }

    // ------------------------------------------------------------ işlemler
    Dublaj.Ayarlar ayarlarOku() {
        Dublaj.Ayarlar a = new Dublaj.Ayarlar();
        a.apiAnahtar = kasa.ayar("api", "").trim();
        a.apiUrl = kasa.ayar("url", a.apiUrl).trim();
        a.model = "voxcpm2";
        String dil = kasa.ayar("dil", "Türkçe");
        a.sesTarifi = kasa.ayar("tarifi", a.sesTarifi);
        a.dilEki = (dil.isEmpty() || "Yok".equals(dil)) ? "" : " The speaker talks in " + dil + ".";
        a.karakterSesi = "1".equals(kasa.ayar("karakter", "1"));
        a.cinsiyet = "1".equals(kasa.ayar("cinsiyet", "1"));
        try {
            a.maksHiz = Double.parseDouble(kasa.ayar("maksHiz", "1.30"));
        } catch (Exception ignored) {
        }
        a.arkaPlanKoru = "1".equals(kasa.ayar("arkaPlan", "1"));
        a.hizliAyirma = "1".equals(kasa.ayar("hizli", "1"));
        a.gpuDene = "1".equals(kasa.ayar("gpu", "1"));
        int ip = 0;
        try {
            ip = Integer.parseInt(kasa.ayar("iplik", "0"));
        } catch (Exception ignored) {
        }
        if (ip <= 0) ip = Math.min(4, Runtime.getRuntime().availableProcessors());
        a.iplik = Math.max(1, ip);
        a.modelYolu = Model.dosya(this).getAbsolutePath();
        a.isKlasoru = isKlasoru().getAbsolutePath();
        a.ciktiMp4 = new File(isKlasoru(), "cikti.mp4").getAbsolutePath();
        return a;
    }

    void baslat() {
        if (Isci.ornek().calisiyor()) return;
        String video = kasa.videoUri();
        String srt = kasa.srtYol();
        if (video.isEmpty()) {
            jsCalistir("window.__d && window.__d.hata('Önce video seçin');");
            return;
        }
        if (srt.isEmpty() || !new File(srt).isFile()) {
            jsCalistir("window.__d && window.__d.hata('Önce altyazı (.srt) seçin');");
            return;
        }
        Dublaj.Ayarlar a = ayarlarOku();
        if (a.apiAnahtar.isEmpty()) {
            jsCalistir("window.__d && window.__d.hata('API anahtarı girilmemiş (Ayarlar)');");
            return;
        }
        if (a.arkaPlanKoru && !"hazir".equals(Model.durum(this))) {
            jsCalistir("window.__d && window.__d.hata('Önce ayırma modelini indirin (Ayarlar)');");
            return;
        }
        Isci.ornek().baslat(this, video, srt, a);
    }

    void iptal() {
        Isci.ornek().iptalEt();
    }

    void modelIndir() {
        if ("hazir".equals(Model.durum(this))) {
            jsCalistir("window.__d && window.__d.yenile();");
            return;
        }
        new Thread(() -> {
            try {
                Model.indir(this, (yuzde, metin) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("yuzde", yuzde);
                    m.put("metin", metin);
                    new Kopru(MainActivity.this).olay("model", m);
                });
                new Kopru(this).olay("model", null);
            } catch (Exception e) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("hata", e.getMessage() == null ? "indirilemedi" : e.getMessage());
                new Kopru(this).olay("model", m);
            }
        }, "model-indir").start();
    }

    // ------------------------------------------------------------ güncelleme
    void guncellemeKontrol(final boolean kullaniciIstedi) {
        new Thread(() -> {
            Map<String, Object> m = Guncelleme.kontrol(this, surumKod());
            if (m != null) new Kopru(this).olay("guncelleme", m);
            else if (kullaniciIstedi) {
                Map<String, Object> b = new LinkedHashMap<>();
                b.put("guncel", true);
                new Kopru(this).olay("guncelleme", b);
            }
        }, "guncelleme").start();
    }

    void guncellemeIndir() {
        Map<String, Object> m = Guncelleme.kayitli(this, surumKod());
        if (m == null) return;
        String hata = Guncelleme.tarayicidaAc(this, m);
        if (hata != null) new Kopru(this).olay("mesaj", hata);
    }

    // ------------------------------------------------------------ çıktı
    String sonDosya() {
        String s = kasa.sonCikti();
        if (s != null && !s.isEmpty() && new File(s).isFile()) return s;
        File f = new File(isKlasoru(), "cikti.mp4");
        return f.isFile() ? f.getAbsolutePath() : null;
    }

    /** Çıktıyı MediaStore'a (Movies/ObrixDublaj) kopyalar; sonuç: uri veya hata metni. */
    String kaydetVeAc(String kaynakYol) {
        try {
            String yol = kaynakYol != null && new File(kaynakYol).isFile() ? kaynakYol : sonDosya();
            if (yol == null) return "hata: çıktı yok";
            String ad = kasa.videoAd();
            if (ad == null || ad.isEmpty()) ad = "video";
            int nokta = ad.lastIndexOf('.');
            if (nokta > 0) ad = ad.substring(0, nokta);
            String hedefAd = ad + " - dublaj.mp4";
            ContentValues v = new ContentValues();
            v.put(MediaStore.Video.Media.DISPLAY_NAME, hedefAd);
            v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            v.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ObrixDublaj");
            if (Build.VERSION.SDK_INT >= 29) v.put(MediaStore.Video.Media.IS_PENDING, 1);
            Uri uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
            if (uri == null) return "hata: MediaStore kaydı açılamadı";
            try (InputStream in = new FileInputStream(yol);
                 OutputStream out = getContentResolver().openOutputStream(uri)) {
                byte[] b = new byte[1 << 20];
                int r;
                while ((r = in.read(b)) > 0) out.write(b, 0, r);
            }
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues s = new ContentValues();
                s.put(MediaStore.Video.Media.IS_PENDING, 0);
                getContentResolver().update(uri, s, null, null);
            }
            kasa.sonCiktiYaz(uri.toString());
            return uri.toString();
        } catch (Exception e) {
            return "hata: " + e.getMessage();
        }
    }

    String acilanUri() {
        String s = kasa.sonCikti();
        if (s != null && s.startsWith("content:")) return s;
        String yol = sonDosya();
        return yol == null ? null : Uri.fromFile(new File(yol)).toString();
    }

    void sonucuAc() {
        try {
            String u = acilanUri();
            if (u == null) {
                jsCalistir("window.__d && window.__d.hata('Açılacak çıktı yok');");
                return;
            }
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Uri.parse(u), "video/mp4");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            jsCalistir("window.__d && window.__d.hata(" + Json.yaz(String.valueOf(e.getMessage())) + ");");
        }
    }

    void gecmisiTemizle() {
        try {
            File is = isKlasoru();
            File[] dosyalar = is.listFiles();
            if (dosyalar != null) {
                for (File f : dosyalar) {
                    if (f.isDirectory()) silRec(f);
                    else if (f.getName().endsWith(".wav") || f.getName().endsWith(".raw")) f.delete();
                }
            }
            kasa.sonCiktiYaz("");
        } catch (Exception ignored) {
        }
        jsCalistir("window.__d && window.__d.yenile();");
    }

    private static void silRec(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File x : l) silRec(x);
        f.delete();
    }

    @Override
    public void onBackPressed() {
        if (Isci.ornek().calisiyor()) {
            jsCalistir("window.__d && window.__d.geri();");
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
    }
}
