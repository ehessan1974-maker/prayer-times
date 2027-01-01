package com.ehessan.prayertimes;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * مستقبِل المنبهات الدقيقة — يعرض إشعاراً رئيسياً (شاشة كاملة على القفل عند توفرها)
 * مع زر «إيقاف الصوت»، ويشغّل PrayerAudioService لتشغيل المقطع من الأصول.
 * يستقبل أيضاً نبضة الصيانة الدورية لإعادة تأكيد المنبّهات القادمة.
 */
public class AlarmReceiver extends BroadcastReceiver {

    public static final String ACTION_STOP_AUDIO = "com.ehessan.prayertimes.STOP_AUDIO";
    public static final String ACTION_MAINTENANCE = "com.ehessan.prayertimes.MAINTENANCE";

    @Override public void onReceive(Context ctx, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP_AUDIO.equals(action)) {
            PrayerAudioService.stopAll(ctx);
            return;
        }
        if (ACTION_MAINTENANCE.equals(action)) {
            AlarmScheduler.rescheduleFromPrefs(ctx);
            scheduleMaintenance(ctx);
            return;
        }
        // إسقاط أي منبّه وصل بعد موعده؛ لا نشغّل أصواتاً فائتة عند استيقاظ الجهاز أو تأخر النظام.
        long triggerAtMs = intent.getLongExtra("triggerAtMs", 0L);
        long latenessMs = System.currentTimeMillis() - triggerAtMs;
        if (triggerAtMs <= 0L || latenessMs < -1500L || latenessMs > 1500L) return;

        AlarmScheduler.createChannels(ctx);
        String audioFile = intent.getStringExtra("audioFile");
        String title = intent.getStringExtra("title");
        if (title == null || title.length() == 0) title = "مواقيت الصلاة";
        String text = intent.getStringExtra("text");
        int notifId = intent.getIntExtra("notifId", 3000);
        int requestCode = intent.getIntExtra("requestCode", notifId);

        try {
            Notification n = buildAlert(ctx, title, text, notifId, requestCode);
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            nm.notify(notifId, n);
        } catch (Exception e) {}
        PrayerAudioService.start(ctx, audioFile, title, text);
    }

    @SuppressWarnings("deprecation")
    private Notification buildAlert(Context ctx, String title, String text, int notifId, int requestCode) {
        PendingIntent content = AlarmScheduler.launchPI(ctx);
        // زر الإيقاف يستهدف الخدمة مباشرة (PendingIntent.getService يعمل من الإشعارات حتى والخلفية)
        PendingIntent stop = PendingIntent.getService(ctx, requestCode + 500000,
                new Intent(ctx, PrayerAudioService.class)
                        .setAction(PrayerAudioService.ACTION_STOP)
                        .putExtra("alarmNotifId", notifId),
                AlarmScheduler.piFlags());

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(ctx, AlarmScheduler.CHANNEL_ALERTS);
        } else {
            b = new Notification.Builder(ctx)
                    .setPriority(Notification.PRIORITY_MAX)
                    .setCategory(Notification.CATEGORY_ALARM)
                    .setVibrate(new long[]{500, 200, 500, 200, 500});
        }
        b.setContentTitle(title)
                .setContentText(text == null ? "" : text)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setAutoCancel(true)
                .setContentIntent(content)
                .addAction(android.R.drawable.ic_media_pause,
                        ctx.getString(R.string.stop_button), stop);
        if (Build.VERSION.SDK_INT >= 21) {
            try { b.setFullScreenIntent(content, true); } catch (Exception e) {}
        }
        return b.build();
    }

    /** نبضة صيانة كل 12 ساعة: إعادة تأكيد المنبّهات القادمة من المحفوظات */
    static void scheduleMaintenance(Context ctx) {
        try {
            android.app.AlarmManager am =
                    (android.app.AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, 990001,
                    new Intent(ctx, AlarmReceiver.class).setAction(ACTION_MAINTENANCE),
                    AlarmScheduler.piFlags());
            long next = System.currentTimeMillis() + 12L * 60 * 60 * 1000;
            if (AlarmScheduler.canExact(ctx)) {
                am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, next, pi);
            } else if (Build.VERSION.SDK_INT >= 23) {
                am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, next, pi);
            } else {
                am.set(android.app.AlarmManager.RTC_WAKEUP, next, pi);
            }
        } catch (Exception e) {}
    }
}
