package com.ehessan.prayertimes;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * خدمة تشغيل صوت التنبيه — تشغّل المقطع من أصول التطبيق (بأسمائه كما تُرسلها
 * الواجهة، ومنها المقاطع العربية الجديدة للسحور والثلث الأخير)، مع إشعار
 * وثبات تحت وضع الطاقة، وتراجع لنغمة المنبه الافتراضية إن فشل فتح المقطع.
 */
public class PrayerAudioService extends Service {

    public static final String ACTION_START = "com.ehessan.prayertimes.PLAY_AUDIO";
    public static final String ACTION_STOP = "com.ehessan.prayertimes.STOP_AUDIO";
    static final int NOTIF_ID = 4200;

    MediaPlayer player;
    PowerManager.WakeLock wakeLock;

    static void start(Context ctx, String audioFile, String title, String text) {
        Intent i = new Intent(ctx, PrayerAudioService.class)
                .setAction(ACTION_START)
                .putExtra("audioFile", audioFile == null ? "" : audioFile)
                .putExtra("title", title == null ? "مواقيت الصلاة" : title)
                .putExtra("text", text == null ? "" : text);
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Exception e) {}
    }

    static void stopAll(Context ctx) {
        try {
            ctx.startService(new Intent(ctx, PrayerAudioService.class).setAction(ACTION_STOP));
        } catch (Exception e) {}
        try {
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            nm.cancel(NOTIF_ID);
        } catch (Exception e) {}
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            cleanup(intent.getIntExtra("alarmNotifId", -1));
            return START_NOT_STICKY;
        }
        String audioFile = intent != null ? intent.getStringExtra("audioFile") : "";
        String title = intent != null ? intent.getStringExtra("title") : "مواقيت الصلاة";
        String text = intent != null ? intent.getStringExtra("text") : "";
        if (title == null || title.length() == 0) title = "مواقيت الصلاة";
        AlarmScheduler.createChannels(this);
        startForeground(NOTIF_ID, buildNotification(title, text));
        acquireWakeLock();
        play(audioFile);
        return START_NOT_STICKY;
    }

    @SuppressWarnings("deprecation")
    private void play(String audioFile) {
        try { stopPlayer(); } catch (Exception e) {}
        boolean started = false;
        if (audioFile != null && audioFile.length() > 0) {
            try {
                player = new MediaPlayer();
                if (Build.VERSION.SDK_INT >= 21) {
                    player.setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build());
                } else {
                    player.setAudioStreamType(AudioManager.STREAM_ALARM);
                }
                android.content.res.AssetFileDescriptor afd =
                        getAssets().openFd(audioFile);
                player.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
                try { afd.close(); } catch (Exception e) {}
                player.prepare();
                player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                    @Override public void onCompletion(MediaPlayer mp) { cleanup(); }
                });
                player.start();
                started = true;
            } catch (Exception e) {
                started = false;
            }
        }
        if (!started) {
            // تراجع: نغمة المنبه الافتراضية (يضمن ألا يكون التنبيه صامتاً أبداً)
            try {
                stopPlayer();
                Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
                if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                player = new MediaPlayer();
                player.setDataSource(this, uri);
                if (Build.VERSION.SDK_INT >= 21) {
                    player.setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build());
                } else {
                    player.setAudioStreamType(AudioManager.STREAM_ALARM);
                }
                player.prepare();
                player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                    @Override public void onCompletion(MediaPlayer mp) { cleanup(); }
                });
                player.start();
                started = true;
            } catch (Exception e) {
                cleanup();
            }
        }
    }

    private void acquireWakeLock() {
        try {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PrayerTimes:alertAudio");
            }
            if (!wakeLock.isHeld()) wakeLock.acquire(10 * 60 * 1000);
        } catch (Exception e) {}
    }

    private void releaseWakeLock() {
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Exception e) {}
    }

    @SuppressWarnings("deprecation")
    private Notification buildNotification(String title, String text) {
        PendingIntent content = AlarmScheduler.launchPI(this);
        PendingIntent stop = PendingIntent.getService(this, NOTIF_ID + 1,
                new Intent(this, PrayerAudioService.class).setAction(ACTION_STOP),
                AlarmScheduler.piFlags());
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, AlarmScheduler.CHANNEL_ALERTS);
        } else {
            b = new Notification.Builder(this)
                    .setPriority(Notification.PRIORITY_MAX)
                    .setCategory(Notification.CATEGORY_ALARM);
        }
        b.setContentTitle(title)
                .setContentText(text == null ? "" : text)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(content)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause,
                        getString(R.string.stop_button), stop);
        return b.build();
    }

    private void stopPlayer() {
        try { if (player != null) { player.stop(); } } catch (Exception e) {}
        try { if (player != null) { player.release(); } } catch (Exception e) {}
        player = null;
    }

    private void cleanup() { cleanup(-1); }

    private void cleanup(int extraNotifId) {
        stopPlayer();
        releaseWakeLock();
        try { stopForeground(true); } catch (Exception e) {}
        try {
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            nm.cancel(NOTIF_ID);
            if (extraNotifId > 0) nm.cancel(extraNotifId);
        } catch (Exception e) {}
        stopSelf();
    }

    @Override public void onDestroy() {
        stopPlayer();
        releaseWakeLock();
        super.onDestroy();
    }
}
