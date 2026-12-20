package dev.obrix.dublaj;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/** Uzun süren dublaj işi boyunca süreci ayakta tutan ön plan servisi (bildirimli). */
public final class DublajServisi extends Service {
    private static final String KANAL = "dublaj_is";
    private static final int BILDIRIM = 41;

    public static void basla(Context c) {
        try {
            Intent i = new Intent(c, DublajServisi.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception ignored) {
        }
    }

    public static void dur(Context c) {
        try {
            c.stopService(new Intent(c, DublajServisi.class));
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel k = new NotificationChannel(KANAL, "Dublaj işi", NotificationManager.IMPORTANCE_LOW);
            k.setDescription("Dublaj sürerken bildirim");
            nm.createNotificationChannel(k);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, KANAL);
        else b = new Notification.Builder(this);
        b.setContentTitle("Obrix Dublaj")
                .setContentText("Dublaj sürüyor — uygulamayı kapatmayın")
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setOngoing(true);
        startForeground(BILDIRIM, b.build());
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
