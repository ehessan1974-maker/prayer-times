package com.ehessan.prayertimes;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

/**
 * مجدول المنبّهات الأصلي — يستقبل قائمة المنبّهات JSON من الواجهة عبر scheduleAlarms
 * (الحقول: triggerAtMs, audioFile, title, text, notifId, requestCode)، يحفظها في
 * التفضيلات لإعادة الجدولة بعد إعادة التشغيل/التحديث، ويجدولها كمنبهات دقيقة
 * (setAlarmClock — الأوثق تحت Doze وتظهر أيقونة المنبه).
 */
public class AlarmScheduler {

    static final String PREFS = "prayer_alarms";
    static final String KEY_DATA = "alarm_data";
    static final String KEY_CODES = "alarm_codes";
    static final String CHANNEL_ALERTS = "prayer_alerts";
    static final String CHANNEL_KEEPALIVE = "prayer_keepalive";

    /** جدولة قائمة جديدة (تُلغي السابقة أولاً — نمط syncAlarmsToNative في الواجهة) */
    static synchronized void schedule(Context ctx, String json) {
        try {
            JSONArray arr = new JSONArray(json);
            cancelAll(ctx);
            ArrayList<JSONObject> future = new ArrayList<JSONObject>();
            ArrayList<String> codes = new ArrayList<String>();
            long now = System.currentTimeMillis();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject a = arr.getJSONObject(i);
                // لا تُسقط المنبهات القريبة (مثل الدعاء بعد الأذان) لمجرد أنها خلال 5 ثوانٍ؛\n                // AlarmManager يستطيع تنفيذ الموعد القريب فوراً، أما الماضي فيُستبعد.\n                if (a.optLong("triggerAtMs", 0) > now) {
                    future.add(a);
                    codes.add(String.valueOf(a.optInt("requestCode", (int) (a.optLong("triggerAtMs") % 100000))));
                }
            }
            if (future.size() > 0) {
                JSONArray fa = new JSONArray();
                for (JSONObject a : future) fa.put(a);
                prefs(ctx).edit()
                        .putString(KEY_DATA, fa.toString())
                        .putString(KEY_CODES, join(codes))
                        .commit();
            }
            scheduleList(ctx, future);
        } catch (Exception e) {}
    }

    /** إعادة جدولة المحفوظ (بعد الإقلاع / التحديث / الصيانة الدورية) */
    static synchronized void rescheduleFromPrefs(Context ctx) {
        try {
            String data = prefs(ctx).getString(KEY_DATA, "");
            if (data == null || data.length() == 0) return;
            JSONArray arr = new JSONArray(data);
            ArrayList<JSONObject> future = new ArrayList<JSONObject>();
            long now = System.currentTimeMillis();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject a = arr.getJSONObject(i);
                if (a.optLong("triggerAtMs", 0) > now + 5000) future.add(a);
            }
            scheduleList(ctx, future);
        } catch (Exception e) {}
    }

    static synchronized void cancelAll(Context ctx) {
        try {
            String[] codes = prefs(ctx).getString(KEY_CODES, "").split(",");
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            for (String c : codes) {
                if (c == null || c.length() == 0) continue;
                try {
                    int code = Integer.parseInt(c.trim());
                    am.cancel(alarmPI(ctx, code));
                } catch (Exception e) {}
            }
            prefs(ctx).edit().remove(KEY_DATA).remove(KEY_CODES).commit();
        } catch (Exception e) {}
    }

    private static void scheduleList(Context ctx, ArrayList<JSONObject> alarms) {
        if (alarms.size() == 0) return;
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        boolean exact = canExact(ctx);
        for (JSONObject a : alarms) {
            try {
                long trigger = a.optLong("triggerAtMs");
                int code = a.optInt("requestCode", (int) (trigger % 100000));
                PendingIntent pi = alarmPI(ctx, code, a);
                if (exact) {
                    am.setAlarmClock(new AlarmManager.AlarmClockInfo(trigger, launchPI(ctx)), pi);
                } else if (Build.VERSION.SDK_INT >= 23) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi);
                } else {
                    am.setExact(AlarmManager.RTC_WAKEUP, trigger, pi);
                }
            } catch (Exception e) {}
        }
    }

    static boolean canExact(Context ctx) {
        if (Build.VERSION.SDK_INT >= 31) {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            return am.canScheduleExactAlarms();
        }
        return true;
    }

    private static PendingIntent alarmPI(Context ctx, int code, JSONObject a) {
        Intent i = new Intent(ctx, AlarmReceiver.class);
        try {
            i.putExtra("audioFile", a.optString("audioFile", ""));
            i.putExtra("title", a.optString("title", "مواقيت الصلاة"));
            i.putExtra("text", a.optString("text", ""));
            i.putExtra("notifId", a.optInt("notifId", 3000));
            i.putExtra("requestCode", code);
        } catch (Exception e) {}
        return PendingIntent.getBroadcast(ctx, code, i, piFlags());
    }

    private static PendingIntent alarmPI(Context ctx, int code) {
        // للإلغاء: نفس requestCode ونفس المكون (الحقول الإضافية لا تدخل في المطابقة)
        return PendingIntent.getBroadcast(ctx, code,
                new Intent(ctx, AlarmReceiver.class), piFlags());
    }

    static PendingIntent launchPI(Context ctx) {
        Intent i = new Intent(ctx, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(ctx, 900000, i, piFlags());
    }

    static int piFlags() {
        return PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
    }

    static android.content.SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String join(ArrayList<String> list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    /** قنوات الإشعارات — تُنشأ مرة واحدة (أندرويد 26+) */
    static synchronized void createChannels(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        android.app.NotificationManager nm =
                (android.app.NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        android.app.NotificationChannel alerts = new android.app.NotificationChannel(
                CHANNEL_ALERTS, "تنبيهات الصلوات وأوقات الصيام",
                android.app.NotificationManager.IMPORTANCE_HIGH);
        alerts.setDescription("تنبيه قبل الأذان، السحور، والثلث الأخير من الليل");
        alerts.enableVibration(true);
        alerts.setVibrationPattern(new long[]{500, 200, 500, 200, 500});
        alerts.setSound(null, null); // الصوت يُشغَّل من الأصول عبر PrayerAudioService
        nm.createNotificationChannel(alerts);
        android.app.NotificationChannel keep = new android.app.NotificationChannel(
                CHANNEL_KEEPALIVE, "حفظ المنبّهات في الخلفية",
                android.app.NotificationManager.IMPORTANCE_LOW);
        keep.setSound(null, null);
        nm.createNotificationChannel(keep);
    }
}
