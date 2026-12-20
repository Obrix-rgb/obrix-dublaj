package dev.obrix.dublaj;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;

/**
 * Karışım WAV'ını AAC'ye kodlar ve özgün video akışını (yeniden kodlamadan) kopyalayıp
 * tek bir MP4'te birleştirir (MediaMuxer). Zaman sırasına göre harmanlanır.
 */
public final class SesYaz {
    private static final int KARE = 1024; // AAC kare uzunluğu

    private SesYaz() {
    }

    public static void birlestir(Context ctx, String medyaUri, String sesWav, String ciktiMp4, Dublaj.Olay o) throws Exception {
        Uri uri = Uri.parse(medyaUri);
        MediaExtractor ve = new MediaExtractor();
        ve.setDataSource(ctx, uri, null);
        int vTrack = -1;
        MediaFormat vFmt = null;
        for (int i = 0; i < ve.getTrackCount(); i++) {
            MediaFormat f = ve.getTrackFormat(i);
            String mime = f.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("video/")) {
                vTrack = i;
                vFmt = f;
                break;
            }
        }
        if (vTrack < 0) throw new Exception("Videoda görüntü izi yok");
        ve.selectTrack(vTrack);
        long toplamUs = vFmt.containsKey(MediaFormat.KEY_DURATION) ? vFmt.getLong(MediaFormat.KEY_DURATION) : 0;

        MediaMuxer mux = new MediaMuxer(ciktiMp4, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        int mV = mux.addTrack(vFmt);
        int mS = -1;
        boolean basladi = false;
        boolean kapandi = false;

        MediaFormat af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, Dublaj.SR, 2);
        af.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        af.setInteger(MediaFormat.KEY_BIT_RATE, 192000);
        af.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536);
        MediaCodec enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        enc.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        enc.start();

        PcmDosya ses = PcmDosya.ac(sesWav);
        long toplam = ses.uzunluk();
        long pcmKonum = 0;
        boolean girisBitti = false;
        boolean encoderBitti = false;

        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
        ByteBuffer vBuf = ByteBuffer.allocateDirect(4 * 1024 * 1024);
        int vBoyut = ve.readSampleData(vBuf, 0);
        long vZaman = vBoyut > 0 ? ve.getSampleTime() : -1;
        int vBayrak = vBoyut > 0 ? ve.getSampleFlags() : 0;

        ArrayDeque<Object[]> kuyruk = new ArrayDeque<>(); // {byte[] veri, long zamanUs, int bayrak}
        float[][] pcm = new float[2][KARE];
        byte[] pcmBayt = new byte[KARE * 4];

        try {
            while (true) {
                if (o != null && o.iptalMi()) throw new Dublaj.Iptal();
                // --- kodlayıcıyı doyur (giriş + çıkış) ta ki kuyrukta ses paketi olana dek
                while (kuyruk.isEmpty() && !encoderBitti) {
                    if (!girisBitti) {
                        int gi = enc.dequeueInputBuffer(15000);
                        if (gi >= 0) {
                            ByteBuffer b = enc.getInputBuffer(gi);
                            if (pcmKonum < toplam) {
                                int karcane = (int) Math.min(KARE, toplam - pcmKonum);
                                ses.oku(pcmKonum, pcm, karcane);
                                int q = 0;
                                for (int i = 0; i < karcane; i++) {
                                    for (int c = 0; c < 2; c++) {
                                        float v = pcm[c][i];
                                        if (v > 0.9999f) v = 0.9999f;
                                        if (v < -1f) v = -1f;
                                        int s = (int) Math.round(v * 32767f);
                                        pcmBayt[q++] = (byte) (s & 0xff);
                                        pcmBayt[q++] = (byte) ((s >> 8) & 0xff);
                                    }
                                }
                                b.clear();
                                b.put(pcmBayt, 0, karcane * 4);
                                long zamanUs = pcmKonum * 1000000L / Dublaj.SR;
                                enc.queueInputBuffer(gi, 0, karcane * 4, zamanUs, 0);
                                pcmKonum += karcane;
                            } else {
                                long zamanUs = toplam * 1000000L / Dublaj.SR;
                                enc.queueInputBuffer(gi, 0, 0, zamanUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                girisBitti = true;
                            }
                        }
                    }
                    int ci = enc.dequeueOutputBuffer(bi, 15000);
                    if (ci == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        MediaFormat of = enc.getOutputFormat();
                        mS = mux.addTrack(of);
                    } else if (ci >= 0) {
                        ByteBuffer b = enc.getOutputBuffer(ci);
                        if (b != null && bi.size > 0 && (bi.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            byte[] d = new byte[bi.size];
                            b.position(bi.offset);
                            b.limit(bi.offset + bi.size);
                            b.get(d);
                            if (basladi) kuyruk.add(new Object[]{d, bi.presentationTimeUs, bi.flags});
                        }
                        enc.releaseOutputBuffer(ci, false);
                        if ((bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) encoderBitti = true;
                    }
                    if (!basladi && mS >= 0) {
                        mux.start();
                        basladi = true;
                    }
                    if (girisBitti && encoderBitti) break;
                }
                boolean sesVar = !kuyruk.isEmpty();
                boolean videoVar = vBoyut > 0;
                if (!sesVar && !videoVar) break;
                boolean sesOnce = sesVar && (!videoVar || ((Long) kuyruk.peek()[1]) < vZaman);
                if (sesOnce) {
                    Object[] k = kuyruk.poll();
                    byte[] d = (byte[]) k[0];
                    bi.set(0, d.length, (Long) k[1], (Integer) k[2]);
                    mux.writeSampleData(mS, ByteBuffer.wrap(d), bi);
                } else {
                    vBuf.position(0);
                    vBuf.limit(vBoyut);
                    bi.set(0, vBoyut, vZaman, vBayrak);
                    mux.writeSampleData(mV, vBuf, bi);
                    if (o != null && toplamUs > 0) {
                        o.rapor("birlestir", 97 + (int) (3.0 * vZaman / toplamUs), "Video kopyalanıyor… " + (vZaman / 1000000) + " sn");
                    }
                    vBoyut = ve.readSampleData(vBuf, 0);
                    if (vBoyut > 0) {
                        vZaman = ve.getSampleTime();
                        vBayrak = ve.getSampleFlags();
                    }
                }
            }
        } finally {
            try {
                ses.close();
            } catch (Exception ignored) {
            }
            try {
                enc.stop();
            } catch (Exception ignored) {
            }
            enc.release();
            ve.release();
            if (basladi) {
                mux.stop();
                kapandi = true;
            }
            if (!kapandi) {
                try {
                    mux.release();
                } catch (Exception ignored) {
                }
            } else {
                mux.release();
            }
        }
    }
}
