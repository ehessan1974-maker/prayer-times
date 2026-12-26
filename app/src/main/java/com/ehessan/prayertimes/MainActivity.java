package com.ehessan.prayertimes;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.webkit.GeolocationPermissions;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

/**
 * النشاط الرئيسي — WebView يحمل نسخة الواجهة (المحدّثة ذاتياً من filesDir أو الأصول)
 * ويسجّل الجسر الأصلي AndroidPrayer، ويعالج روابط التحديث والمرفقات والأذونات.
 * أعيد بناؤه بأمانة وفق عقد الجسر المستخرج من prayer-times.html وAPK v26.52.
 */
public class MainActivity extends Activity {

    public static final String HTML_URL_PRIMARY =
            "https://raw.githubusercontent.com/ehessan1974-maker/prayer-times/main/prayer-times.html";
    public static final String HTML_URL_FALLBACK =
            "https://cdn.jsdelivr.net/gh/ehessan1974-maker/prayer-times@main/prayer-times.html";

    static final String PREFS = "prayer_prefs";
    static final int REQ_PERM_LOC = 102;
    static final int REQ_PERM_MIC = 103;
    static final int REQ_PERM_NOTIF = 104;
    static final int REQ_CHOOSER = 105;

    WebView webView;
    public NativeBridge bridge;
    private WebChromeClient.FileChooserParams fileChooserParams;
    private android.webkit.ValueCallback<Uri[]> filePathCallback;
    private long lastApkDownloadId = -1;

    private final BroadcastReceiver downloadDoneReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
            if (id == lastApkDownloadId && id >= 0) {
                try {
                    Intent open = new Intent(Intent.ACTION_VIEW,
                            Uri.parse("content://downloads/all_downloads/" + id));
                    open.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(open);
                } catch (Exception e) {
                    toast("⚠️ حمّل التحديث من مجلد التنزيلات");
                }
            }
        }
    };

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        webView = new WebView(this);
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        // حرج للتحديث الذاتي: JS يقرأ الملف المحدّث عبر XHR من filesDir، ويجلب https من صفحة file://
        s.setAllowFileAccessFromFileURLs(true);
        s.setAllowUniversalAccessFromFileURLs(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setGeolocationEnabled(true);
        s.setSupportZoom(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        webView.setBackgroundColor(0xFFFFFFFF);

        webView.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(url);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return handleUrl(req.getUrl().toString());
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override public void onGeolocationPermissionsShowPrompt(String origin,
                    GeolocationPermissions.Callback callback) {
                if (hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
                    callback.invoke(origin, true, false);
                } else {
                    callback.invoke(origin, false, false);
                    requestLocationPermission();
                }
            }
            @Override public boolean onShowFileChooser(WebView view,
                    android.webkit.ValueCallback<Uri[]> callback, FileChooserParams params) {
                filePathCallback = callback;
                fileChooserParams = params;
                try {
                    Intent i = params.createIntent();
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivityForResult(i, REQ_CHOOSER);
                    return true;
                } catch (Exception e) {
                    filePathCallback = null;
                    return false;
                }
            }
            @Override public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(new Runnable() { @Override public void run() {
                    try { request.grant(request.getResources()); } catch (Exception e) {}
                }});
            }
        });

        bridge = new NativeBridge(this);
        webView.addJavascriptInterface(bridge, "AndroidPrayer");
        setContentView(webView);

        // إشعارات أندرويد 13+: إذن وقت التشغيل
        if (Build.VERSION.SDK_INT >= 33
                && !hasPermission(Manifest.permission.POST_NOTIFICATIONS)) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_PERM_NOTIF);
        }
        // استقبال اكتمال تنزيل تحديث APK
        IntentFilter df = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(downloadDoneReceiver, df, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(downloadDoneReceiver, df);
        }
        loadPage();
    }

    /** تحميل الصفحة: الملف المحدّث ذاتياً من filesDir إن وُجد، وإلا الأصول (كامل/خفيف) */
    public void loadPage() {
        boolean lite = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("use_lite", false);
        if (lite) {
            webView.loadUrl("file:///android_asset/prayer-times-lite.html");
            return;
        }
        java.io.File updated = new java.io.File(getFilesDir(), "prayer-times.html");
        if (updated.exists() && updated.length() > 200 * 1024) {
            webView.loadUrl("file://" + updated.getAbsolutePath());
        } else {
            webView.loadUrl("file:///android_asset/prayer-times.html");
        }
    }

    /** استدعاء دالة JS عمومية بالاسم مع حمولة نصية (نمط الجسر: fetchUrl/nativeLocation/downloadAppUpdate) */
    public void jsCallback(final String callbackName, final String jsPayload) {
        if (callbackName == null || callbackName.length() == 0) return;
        runOnUiThread(new Runnable() { @Override public void run() {
            if (webView == null) return;
            try {
                webView.evaluateJavascript(
                    "try{if(typeof " + callbackName + "===\"function\"){"
                    + callbackName + "(" + jsPayload + ");}}catch(_eJ){}", null);
            } catch (Exception e) {}
        }});
    }

    private boolean handleUrl(String url) {
        if (url == null) return false;
        if (url.startsWith("file://") || url.startsWith("about:") || url.startsWith("data:")) {
            return false; // تنقّل داخلي
        }
        // رابط تحديث APK: تنزيل عبر DownloadManager ثم مطالبة التثبيت
        if (url.contains("/releases/download/") && url.endsWith(".apk")) {
            startApkDownload(url);
            return true;
        }
        openExternally(url);
        return true;
    }

    void openExternally(String url) {
        try {
            if (!url.startsWith("http://") && !url.startsWith("https://")
                    && !url.startsWith("mailto:") && !url.startsWith("tel:")) {
                url = "https://" + url;
            }
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            toast("⚠️ لا يوجد متصفح");
        }
    }

    void startApkDownload(String url) {
        try {
            String name = url.substring(url.lastIndexOf('/') + 1);
            if (name.length() == 0) name = "prayer-times-update.apk";
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            r.setTitle("تنزيل تحديث مواقيت الصلاة");
            r.setDescription(name);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            lastApkDownloadId = dm.enqueue(r);
            toast("⏳ جارٍ تنزيل التحديث — سيُفتح للتثبيت عند الاكتمال");
        } catch (Exception e) {
            toast("⚠️ تعذر التنزيل — سيُفتح الرابط بالمتصفح");
            openExternally(url);
        }
    }

    public boolean hasPermission(String perm) {
        if (Build.VERSION.SDK_INT < 23) return true;
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    public void requestLocationPermission() {
        if (Build.VERSION.SDK_INT >= 23 && !hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_PERM_LOC);
        }
    }

    public void requestMicPermission() {
        if (Build.VERSION.SDK_INT >= 23 && !hasPermission(Manifest.permission.RECORD_AUDIO)) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERM_MIC);
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_PERM_MIC && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            // أعِد إطلاق الإدخال الصوتي بعد منح الإذن
            NativeBridge.lastSpeechLang = NativeBridge.pendingSpeechLang;
            if (NativeBridge.pendingSpeechCb != null) {
                final String cb = NativeBridge.pendingSpeechCb;
                final String lang = NativeBridge.pendingSpeechLang;
                NativeBridge.pendingSpeechCb = null;
                runOnUiThread(new Runnable() { @Override public void run() {
                    NativeBridge.startSpeechInternal(MainActivity.this, lang, cb);
                }});
            }
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_CHOOSER && filePathCallback != null) {
            Uri[] results = null;
            if (resultCode == RESULT_OK && fileChooserParams != null) {
                results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            }
            if (results == null) results = new Uri[0];
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        }
    }

    void toast(String msg) {
        try {
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        } catch (Exception e) {}
    }

    @Override public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        try { unregisterReceiver(downloadDoneReceiver); } catch (Exception e) {}
        if (webView != null) webView.destroy();
        super.onDestroy();
    }
}
