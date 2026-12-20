package dev.obrix.dublaj;

import android.webkit.JavascriptInterface;

/** Arayüz köprüsü: JS tarafı "Dublaj.*" çağırır, Java tarafı "window.__d.olay(...)" ile iter. */
public final class Kopru {
    private final MainActivity act;

    Kopru(MainActivity act) {
        this.act = act;
    }

    void olay(String tur, Object veri) {
        act.jsCalistir("window.__d && window.__d.olay(" + Json.yaz(tur) + "," + Json.yaz(veri) + ");");
    }

    @JavascriptInterface
    public String bilgi() {
        return act.bilgiJson();
    }

    @JavascriptInterface
    public void ayarYaz(String k, String v) {
        act.kasa.ayarYaz(k, v);
    }

    @JavascriptInterface
    public void videoSec() {
        act.videoSec();
    }

    @JavascriptInterface
    public void altyaziSec() {
        act.altyaziSec();
    }

    @JavascriptInterface
    public void modelIndir() {
        act.modelIndir();
    }

    @JavascriptInterface
    public void baslat() {
        act.baslat();
    }

    @JavascriptInterface
    public void iptal() {
        act.iptal();
    }

    @JavascriptInterface
    public void sonucuAc() {
        act.sonucuAc();
    }

    @JavascriptInterface
    public void guncellemeKontrol() {
        act.guncellemeKontrol(true);
    }

    @JavascriptInterface
    public void guncellemeIndir() {
        act.guncellemeIndir();
    }

    @JavascriptInterface
    public void gecmisiTemizle() {
        act.gecmisiTemizle();
    }
}
