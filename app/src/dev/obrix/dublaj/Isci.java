package dev.obrix.dublaj;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

/** Tek iş yürütücü: dublaj hattını arka plan iş parçacığında çalıştırır, olayları ana iş parçacığına taşır. */
public final class Isci {
    public interface Dinleyici {
        void olay(String asama, int yuzde, String metin);

        void durum(String durum, String mesaj); // "bitti" / "hata" / "iptal"
    }

    private static final Isci ORNEK = new Isci();

    public static Isci ornek() {
        return ORNEK;
    }

    private final Handler ana = new Handler(Looper.getMainLooper());
    private volatile Dinleyici dinleyici;
    private volatile boolean iptal;
    private volatile boolean calisiyor;
    private volatile String sonDurum = "bos";
    private volatile String sonMesaj = "";

    private Isci() {
    }

    public void dinleyici(Dinleyici d) {
        this.dinleyici = d;
    }

    public boolean calisiyor() {
        return calisiyor;
    }

    public String sonDurum() {
        return sonDurum;
    }

    public String sonMesaj() {
        return sonMesaj;
    }

    public void iptalEt() {
        iptal = true;
    }

    private void yayin(final String asama, final int yuzde, final String metin) {
        final Dinleyici d = dinleyici;
        if (d == null) return;
        ana.post(() -> d.olay(asama, yuzde, metin));
    }

    private void bitir(final String durum, final String mesaj) {
        sonDurum = durum;
        sonMesaj = mesaj == null ? "" : mesaj;
        final Dinleyici d = dinleyici;
        if (d != null) ana.post(() -> d.durum(durum, sonMesaj));
    }

    /** Yeni iş başlatır; zaten çalışıyorsa false döner. */
    public boolean baslat(final Context ctx, final String medya, final String srtYol, final Dublaj.Ayarlar a) {
        if (calisiyor) return false;
        calisiyor = true;
        iptal = false;
        sonDurum = "calisiyor";
        sonMesaj = "";
        DublajServisi.basla(ctx);
        new Thread(() -> {
            String durum = "bitti";
            String mesaj = "";
            try {
                Dublaj.Sonuc s = Dublaj.calistir(medya, srtYol, a, new Platform(ctx), new Dublaj.Olay() {
                    @Override
                    public void rapor(String asama, int yuzde, String metin) {
                        yayin(asama, yuzde, metin);
                    }

                    @Override
                    public boolean iptalMi() {
                        return iptal;
                    }
                });
                mesaj = s.ciktiMp4;
            } catch (Dublaj.Iptal e) {
                durum = "iptal";
                mesaj = "İptal edildi";
            } catch (Throwable t) {
                durum = "hata";
                mesaj = t.getClass().getSimpleName() + ": " + (t.getMessage() == null ? "bilinmeyen hata" : t.getMessage());
            } finally {
                calisiyor = false;
                DublajServisi.dur(ctx);
                bitir(durum, mesaj);
            }
        }, "dublaj-isi").start();
        return true;
    }

    /** Android uygulamasının Platform gerçeklemesi: MediaCodec ile ses çözme, MediaMuxer ile birleştirme. */
    static final class Platform implements Dublaj.Platform {
        private final Context ctx;

        Platform(Context ctx) {
            this.ctx = ctx;
        }

        @Override
        public double sesiCoz(String medya, String ciktiWav, Dublaj.Olay o) throws Exception {
            return SesCoz.coz(ctx, medya, ciktiWav, o);
        }

        @Override
        public void birlestir(String medya, String sesWav, String ciktiMp4, Dublaj.Olay o) throws Exception {
            SesYaz.birlestir(ctx, medya, sesWav, ciktiMp4, o);
        }
    }
}
