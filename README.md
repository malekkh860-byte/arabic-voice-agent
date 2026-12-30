# المساعد الصوتي العربي — Arabic Voice Agent

**Made by Malek khallouf**

مساعد صوتي عربي خفيف لأندرويد يتحكم بهاتفك عبر الأوامر الصوتية: يفتح التطبيقات، ينقر، يكتب، يمرّر، يرجع، يبدّل بعض الإعدادات، ويشرح كل خطوة بصوت عربي. يعمل بالكامل على الهاتف: **بدون روت، بدون حاسوب، وبدون ADB**.

- الإصدار الأدنى: Android 10 (API 29) — ويعمل حتى أحدث إصدارات أندرويد.
- مُحسَّن للهواتف المتوسطة (مثل MediaTek Helio G80، رام 4–6 GB، MIUI / Android 12).
- واجهة عربية كاملة من اليمين إلى اليسار، ثيم داكن خفيف.
- مفتوح المصدر برخصة MIT.

---

## تحميل APK جاهز (بدون بناء)

كل دفعة إلى الفرع `main` تبني التطبيق تلقائياً على GitHub Actions وتنشر نسخة جديدة في صفحة الإصدارات:

- **صفحة الإصدارات:** <https://github.com/malekkh860-byte/arabic-voice-agent/releases>
- **تحميل مباشر (النسخة الأحدث):**
  - النسخة الخفيفة (R8): <https://github.com/malekkh860-byte/arabic-voice-agent/releases/download/latest-apk/app-release.apk>
  - نسخة التصحيح: <https://github.com/malekkh860-byte/arabic-voice-agent/releases/download/latest-apk/app-debug.apk>

افتح الرابط من متصفح الهاتف، حمّل الملف، ثم اسمح لمدير الملفات بتثبيت التطبيقات غير المعروفة واضغط على الملف لتثبيته.

> النسخة `release` موقّعة بمفتاح التصحيح (debug key) حتى تُثبَّت مباشرة بدون إنشاء keystore. إن أردت نشر التطبيق على المتجر فأنشئ مفتاحك الخاص وعدّل `app/build.gradle.kts`.

---

## المزايا

1. **واجهة عربية RTL كاملة** بأربعة تبويبات: المحادثة، السجل، الصلاحيات، الإعدادات.
2. **التفاعل الصوتي أولاً**
   - زر ميكروفون يستخدم `SpeechRecognizer` المدمج في أندرويد مع دعم العربية (`ar-SA`)، مع إمكانية الكتابة النصية أيضاً.
   - ردود منطوقة عبر `TextToSpeech` بالعربية، مع زر كتم/إيقاف فوري.
3. **التحكم الكامل بالهاتف عبر `AccessibilityService`**
   - قراءة الشاشة الحالية كشجرة مرقّمة مضغوطة: الرقم، النوع، النص، حدود العنصر القابل للنقر.
   - العمليات: `tap(elementId)`، `type_text(elementId, text)`، `scroll(direction)`، `open_app(packageName)`، `press_back()`، `press_home()`، `toggle_setting(name)`.
   - إعادة قراءة الشاشة الحية قبل كل عملية، وإيقاف التنفيذ بهدوء إذا تغيّرت الشاشة.
4. **طبقة أمان وموافقة**
   - بطاقة تأكيد عربية واضحة قبل أي عملية حساسة: إرسال رسالة، حذف، مكالمة، دفع/شراء، فتح تطبيق بنكي أو تطبيق اتصال، تغيير إعداد حساس (واي فاي، بلوتوث، طيران، موقع، عدم الإزعاج).
   - لا تُقرأ كلمات المرور أبداً (تظهر كـ «[كلمة مرور]» ولا يمكن النقر عليها أو الكتابة فيها)، ولا تُقرأ شاشات البنوك والدفع وشاشة القفل، ولا تُنفَّذ عليها أي عملية.
5. **محرك ذكاء اصطناعي متعدد المزوّدين** (بدون مفاتيح مبرمجة داخل التطبيق)
   - **Google Gemini**: الموديل الافتراضي `gemini-2.5-flash` ويمكن تغييره (مثل `gemini-flash-latest`).
   - **أي مزود متوافق مع OpenAI**: Base URL + API Key + اسم الموديل — OpenRouter (موديلات `:free`)، Cloudflare Workers AI، أو خادمك الخاص.
   - **تبديل تلقائي ذكي** إلى المزوّد الاحتياطي عند خطأ 429 أو انتهاء الحصة أو خطأ الخادم أو تعذّر الاتصال.
   - زر **«اختبار الاتصال»** لكل مزوّد برسائل حالة عربية واضحة.
   - المفاتيح تُحفظ مشفّرة على الجهاز عبر **Android Keystore** (AES-256-GCM).
6. **شاشة موثوقية MIUI / البطارية**
   - أزرار وإرشادات لتفعيل خدمة إمكانية الوصول، منح إذن الميكروفون، إيقاف تحسين البطارية، وفتح شاشة التشغيل التلقائي (Autostart) مع بدائل لهواتف Huawei / OPPO / vivo / Samsung.
7. **سجل العمليات**: كل إجراء ونتيجته مع الوقت، محفوظ محلياً.

---

## كيف يعمل؟

```
أمر صوتي/نصي
   ↓
قراءة شجرة الشاشة المرقّمة (AccessibilityService)
   ↓
إرسال الطلب + الشجرة إلى النموذج (Gemini أو مزود متوافق) مع تعليمات صارمة ليرد بـ JSON فقط
   ↓
{"say":"...","action":{...},"done":false}
   ↓
فحص الأمان → تأكيد المستخدم إن لزم → إعادة فحص الشاشة → تنفيذ العملية
   ↓
تكرار حتى done=true (بحد أقصى 8 خطوات)
```

صيغة العملية:

```json
{"type":"tap","elementId":12}
{"type":"type_text","elementId":5,"text":"مرحباً"}
{"type":"scroll","direction":"down"}
{"type":"open_app","packageName":"com.whatsapp"}
{"type":"press_back"}
{"type":"press_home"}
{"type":"toggle_setting","name":"flashlight"}
```

الإعدادات المدعومة في `toggle_setting`: `wifi` و`bluetooth` و`flashlight` و`airplane` و`location` و`dnd`.
الكشاف يُبدَّل مباشرة. الواي فاي والبلوتوث والطيران والموقع تُفتح لوحاتها/إعداداتها الرسمية لأن أندرويد 10+ يمنع التبديل الصامت من تطبيق عادي. وضع عدم الإزعاج يُبدَّل مباشرة بعد منح إذن «الوصول إلى وضع عدم الإزعاج».

---

## بناء APK

### 1) البناء التلقائي عبر GitHub Actions (مُفعَّل مسبقاً)

- ارفع أي تعديل إلى الفرع `main` (أو شغّل Workflow «Build APK» يدوياً من تبويب Actions).
- الملف `.github/workflows/build.yml` يبني `app-release.apk` و`app-debug.apk`، يرفعهما كـ Artifacts، ويحدّث إصدار `latest-apk` في صفحة Releases.
- عند إنشاء وسم (tag) مثل `v1.0.0` يُنشر إصدار رسمي بنفس الملفات.

### 2) البناء محلياً

المتطلبات: JDK 17، وAndroid SDK يحتوي `platforms;android-35` و`build-tools;35.0.0`.

```bash
# 1. اضبط مسار Android SDK (أو استخدم Android Studio مباشرة)
export ANDROID_HOME=/path/to/android-sdk

# 2. (مرة واحدة فقط) أنشئ ملفات Gradle Wrapper إن لم تكن موجودة
#    يتطلب Gradle 8.9 مثبتاً: https://gradle.org/releases/
gradle wrapper --gradle-version 8.9

# 3. ابنِ نسخة التصحيح
chmod +x gradlew
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk

# أو النسخة الخفيفة (R8)
./gradlew assembleRelease      # app/build/outputs/apk/release/app-release.apk
```

أو افتح المجلد في Android Studio (Ladybug أو أحدث) واضغط Run.

> إن فتحت المشروع في Android Studio لأول مرة فسيُنشئ ملف `local.properties` تلقائياً.

---

## إعداد الذكاء الاصطناعي

من تبويب **الإعدادات**:

1. **المزوّد الأساسي**: اختر «Google Gemini» أو «OpenAI متوافق».
   - Gemini: أدخل مفتاح API من <https://aistudio.google.com/apikey> واسم الموديل (الافتراضي `gemini-2.5-flash`).
   - OpenRouter: Base URL `https://openrouter.ai/api/v1` + مفتاحك + موديل مجاني مثل `meta-llama/llama-3.3-70b-instruct:free` أو أي موديل يدعم JSON.
   - Cloudflare Workers AI: Base URL بالشكل `https://api.cloudflare.com/client/v4/accounts/<ACCOUNT_ID>/ai/v1` + مفتاح API + موديل مثل `@cf/meta/llama-3.1-8b-instruct`.
2. اضغط **«اختبار الاتصال»** وتأكد من ظهور «تم الاتصال بنجاح ✅».
3. (اختياري) فعّل **المزوّد الاحتياطي** وأدخل مزوّداً ثانياً. عند فشل الأساسي (429 / انتهاء الحصة / خطأ خادم / انقطاع) ينتقل التطبيق إليه تلقائياً.

ملاحظة: التطبيق لا يحتوي على أي مفتاح API، ولا يرسل مفاتيحك لأي جهة غير المزوّد الذي اخترته.

---

## الصلاحيات (خطوات التشغيل على الهاتف)

من تبويب **الصلاحيات** داخل التطبيق:

1. **خدمة إمكانية الوصول** (إلزامية): الإعدادات ← الإعدادات الإضافية ← إمكانية الوصول ← التطبيقات المثبتة ← «المساعد الصوتي» ← تشغيل.
2. **إذن الميكروفون**: اضغط زر «منح إذن الميكروفون» ثم «أثناء استخدام التطبيق».
3. **إيقاف تحسين البطارية**: اضغط الزر ثم «السماح».
4. **التشغيل التلقائي (MIUI)**: الإعدادات ← التطبيقات ← إدارة التطبيقات ← «المساعد الصوتي» ← التشغيل التلقائي ← تشغيل. (زر داخل التطبيق يحاول فتح الشاشة مباشرة على MIUI/HyperOS).

---

## الخصوصية والأمان

- كل شيء يعمل محلياً على الهاتف؛ لا يوجد خادم خاص بالمشروع.
- ما يُرسل إلى مزوّد الذكاء الاصطناعي: أمرك النصي، ونتائج الخطوات، وشجرة الشاشة الحالية (نصوص العناصر المرئية فقط).
- لا تُرسل أبداً: حقول كلمات المرور، محتوى تطبيقات البنوك والدفع، محتوى شاشة القفل.
- كل عملية حساسة تتطلب موافقتك الصريحة من بطاقة تأكيد عربية.
- مفاتيح API مشفّرة بمفتاح AES-256-GCM داخل Android Keystore، والاتصال بالمزوّدين عبر HTTPS فقط.

---

## بنية المشروع

```
app/src/main/java/com/malek/voiceagent/
├── App.kt, MainActivity.kt          نقطة الدخول + اتجاه RTL
├── core/                            النماذج، الإعدادات المشفّرة، السجل، AppGraph
├── ai/                              AiClient (Gemini + OpenAI متوافق) و AiRouter (التبديل التلقائي)
├── agent/                           AgentEngine، AgentProtocol، Safety، ScreenSnapshot، DeviceControls
├── service/AgentAccessibilityService.kt   قراءة الشجرة وتنفيذ العمليات
├── voice/SpeechController.kt        SpeechRecognizer + TextToSpeech
└── ui/                              شاشات Compose: المحادثة، السجل، الصلاحيات، الإعدادات
app/src/main/res/xml/accessibility_service_config.xml
.github/workflows/build.yml          بناء تلقائي + إصدار APK
```

---

## الترخيص

MIT License — انظر ملف [LICENSE](LICENSE).

**Made by Malek khallouf**
