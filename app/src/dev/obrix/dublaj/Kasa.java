package dev.obrix.dublaj;

import android.content.Context;
import android.content.SharedPreferences;

/** Kalıcılık: ayarlar, güncelleme kaydı, seçili dosyalar (SharedPreferences). */
public final class Kasa {
    private final SharedPreferences sp;

    public Kasa(Context c) {
        this.sp = c.getSharedPreferences("dublaj", Context.MODE_PRIVATE);
    }

    public String ayar(String k, String varsayilan) {
        return sp.getString("a_" + k, varsayilan);
    }

    public void ayarYaz(String k, String v) {
        sp.edit().putString("a_" + k, v == null ? "" : v).apply();
    }

    public String guncellemeOku() {
        return sp.getString("guncelleme", "");
    }

    public void guncellemeYaz(String json) {
        sp.edit().putString("guncelleme", json == null ? "" : json).apply();
    }

    public String videoUri() {
        return sp.getString("video_uri", "");
    }

    public String videoAd() {
        return sp.getString("video_ad", "");
    }

    public void videoYaz(String uri, String ad) {
        sp.edit().putString("video_uri", uri == null ? "" : uri).putString("video_ad", ad == null ? "" : ad).apply();
    }

    public String srtYol() {
        return sp.getString("srt_yol", "");
    }

    public String srtAd() {
        return sp.getString("srt_ad", "");
    }

    public void srtYaz(String yol, String ad) {
        sp.edit().putString("srt_yol", yol == null ? "" : yol).putString("srt_ad", ad == null ? "" : ad).apply();
    }

    public String sonCikti() {
        return sp.getString("son_cikti", "");
    }

    public void sonCiktiYaz(String yol) {
        sp.edit().putString("son_cikti", yol == null ? "" : yol).apply();
    }
}
