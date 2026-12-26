package com.ehessan.prayertimes;

import android.app.AlarmManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.webkit.JavascriptInterface;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * الجسر الأصلي AndroidPrayer — عقد كامل مستخرج من prayer-times.html وAPK v26.52:
 * الجلب عبر الأصلي (بديل CORS)، الموقع، الحافظة، الهاتف، الروابط، معرّف الجهاز،
 * المنبّهات الدقيقة (جدولة/إلغاء/صلاحية)، تنزيل تحديث HTML وإعادة التحميل،
 * تشغيل/إيقاف الصوت، الإدخال الصوتي، والوضع الخفيف/الكامل.
 */
public class NativeBridge {

    final MainActivity act;
    private final java.util.concurrent.ExecutorService pool = Executors.newSingleThreadExecutor();
    private volatile String lastBody = "";

    // إدخال صوتي معلّق حتى يُمنح الإذن
    static volatile String pendingSpeechCb = null;
    static volatile String pendingSpeechLang = null;
    static volatile String lastSpeechLang = null;
    private SpeechRecognizer recognizer;

    public NativeBridge(MainActivity act) { this.act = act; }

    // ==================== الجلب ====================

    /** fetchUrl(url, callbackName) — جلب عبر الأصلي ثم استدعاء callbackName(النص) */
    @JavascriptInterface public void fetchUrl(String url, String callback) {
        fetchInternal(url, callback, 12000);
    }

    /** fetchUrlT(url, callbackName, timeoutMs) — جلب بمهلة صريحة */
    @JavascriptInterface public void fetchUrlT(String url, String callback, int timeoutMs) {
        fetchInternal(url, callback, timeoutMs > 0 ? timeoutMs : 12000);
    }

    /** getFetchResult() — آخر جسم جلب متزامن (نمط HTML: احتياط عند غياب الرد) */
    @JavascriptInterface public String getFetchResult() { return lastBody; }

    private void fetchInternal(final String url, final String callback, final int timeoutMs) {
        if (url == null || url.length() == 0) { act.jsCallback(callback, "\"\""); return; }
        pool.execute(new Runnable() { @Override public void run() {
            String body = "";
            try {
                if (url.startsWith("local://")) {
                    body = readLocalFile(new File(act.getFilesDir(), url.substring(8)));
                } else if (url.startsWith("file://")) {
                    body = readLocalFile(new File(Uri.parse(url).getPath()));
                } else {
                    body = httpGet(url, timeoutMs);
                }
            } catch (Exception e) { body = ""; }
            lastBody = body;
            act.jsCallback(callback, JSONObject.quote(body));
        }});
    }

    private static String httpGet(String urlStr, int timeoutMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        c.setConnectTimeout(Math.max(3000, timeoutMs));
        c.setReadTimeout(Math.max(3000, timeoutMs));
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "PrayerTimes/26.55 (Android)");
        c.setRequestProperty("Cache-Control", "no-cache");
        int code = c.getResponseCode();
        if (code < 200 || code >= 300) { c.disconnect(); return ""; }
        InputStream in = c.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        try { in.close(); c.disconnect(); } catch (Exception e) {}
        return out.toString("UTF-8");
    }

    private static String readLocalFile(File f) throws Exception {
        if (!f.exists()) return "";
        FileInputStream in = new FileInputStream(f);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        try { in.close(); } catch (Exception e) {}
        return out.toString("UTF-8");
    }

    // ==================== الموقع ====================

    /** nativeLocation(timeoutMs, callbackName) — آخر موقع معروف فوري + إصلاح واحد سريع.
     *  الحمولة: {"ok":true,"lat":..,"lng":..} أو {"ok":false,"reason":"permission"|"error"} */
    @JavascriptInterface public void nativeLocation(int timeoutMs, final String callback) {
        if (!act.hasPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                && !act.hasPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)) {
            act.jsCallback(callback, "{\"ok\":false,\"reason\":\"permission\"}");
            act.requestLocationPermission();
            return;
        }
        final LocationManager lm = (LocationManager) act.getSystemService(Context.LOCATION_SERVICE);
        Location fresh = null;
        for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER}) {
            try {
                Location l = lm.getLastKnownLocation(p);
                if (l != null && (fresh == null || l.getTime() > fresh.getTime())) fresh = l;
            } catch (Exception e) {}
        }
        final Location lastKnown = fresh;
        final long now = System.currentTimeMillis();
        if (lastKnown != null && now - lastKnown.getTime() < 15 * 60 * 1000) {
            replyLocation(callback, lastKnown);
            return;
        }
        // إصلاح واحد سريع + مهلة
        final AtomicBoolean settled = new AtomicBoolean(false);
        final long timeout = timeoutMs > 0 ? timeoutMs : 8000;
        final LocationListener[] holder = new LocationListener[1];
        LocationListener listener = new LocationListener() {
            @Override public void onLocationChanged(Location l) {
                if (settled.compareAndSet(false, true)) {
                    try {
                        lm.removeUpdates(holder[0]);
                    } catch (Exception e) {}
                    replyLocation(callback, l);
                }
            }
            @Override public void onStatusChanged(String p, int st, Bundle ex) {}
            @Override public void onProviderEnabled(String p) {}
            @Override public void onProviderDisabled(String p) {}
        };
        holder[0] = listener;
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestSingleUpdate(LocationManager.GPS_PROVIDER, listener, Looper.getMainLooper());
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestSingleUpdate(LocationManager.NETWORK_PROVIDER, listener, Looper.getMainLooper());
            }
        } catch (Exception e) {
            if (settled.compareAndSet(false, true)) {
                act.jsCallback(callback, "{\"ok\":false,\"reason\":\"error\"}");
            }
            return;
        }
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                if (settled.compareAndSet(false, true)) {
                    try { lm.removeUpdates((LocationListener) null); } catch (Exception e) {}
                    if (lastKnown != null) replyLocation(callback, lastKnown);
                    else act.jsCallback(callback, "{\"ok\":false,\"reason\":\"timeout\"}");
                }
            }
        }, timeout);
    }

    private void replyLocation(String callback, Location l) {
        try {
            JSONObject o = new JSONObject();
            o.put("ok", true);
            o.put("lat", l.getLatitude());
            o.put("lng", l.getLongitude());
            o.put("acc", l.getAccuracy());
            act.jsCallback(callback, JSONObject.quote(o.toString()));
        } catch (Exception e) {}
    }

    @JavascriptInterface public void requestLocationPermission() {
        act.requestLocationPermission();
    }

    // ==================== أدوات عامة ====================

    @JavascriptInterface public void copyText(final String text) {
        act.runOnUiThread(new Runnable() { @Override public void run() {
            try {
                ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("PrayerTimes", text == null ? "" : text));
                act.toast("📋 تم النسخ");
            } catch (Exception e) {}
        }});
    }

    @JavascriptInterface public void callPhone(String number) {
        try {
            act.startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) { act.toast("⚠️ تعذر فتح الهاتف"); }
    }

    @JavascriptInterface public void openUrl(String url) { openExternal(url); }
    @JavascriptInterface public void openExternalUrl(String url) { openExternal(url); }

    private void openExternal(String url) {
        try {
            if (!url.startsWith("http://") && !url.startsWith("https://")
                    && !url.startsWith("mailto:") && !url.startsWith("tel:")) {
                url = "https://" + url;
            }
            act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) { act.toast("⚠️ لا يوجد متصفح"); }
    }

    /** getDeviceId() — معرّف الجهاز (متزامن) */
    @JavascriptInterface public String getDeviceId() {
        try { return Settings.Secure.getString(act.getContentResolver(), Settings.Secure.ANDROID_ID); }
        catch (Exception e) { return ""; }
    }

    // ==================== المنبّهات ====================

    @JavascriptInterface public boolean canScheduleExactAlarms() {
        if (Build.VERSION.SDK_INT >= 31) {
            AlarmManager am = (AlarmManager) act.getSystemService(Context.ALARM_SERVICE);
            return am.canScheduleExactAlarms();
        }
        return true;
    }

    @JavascriptInterface public void requestExactAlarmPermission() {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                act.startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:com.ehessan.prayertimes"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception e) {}
        }
    }

    /** scheduleAlarms(json) — [{triggerAtMs,audioFile,title,text,notifId,requestCode}] */
    @JavascriptInterface public void scheduleAlarms(String json) {
        AlarmScheduler.schedule(act, json);
    }

    @JavascriptInterface public void cancelAllAlarms() {
        AlarmScheduler.cancelAll(act);
    }

    @JavascriptInterface public void startBackgroundService() {
        Intent i = new Intent(act, KeepAliveService.class);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(i);
        else act.startService(i);
    }

    // ==================== تحديث HTML الذاتي ====================

    /** downloadAppUpdate(callbackName) — تنزيل أحدث prayer-times.html وحفظه في filesDir
     *  ثم استدعاء callbackName(true/false) — الواجهة تتحقق وتستدعي reloadUpdatedHtml */
    @JavascriptInterface public void downloadAppUpdate(final String callback) {
        pool.execute(new Runnable() { @Override public void run() {
            boolean ok = false;
            String[] urls = new String[]{MainActivity.HTML_URL_PRIMARY, MainActivity.HTML_URL_FALLBACK};
            for (String u : urls) {
                try {
                    String html = httpGet(u, 20000);
                    if (html != null && html.length() > 300 * 1024 && html.contains("CURRENT_APP_VERSION")) {
                        File tmp = new File(act.getFilesDir(), "prayer-times.html.tmp");
                        FileOutputStream out = new FileOutputStream(tmp);
                        out.write(html.getBytes("UTF-8"));
                        out.flush(); out.close();
                        File dst = new File(act.getFilesDir(), "prayer-times.html");
                        if (dst.exists()) dst.delete();
                        ok = tmp.renameTo(dst);
                        break;
                    }
                } catch (Exception e) { ok = false; }
            }
            act.jsCallback(callback, ok ? "true" : "false");
        }});
    }

    /** reloadUpdatedHtml() — إعادة تحميل الصفحة (يحمّل الملف المحدّث من filesDir تلقائياً) */
    @JavascriptInterface public void reloadUpdatedHtml() {
        act.runOnUiThread(new Runnable() { @Override public void run() { act.recreate(); }});
    }

    // ==================== الصوت ====================

    /** playAudioNow(audioFile, title, text) — تشغيل فوري لمقطع من الأصول مع إشعار */
    @JavascriptInterface public void playAudioNow(String audioFile, String title, String text) {
        PrayerAudioService.start(act, audioFile, title, text);
    }

    @JavascriptInterface public void stopAudio() {
        PrayerAudioService.stopAll(act);
    }

    // ==================== الإدخال الصوتي ====================

    /** startSpeechInput(lang, callbackName) — trMicBridge يستقبل {"type":"partial|final|error","text":...} */
    @JavascriptInterface public void startSpeechInput(String lang, String callback) {
        pendingSpeechCb = callback;
        pendingSpeechLang = lang;
        if (!act.hasPermission(android.Manifest.permission.RECORD_AUDIO)) {
            speechReply(callback, "error", "إذن الميكروفون غير ممنوح");
            act.requestMicPermission();
            return;
        }
        startSpeechInternal(act, lang, callback);
        pendingSpeechCb = null;
    }

    static void startSpeechInternal(final MainActivity act, String lang, final String callback) {
        act.runOnUiThread(new Runnable() { @Override public void run() {
            act.bridge.startSpeechOnUi(act, lang, callback);
        }});
    }

    void startSpeechOnUi(Context ctx, String lang, final String callback) {
        stopRecognizer();
        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(ctx);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onResults(Bundle results) {
                    java.util.ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    speechReply(callback, "final", list != null && list.size() > 0 ? list.get(0) : "");
                }
                @Override public void onPartialResults(Bundle partialResults) {
                    java.util.ArrayList<String> list = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (list != null && list.size() > 0) speechReply(callback, "partial", list.get(0));
                }
                @Override public void onError(int error) {
                    speechReply(callback, "error", "خطأ التعرف الصوتي " + error);
                }
                @Override public void onReadyForSpeech(Bundle params) {}
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float rmsdB) {}
                @Override public void onBufferReceived(byte[] buffer) {}
                @Override public void onEndOfSpeech() {}
                @Override public void onEvent(int eventType, Bundle params) {}
            });
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            if (lang != null && lang.length() > 0) i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
            recognizer.startListening(i);
        } catch (Exception e) {
            speechReply(callback, "error", "التعرف الصوتي غير مدعوم");
        }
    }

    @JavascriptInterface public void stopSpeechInput() {
        act.runOnUiThread(new Runnable() { @Override public void run() { stopRecognizer(); }});
    }

    void stopRecognizer() {
        try { if (recognizer != null) { recognizer.stopListening(); recognizer.destroy(); } } catch (Exception e) {}
        recognizer = null;
    }

    private void speechReply(String callback, String type, String text) {
        try {
            JSONObject o = new JSONObject();
            o.put("type", type);
            o.put("text", text == null ? "" : text);
            act.jsCallback(callback, JSONObject.quote(o.toString()));
        } catch (Exception e) {}
    }

    // ==================== الوضع الخفيف/الكامل ====================

    @JavascriptInterface public boolean isUsingLite() {
        return act.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
                .getBoolean("use_lite", false);
    }

    @JavascriptInterface public void switchToLite() {
        act.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).edit().putBoolean("use_lite", true).commit();
        act.runOnUiThread(new Runnable() { @Override public void run() { act.recreate(); }});
    }

    @JavascriptInterface public void switchToFull() {
        act.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).edit().putBoolean("use_lite", false).commit();
        act.runOnUiThread(new Runnable() { @Override public void run() { act.recreate(); }});
    }
}
