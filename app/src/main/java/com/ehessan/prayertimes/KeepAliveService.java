package com.ehessan.prayertimes;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/**
 * خدمة الحفاظ على المنبّهات — تُستدعى بعد كل مزامنة من الواجهة (startBackgroundService):
 * تعيد تأكيد المنبّهات القادمة، تجدول نبضة صيانة كل 12 ساعة، وتبقى تعمل بإشعار
 * صامت منخفض الأولوية. تعيد الجدولة أيضاً عند إزالة التطبيق من الذاكرة.
 */
public class KeepAliveService extends Service {

    static final int NOTIF_ID = 4201;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        AlarmScheduler.createChannels(this);
        try {
            startForeground(NOTIF_ID, buildKeepaliveNotification());
        } catch (Exception e) {}
        AlarmScheduler.rescheduleFromPrefs(this);
        AlarmReceiver.scheduleMaintenance(this);
        return START_STICKY;
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        // أُزيل التطبيق من الذاكرة — أعِد تأكيد المنبّهات فوراً (تعمل دون الخدمة أصلاً)
        AlarmScheduler.rescheduleFromPrefs(this);
        AlarmReceiver.scheduleMaintenance(this);
        super.onTaskRemoved(rootIntent);
    }

    @SuppressWarnings("deprecation")
    private Notification buildKeepaliveNotification() {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, AlarmScheduler.CHANNEL_KEEPALIVE);
        } else {
            b = new Notification.Builder(this)
                    .setPriority(Notification.PRIORITY_MIN);
        }
        b.setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.keepalive_notif))
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(AlarmScheduler.launchPI(this))
                .setOngoing(true);
        return b.build();
    }

    static void start(Context ctx) {
        Intent i = new Intent(ctx, KeepAliveService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Exception e) {}
    }

    @Override public void onDestroy() {
        super.onDestroy();
    }
}
