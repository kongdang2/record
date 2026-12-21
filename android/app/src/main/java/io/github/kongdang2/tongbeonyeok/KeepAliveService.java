package io.github.kongdang2.tongbeonyeok;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * 알림창에 「녹음 중」을 띄워 두는 포그라운드 서비스.
 * 이것이 떠 있는 동안 안드로이드는 앱을 앞에 있는 앱처럼 대해 마이크를 계속 쓸 수 있게 하고,
 * 화면이 꺼져도 CPU·와이파이를 깨워 둔다.
 */
public class KeepAliveService extends Service {
    static final String CHANNEL = "tb_keepalive";
    static final int NOTI_ID = 11;
    static final String EXTRA_MIC = "mic";
    static final String EXTRA_TEXT = "text";

    private PowerManager.WakeLock cpu;
    private WifiManager.WifiLock wifi;

    private static KeepAliveService running;

    static void update(Context ctx, boolean mic, String text) {
        // 이미 떠 있으면 알림만 고친다 — 뒤에 있을 때 서비스를 새로 시작하는 것은 안드로이드 12+가 막는다
        if (running != null) { running.apply(mic, text); return; }
        Intent i = new Intent(ctx, KeepAliveService.class);
        i.putExtra(EXTRA_MIC, mic);
        i.putExtra(EXTRA_TEXT, text);
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i); else ctx.startService(i);
    }

    static void stop(Context ctx) {
        running = null;
        ctx.stopService(new Intent(ctx, KeepAliveService.class));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        boolean mic = intent != null && intent.getBooleanExtra(EXTRA_MIC, false);
        String text = intent != null ? intent.getStringExtra(EXTRA_TEXT) : null;
        if (!apply(mic, text)) { stopSelf(); return START_NOT_STICKY; }
        running = this;
        hold();
        return START_NOT_STICKY;
    }

    private boolean apply(boolean mic, String text) {
        if (text == null) text = mic ? "녹음·통역 중" : "정리 중";
        // 마이크 권한이 없으면 microphone 형식으로 띄울 수 없다(안드로이드 14+)
        if (mic && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) mic = false;

        Notification n = build(text);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
                if (mic) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                startForeground(NOTI_ID, n, type);
            } else {
                startForeground(NOTI_ID, n);
            }
        } catch (Exception e) {
            // 뒤에 있을 때 마이크 형식을 새로 붙이려 하면 거절될 수 있다
            if (mic) return apply(false, text);
            return false;
        }
        return true;
    }

    private Notification build(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "녹음·정리 진행", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("녹음이나 정리가 이어지는 동안 표시됩니다");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_btn_speak_now)
         .setContentTitle("통번역")
         .setContentText(text + " — 눌러서 앱으로 돌아가기")
         .setContentIntent(pi)
         .setOngoing(true)
         .setShowWhen(true)
         .setUsesChronometer(true);
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }

    @SuppressWarnings("deprecation")
    private void hold() {
        if (cpu == null) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            cpu = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tongbeonyeok:keepalive");
            cpu.setReferenceCounted(false);
            cpu.acquire(6 * 60 * 60 * 1000L);   // 넉넉히 6시간 — 정지하면 바로 놓는다
        }
        if (wifi == null) {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            if (wm != null) {
                int mode = Build.VERSION.SDK_INT >= 29 ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
                wifi = wm.createWifiLock(mode, "tongbeonyeok:keepalive");
                wifi.setReferenceCounted(false);
                wifi.acquire();
            }
        }
    }

    @Override
    public void onDestroy() {
        if (running == this) running = null;
        try { if (cpu != null && cpu.isHeld()) cpu.release(); } catch (Exception ignored) {}
        try { if (wifi != null && wifi.isHeld()) wifi.release(); } catch (Exception ignored) {}
        cpu = null; wifi = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
