package com.isacell.transfer;

import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/** Mantiene viva la copia aunque se apague la pantalla. */
@SuppressWarnings("deprecation")
public class Keep extends Service {
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;

    static void start(Context c) {
        Intent i = new Intent(c, Keep.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) Context.class.getMethod("startForegroundService", Intent.class).invoke(c, i);
            else c.startService(i);
        } catch (Exception e) { /* la copia sigue con la pantalla encendida */ }
    }

    static void stop(Context c) { c.stopService(new Intent(c, Keep.class)); }

    @Override public void onCreate() {
        Notification.Builder b = new Notification.Builder(this);
        if (Build.VERSION.SDK_INT >= 26) try {
            Class<?> type = Class.forName("android.app.NotificationChannel");
            Object channel = type.getConstructor(String.class, CharSequence.class, int.class).newInstance("copia", "Copia en curso", 2);
            NotificationManager.class.getMethod("createNotificationChannel", type).invoke(getSystemService(NOTIFICATION_SERVICE), channel);
            Notification.Builder.class.getMethod("setChannelId", String.class).invoke(b, "copia");
        } catch (Exception e) { /* sin canal */ }
        startForeground(1, b.setSmallIcon(R.drawable.ic_stat).setContentTitle("IsaCell Transfer").setContentText("Copiando datos…")
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, Main.class), 0x04000000)).build());
        wake = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "isacell:copia");
        wake.acquire(4 * 60 * 60 * 1000L);
        wifi = ((WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE)).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "isacell:copia");
        wifi.acquire();
    }

    @Override public int onStartCommand(Intent i, int flags, int id) { return START_NOT_STICKY; }
    @Override public void onDestroy() {
        if (wake != null && wake.isHeld()) wake.release();
        if (wifi != null && wifi.isHeld()) wifi.release();
    }
    @Override public IBinder onBind(Intent i) { return null; }
}
