package dev.obrix.dublaj;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Video (content://) sesini MediaCodec ile çözüp 44.1 kHz stereo WAV'a yazar. */
public final class SesCoz {
    private SesCoz() {
    }

    public static double coz(Context ctx, String medyaUri, String ciktiWav, Dublaj.Olay o) throws Exception {
        Uri uri = Uri.parse(medyaUri);
        MediaExtractor ex = new MediaExtractor();
        ex.setDataSource(ctx, uri, null);
        int track = -1;
        MediaFormat fmt = null;
        for (int i = 0; i < ex.getTrackCount(); i++) {
            MediaFormat f = ex.getTrackFormat(i);
            String mime = f.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("audio/")) {
                track = i;
                fmt = f;
                break;
            }
        }
        if (track < 0) throw new Exception("Bu videoda ses izi yok");
        ex.selectTrack(track);
        String mime = fmt.getString(MediaFormat.KEY_MIME);
        int kanal = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
        int sr = fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
        long sureUs = fmt.containsKey(MediaFormat.KEY_DURATION) ? fmt.getLong(MediaFormat.KEY_DURATION) : 0;

        File ham = new File(ciktiWav + ".raw");
        long toplamBayt = 0;

        MediaCodec kodek = MediaCodec.createDecoderByType(mime);
        kodek.configure(fmt, null, null, 0);
        kodek.start();
        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
        boolean bitti = false;
        boolean girisBitti = false;
        int deneme = 0;
        try (BufferedOutputStream hamYaz = new BufferedOutputStream(new FileOutputStream(ham), 1 << 20)) {
            while (!bitti) {
                if (o != null && o.iptalMi()) throw new Dublaj.Iptal();
                if (!girisBitti) {
                    int gi = kodek.dequeueInputBuffer(15000);
                    if (gi >= 0) {
                        ByteBuffer b = kodek.getInputBuffer(gi);
                        int boyut = ex.readSampleData(b, 0);
                        if (boyut < 0) {
                            kodek.queueInputBuffer(gi, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            girisBitti = true;
                        } else {
                            kodek.queueInputBuffer(gi, 0, boyut, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int ci = kodek.dequeueOutputBuffer(bi, 20000);
                if (ci == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = kodek.getOutputFormat();
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) kanal = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                } else if (ci == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    deneme++;
                } else if (ci >= 0) {
                    deneme = 0;
                    ByteBuffer b = kodek.getOutputBuffer(ci);
                    if (b != null && bi.size > 0) {
                        byte[] d = new byte[bi.size];
                        b.position(bi.offset);
                        b.limit(bi.offset + bi.size);
                        b.get(d);
                        hamYaz.write(d);
                        toplamBayt += d.length;
                    }
                    kodek.releaseOutputBuffer(ci, false);
                    if ((bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) bitti = true;
                }
                if (o != null && sureUs > 0 && bi.presentationTimeUs > 0) {
                    // ilerleme bildirimi (ses aşaması dıştan yönetiliyor)
                }
                if (deneme > 400) throw new Exception("Ses çözülemedi (codec yanıt vermiyor)");
            }
        } finally {
            try {
                kodek.stop();
            } catch (Exception ignored) {
            }
            kodek.release();
            ex.release();
        }

        if (kanal < 1) kanal = 2;
        // ham → kaynak oranında WAV (gerçek kanal sayısıyla; stereo'ya çeviri sonra)
        String araWav = ciktiWav + ".0.wav";
        long ornek;
        try (PcmDosya d = PcmDosya.hamdan(ham.getAbsolutePath(), araWav, sr, kanal)) {
            ornek = d.uzunluk();
        }
        ham.delete();

        double saniye;
        if (sr == Dublaj.SR && kanal == 2) {
            new File(araWav).renameTo(new File(ciktiWav));
            saniye = ornek / (double) Dublaj.SR;
        } else {
            saniye = cevir(araWav, ciktiWav);
            new File(araWav).delete();
        }
        return saniye;
    }

    /** Kaynak oranındaki WAV'ı 44.1 kHz stereo'ya çevirir (parça parça, sabit bellek). */
    static double cevir(String kaynakWav, String ciktiWav) throws IOException {
        try (PcmDosya kaynak = PcmDosya.ac(kaynakWav)) {
            int girisSr = kaynak.sr;
            long n = kaynak.uzunluk();
            long cikisN = Math.round(n * (double) Dublaj.SR / girisSr);
            int pay = 24;
            try (PcmDosya hedef = PcmDosya.olustur(ciktiWav, Dublaj.SR, 2, cikisN)) {
                long blok = Dublaj.SR; // 1 sn
                for (long t0 = 0; t0 < cikisN; t0 += blok) {
                    long t1 = Math.min(cikisN, t0 + blok);
                    long g0 = (long) Math.floor(t0 * (double) girisSr / Dublaj.SR) - pay;
                    long g1 = (long) Math.ceil(t1 * (double) girisSr / Dublaj.SR) + pay;
                    int gn = (int) Math.max(1, g1 - g0);
                    float[][] gir = new float[kaynak.kanal][gn];
                    kaynak.oku(g0, gir, gn);
                    float[][] cik = new float[2][(int) (t1 - t0)];
                    for (int ch = 0; ch < 2; ch++) {
                        float[] kay = kaynak.kanal == 1 ? gir[0] : gir[Math.min(ch, kaynak.kanal - 1)];
                        Resample.parca(kay, g0, girisSr, Dublaj.SR, t0, t1, cik[ch], 0);
                    }
                    hedef.yaz(t0, cik, (int) (t1 - t0));
                }
                return cikisN / (double) Dublaj.SR;
            }
        }
    }
}
