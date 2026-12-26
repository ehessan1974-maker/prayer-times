# بناء APK خطوة بخطوة — مشروع غلاف مواقيت الصلاة v26.55

هذا المشروع هو إعادة بناء كاملة لغلاف أندرويد v26.52 (نفس البنية والحزمة `com.ehessan.prayertimes` وجميع الـ24 طريقة في جسر `AndroidPrayer`) مع التصحيح الجوهري: **مجلد الأصول يضم المقاطع الثلاثة الجديدة** (السحور ساعة ونصف / ساعة، الثلث الأخير من الليل) + نسخة HTML v26.55.

## أولَاً: أين مجلد `assets`؟ (جواب سؤالك مباشرة)

في هذا المشروع — جاهز ومعبأ بالفعل:

```
prayer-times-android/
└─ app/src/main/assets/          ← هذا هو مجلد assets
   ├─ prayer-times.html           (v26.55 — يحدّث ذاتياً بعد التثبيت)
   ├─ prayer-times-lite.html      (النسخة المبسطة للأجهزة القديمة)
   └─ 16 مقطع mp3 (منها المقاطع العربية الأربعة الجديدة)
```

- في **Android Studio**: من الشجرة الجانبية: `app` → `src` → `main` → `assets`.
- **إن وجدتَ مشروع ديسمبر القديم على جهازك** فمساره هو `app/src/main/assets/` كذلك — إن أردت بناء من مشروعك القديم انسخ إليه المقاطع الثلاثة العربية الجديدة (موجودة في مجلد `assets` هنا) واستبدل `prayer-times.html` بنسخة v26.55 ثم ابنِ.

## ثانياً: ثلاثة طرق لبناء APK — اختر ما يناسبك

### الطريقة 1 — Android Studio (الأكثر يدوية)

1. حمّل Android Studio مجاناً من developer.android.com/studio (يتطلب ~4GB مساحة).
2. File → Open → اختر مجلد `prayer-times-android` → انتظر اكتمال Gradle Sync (ينزّل أدوات البناء أول مرة، يحتاج إنترنت).
3. Build → **Generate Signed Bundle / APK** → اختر **APK** → Next.
4. في Key store path: اضغط Choose existing واختر `app/prayertimes-release.keystore` وكلمتا السر: `prayertimes2026` (المفتاح الافتراضي المرفق — أو اختر مفتاحك الأصلي من ديسمبر إن وجدته، انظر التنبيه أسفل الملف).
5. Next → اختر flavor بلا شيء → **release** → Finish.
6. ستجد الملف في `app/release/app-release.apk` → غيّر اسمه إلى `prayer-times-v26.55.apk`.

### الطريقة 2 — GitHub Actions بدون تثبيت أي شيء على جهازك (موصى بها)

المشروع يحمل سير بناء آلي جاهزاً `.github/workflows/build-apk.yml`:

1. على github.com أنشئ مستودعاً **جديداً** (خاص أو عام — ليس مستودع مواقيت الموجود) مثلاً `prayer-times-android`.
2. في المستودع الجديد: **Add file → Upload files** → اسحب مجلد المشروع كاملاً (السحب يحفظ المجلدات الفرعية) → Commit.
   - لا ترفع مجلد `app/build` إن وُجد، ولا ملفات `.idea`.
3. تبويب **Actions** → سيبدأ سير «بناء APK» تلقائياً → انتظِر ~5-10 دقائق.
4. حمّل الـAPK من تبويب Actions (Artifacts) أو من **Releases** — سيكون باسم `prayer-times-v26.55.apk` ومرفوعاً تلقائياً كإصدار v26.55 في المستودع الجديد.
5. انسخ الملف المرفوع إلى الإصدار في المستودع العام `ehessan1974-maker/prayer-times` (أو مباشرة: شغّل `نشر-إصدار-أندرويد.ps1` مع مسار الـAPK وهو ينشئ الإصدار ويرفعه في المستودع العام وحدّث version.json دفعة واحدة).

### الطريقة 3 — سطر الأوامر (إن كان لديك JDK 17 وأدوات SDK)

```
cd prayer-times-android
gradlew assembleRelease          # في ويندوز: gradlew.bat
# الناتج: app/build/outputs/apk/release/app-release.apk
```

## ثالثاً: تحقّق قبل النشر (نقطة فشل v26.52!)

غيّر امتداد APK إلى `.zip` وافتحه و **تأكد أن `assets/` يحوي المقاطع العربية الثلاثة**:
- `بدأ الآن وقت السحور ... ساعة ونصف.mp3`
- `بدأ الآن وقت السحور ... ساعة واحدة.mp3`
- `بدء الآن الثلث الأخير من الليل.mp3`

ثم انشر كما في الدليل الرئيسي: `نشر-إصدار-أندرويد.ps1` (ينشئ Release + يرفع APK + يحدّث version.json) → ادفع version.json بـPrayerTimesPusher.

## ⚠️ تنبيه التواقيع — مهم جداً

| حالتك | النتيجة |
|---|---|
| وجدتَ مفتاح ديسمبر الأصلي (ابحث عن `*.jks` أو `*.keystore` على جهازك — اسمه في الـAPK القديم PRAYERTI) | استخدمه في الخطوة 4 / أو سر KEYSTORE_B64 في Actions → **تثبيت التحديث فوق v26.52 مباشرة بلا حذف** وكل الإعدادات والمواقع محفوظة |
| لم تجد المفتاح الأصلي → استخدمتَ المرفق الافتراضي | **التثبيت يتطلب إزالة v26.52 أولاً مرة واحدة** (ضبط الموقع والإعدادات من جديد بعدها)، ثم كل التحديثات القادمة تتم فوق بعضها بلا حذف — وفي المقابل احتفظ بالملف `prayertimes-release.keystore` وكلمة `prayertimes2026` في مكان آمن دائمًا |

## ما منفَّذ في الغلاف (مطابق لعقد v26.52 بالكامل)

- الجسر `AndroidPrayer` — الـ24 طريقة: fetchUrl/fetchUrlT/getFetchResult (مع دعم local:// وfile://)، nativeLocation (آخر موقع + إصلاح سريع + مهلة)، requestLocationPermission، copyText، callPhone، openUrl/openExternalUrl، getDeviceId، canScheduleExactAlarms/requestExactAlarmPermission، scheduleAlarms/cancelAllAlarms (حفظ + setAlarmClock دقيق)، startBackgroundService، downloadAppUpdate (تنزيل HTML إلى filesDir من المصدرين raw+jsdelivr)، reloadUpdatedHtml، playAudioNow/stopAudio، startSpeechInput/stopSpeechInput (بث partial/final/error)، isUsingLite/switchToLite/switchToFull.
- إعدادات WebView الحرجة للتحديث الذاتي: `AllowUniversalAccessFromFileURLs` + `AllowFileAccessFromFileURLs` + MixedContent دائماً — دونها يفشل تحديث الواجهة من file://.
- AlarmReceiver: إشعار شاشة كاملة على القفل + زر «إيقاف الصوت» + تشغيل المقطع من الأصول مع تراجع لنغمة المنبه الافتراضية إذا فشل فتح المقطع (فلا تنبيه صامت أبداً).
- BootReceiver: إعادة الجدولة بعد إعادة تشغيل الجهاز وتحديث التطبيق.
- KeepAliveService: نبضة صيانة كل 12 ساعة تعيد تأكيد المنبّهات.
- تنزيل تحديثات APK من الرابط داخل التطبيق عبر DownloadManager مع مطالبة التثبيت.
- اختر الملفات/الكاميرا عبر WebChromeClient (مرفقات 📄📷 كما في v26.50+).
