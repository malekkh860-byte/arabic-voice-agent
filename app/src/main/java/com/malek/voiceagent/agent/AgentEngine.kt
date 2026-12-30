package com.malek.voiceagent.agent

import android.content.Context
import com.malek.voiceagent.ai.AiException
import com.malek.voiceagent.ai.AiReply
import com.malek.voiceagent.ai.AiRequest
import com.malek.voiceagent.ai.AiRouter
import com.malek.voiceagent.ai.ImagePart
import com.malek.voiceagent.core.ChatMessage
import com.malek.voiceagent.core.Loc
import com.malek.voiceagent.core.LogStore
import com.malek.voiceagent.core.PendingApproval
import com.malek.voiceagent.core.SettingsStore
import com.malek.voiceagent.service.AgentAccessibilityService
import com.malek.voiceagent.util.ImageUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The agent loop: read the screen, ask the AI for the next action, check the
 * safety rules, re-check the screen, execute, and repeat until the task is done.
 * It also runs single-shot vision requests (image, live camera, screen vision).
 */
class AgentEngine(
    private val context: Context,
    private val settingsStore: SettingsStore,
    private val logStore: LogStore,
    private val router: AiRouter,
    private val speaker: (String) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _pendingApproval = MutableStateFlow<PendingApproval?>(null)
    val pendingApproval: StateFlow<PendingApproval?> = _pendingApproval

    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status

    private var runJob: Job? = null
    private var approvalDeferred: CompletableDeferred<Boolean>? = null
    private var nextMessageId = 1L

    /** A structured reason to stop a vision request without a stack trace. */
    private class StopVision(override val message: String) : Exception(message)

    // -------------------------------------------------------------- tasks

    /** Starts a new agent task from typed or spoken text. [image] is optional (first step only). */
    fun send(text: String, image: ImagePart? = null) {
        if (_busy.value) return
        val command = text.trim().ifBlank {
            if (image != null) Loc.t("حلّل هذه الصورة من فضلك.", "Please analyze this image.") else return
        }
        addMessage(
            ChatMessage(
                id = nextMessageId++,
                fromUser = true,
                text = (if (image != null) "🖼️ " else "") + command
            )
        )
        logStore.add("user", command.take(80), true)
        _busy.value = true
        runJob = scope.launch {
            try {
                runAgent(command, image)
            } catch (e: CancellationException) {
                say(Loc.t("تم الإيقاف.", "Stopped."))
            } catch (e: AiException) {
                logStore.add("ai", Loc.t("فشل الطلب: ${e.message}", "Request failed: ${e.message}"), false)
                errorReply(e.message ?: Loc.t("فشل الاتصال بمحرك الذكاء الاصطناعي.", "Could not connect to the AI engine."))
            } catch (e: Exception) {
                val detail = e.message ?: e.javaClass.simpleName
                logStore.add("ai", Loc.t("خطأ غير متوقع: $detail", "Unexpected error: $detail"), false)
                errorReply(Loc.t("حدث خطأ غير متوقع: $detail", "An unexpected error occurred: $detail"))
            } finally {
                _busy.value = false
                _pendingApproval.value = null
                approvalDeferred = null
                _status.value = ""
                runJob = null
            }
        }
    }

    /** Stops the running task and cancels any waiting approval. */
    fun stop() {
        approvalDeferred?.complete(false)
        runJob?.cancel()
    }

    fun approve() {
        approvalDeferred?.complete(true)
    }

    fun reject() {
        approvalDeferred?.complete(false)
    }

    // ------------------------------------------------------------- vision

    /** Looks at one image (camera frame or attached picture) and answers the question by voice. */
    fun analyzeImage(image: ImagePart, question: String, label: String) {
        val q = question.trim().ifBlank { defaultVisionQuestion() }
        launchOneShot("📷 $label: $q") {
            _status.value = Loc.t("جارٍ تحليل الصورة...", "Analyzing the image…")
            val reply = router.generate(
                AiRequest(
                    system = VISION_PROMPT,
                    user = q,
                    images = listOf(image),
                    maxTokens = 1500,
                    jsonMode = false
                )
            )
            logAiUsage(reply)
            logStore.add("vision", "$label: ${q.take(60)}", true)
            reply.text
        }
    }

    /** Looks at the current screen (screenshot + element tree) and answers the question by voice. */
    fun describeScreen(question: String) {
        if (_busy.value) return
        val service = AgentAccessibilityService.instance
        if (service == null || !AgentAccessibilityService.connected.value) {
            errorReply(Loc.t("خدمة إمكانية الوصول غير مفعّلة. افتح تبويب «الصلاحيات» وفعّل الخدمة أولاً.", "Accessibility service is off. Open the Permissions tab and turn the service on first."))
            return
        }
        val q = question.trim().ifBlank { Loc.t("صف لي ما تراه على الشاشة الآن.", "Describe what you see on the screen now.") }
        launchOneShot(Loc.t("🖥️ رؤية الشاشة: $q", "🖥️ Screen vision: $q")) {
            _status.value = Loc.t("جارٍ قراءة الشاشة...", "Reading the screen…")
            val snapshot = service.capture()
            if (snapshot.blocked) {
                logStore.add("safety", Loc.t("رفض قراءة شاشة محمية (${snapshot.blockedReason})", "Refused to read a protected screen (${snapshot.blockedReason})"), false)
                throw StopVision(Loc.t("الشاشة الحالية محمية (${snapshot.blockedReason})، لذلك لن أقرأها. أكملها يدوياً من فضلك.", "The current screen is protected (${snapshot.blockedReason}), so I will not read it. Please complete it by hand."))
            }
            if (snapshot.isKeyboard) {
                throw StopVision(Loc.t("لوحة المفاتيح مفتوحة وتغطي الشاشة. أغلقها ثم أعد المحاولة.", "The keyboard is open and covers the screen. Close it and try again."))
            }
            _status.value = Loc.t("جارٍ التقاط صورة الشاشة...", "Taking a screenshot…")
            val shot = service.captureScreenshotBitmap()
            _status.value = Loc.t("جارٍ تحليل الشاشة...", "Analyzing the screen…")
            val reply = if (shot != null) {
                val part = ImageUtils.toImagePart(shot, maxDim = 960, quality = 65)
                router.generate(
                    AiRequest(
                        system = SCREEN_VISION_PROMPT,
                        user = "$q\n\n" + Loc.t("شجرة عناصر الشاشة (للمساعدة):", "Screen element tree (for help):") + "\n${snapshot.summary}",
                        images = listOf(part),
                        maxTokens = 1500,
                        jsonMode = false
                    )
                )
            } else {
                router.generate(
                    AiRequest(
                        system = SCREEN_TEXT_PROMPT,
                        user = "$q\n\n${snapshot.summary}",
                        maxTokens = 1500,
                        jsonMode = false
                    )
                )
            }
            logAiUsage(reply)
            logStore.add("vision", Loc.t("رؤية الشاشة: ${q.take(60)}", "Screen vision: ${q.take(60)}"), true)
            reply.text
        }
    }

    /** Runs a single AI request that answers with plain text (no actions). */
    private fun launchOneShot(userLabel: String, work: suspend () -> String) {
        if (_busy.value) return
        addMessage(ChatMessage(id = nextMessageId++, fromUser = true, text = userLabel))
        _busy.value = true
        runJob = scope.launch {
            try {
                val answer = work()
                say(answer)
            } catch (e: CancellationException) {
                say(Loc.t("تم الإيقاف.", "Stopped."))
            } catch (e: StopVision) {
                errorReply(e.message)
            } catch (e: AiException) {
                logStore.add("vision", Loc.t("فشل: ${e.message}", "Failed: ${e.message}"), false)
                errorReply(e.message ?: Loc.t("فشل الاتصال بمحرك الذكاء الاصطناعي.", "Could not connect to the AI engine."))
            } catch (e: Exception) {
                val detail = e.message ?: e.javaClass.simpleName
                logStore.add("vision", Loc.t("خطأ: $detail", "Error: $detail"), false)
                errorReply(Loc.t("حدث خطأ غير متوقع: $detail", "An unexpected error occurred: $detail"))
            } finally {
                _busy.value = false
                _status.value = ""
                runJob = null
            }
        }
    }

    private fun logAiUsage(reply: AiReply) {
        if (reply.usedFallback) {
            logStore.add("ai", Loc.t("تم التحويل إلى المزوّد الاحتياطي: ${reply.providerName} (${reply.keyLabel})", "Switched to the backup provider: ${reply.providerName} (${reply.keyLabel})"), true)
        }
    }

    // -------------------------------------------------------- helpers

    private fun addMessage(message: ChatMessage) {
        _messages.value = _messages.value + message
    }

    private fun say(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        addMessage(ChatMessage(id = nextMessageId++, fromUser = false, text = clean))
        val settings = settingsStore.settings.value
        if (settings.speakReplies && !settings.ttsMuted) speaker(clean)
    }

    private fun errorReply(text: String) {
        addMessage(ChatMessage(id = nextMessageId++, fromUser = false, text = text, isError = true))
    }

    // ------------------------------------------------------ agent loop

    private suspend fun runAgent(command: String, image: ImagePart?) {
        val service = AgentAccessibilityService.instance
        if (service == null || !AgentAccessibilityService.connected.value) {
            errorReply(Loc.t("خدمة إمكانية الوصول غير مفعّلة. افتح تبويب «الصلاحيات» وفعّل الخدمة أولاً.", "Accessibility service is off. Open the Permissions tab and turn the service on first."))
            return
        }
        val steps = ArrayList<String>()

        for (step in 1..MAX_STEPS) {
            _status.value = if (step == 1) Loc.t("جارٍ قراءة الشاشة...", "Reading the screen…")
            else Loc.t("جارٍ قراءة الشاشة... (خطوة $step)", "Reading the screen… (step $step)")
            delay(if (step == 1) 150L else SETTLE_DELAY_MS)
            val snapshot = service.capture()

            val userMessage = buildUserMessage(command, steps, snapshot.summary)
            _status.value = Loc.t("جارٍ التفكير... (خطوة $step)", "Thinking… (step $step)")
            val reply = router.generate(
                AiRequest(
                    system = SYSTEM_PROMPT,
                    user = userMessage,
                    images = if (step == 1 && image != null) listOf(image) else emptyList(),
                    maxTokens = 4096,
                    jsonMode = true
                )
            )
            logAiUsage(reply)

            val decision = AgentProtocol.parse(reply.text)
            if (decision == null) {
                logStore.add("ai", Loc.t("رد غير صالح من النموذج: ${reply.text.take(80)}", "Invalid reply from the model: ${reply.text.take(80)}"), false)
                errorReply(Loc.t("لم أفهم استجابة النموذج. حاول مرة أخرى.", "I did not understand the model reply. Try again."))
                return
            }
            if (decision.say.isNotBlank()) say(decision.say)

            val action = decision.action
            if (action == null || decision.done) return

            // Safety layer: allow, ask the user, or block.
            val safety = Safety.evaluate(action, snapshot)
            when (safety.verdict) {
                SafetyVerdict.BLOCK -> {
                    logStore.add("safety", "${action.describe()} — ${safety.title}", false)
                    addStep(steps, "${action.describe()} ← ${Loc.t("مرفوض تلقائياً", "auto-blocked")}: ${safety.details}")
                    continue
                }
                SafetyVerdict.CONFIRM -> {
                    val approved = askApproval(safety, action)
                    logStore.add(
                        "safety",
                        "${action.describe()} — " + if (approved) Loc.t("وافق المستخدم", "user approved") else Loc.t("رفض المستخدم", "user rejected"),
                        approved
                    )
                    if (!approved) {
                        say(Loc.t("تم الإلغاء.", "Cancelled."))
                        return
                    }
                }
                SafetyVerdict.ALLOW -> Unit
            }

            // Re-check the live screen only for actions that work on screen elements.
            // open_app, toggle_setting, press_back and press_home do not depend on the
            // screen tree, and changes in our own chat screen (new bubbles, status text)
            // must never cancel the task.
            val needsScreen = action.type == "tap" || action.type == "type_text" ||
                action.type == "scroll"
            if (needsScreen) {
                val fresh = service.capture()
                val ownScreen = snapshot.packageName == context.packageName &&
                    fresh.packageName == context.packageName
                val changed = fresh.blocked || fresh.isKeyboard ||
                    fresh.fingerprint != snapshot.fingerprint
                if (changed && !ownScreen) {
                    logStore.add("guard", Loc.t("تغيّرت الشاشة قبل التنفيذ — إيقاف", "Screen changed before the action — stopped"), false)
                    say(Loc.t("تغيّرت الشاشة قبل التنفيذ، لذلك أوقفت العملية.", "The screen changed before the action, so I stopped it."))
                    return
                }
            }

            val result = service.execute(action)
            logStore.add(action.type, "${action.describe()} ← ${result.message}", result.ok)
            addStep(
                steps,
                "${action.describe()} ← ${if (result.ok) Loc.t("نجحت", "ok") else Loc.t("فشلت", "failed")}: ${result.message}"
            )
        }
        say(Loc.t("لم أتمكن من إكمال المهمة خلال $MAX_STEPS خطوات. جرّب طلباً أبسط أو أوضح.", "I could not finish the task in $MAX_STEPS steps. Try a simpler or clearer request."))
    }

    private fun addStep(steps: MutableList<String>, line: String) {
        steps.add(line.take(240))
        while (steps.size > MAX_LOGGED_STEPS) steps.removeAt(0)
    }

    private suspend fun askApproval(decision: SafetyDecision, action: Action): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        approvalDeferred = deferred
        _pendingApproval.value = PendingApproval(
            title = decision.title,
            details = decision.details,
            actionLabel = action.describe()
        )
        _status.value = Loc.t("بانتظار موافقتك...", "Waiting for your approval…")
        return try {
            deferred.await()
        } finally {
            _pendingApproval.value = null
            approvalDeferred = null
        }
    }

    private fun buildUserMessage(command: String, steps: List<String>, screenSummary: String): String {
        return buildString {
            appendLine(Loc.t("طلب المستخدم: $command", "User request: $command"))
            if (steps.isNotEmpty()) {
                appendLine()
                appendLine(Loc.t("سجل الخطوات السابقة:", "Previous steps:"))
                steps.forEach { appendLine("- $it") }
            }
            appendLine()
            appendLine(Loc.t("الشاشة الحالية:", "Current screen:"))
            append(screenSummary)
        }
    }

    companion object {
        private const val MAX_STEPS = 8
        private const val MAX_LOGGED_STEPS = 10
        private const val SETTLE_DELAY_MS = 500L

        fun defaultVisionQuestion(): String =
            Loc.t("صف ما تراه أمام الكاميرا باختصار.", "Briefly describe what you see in the camera.")

        const val VISION_PROMPT =
            "أنت مساعد بصري ذكي داخل تطبيق مساعد صوتي عربي/إنجليزي. انظر إلى الصورة المرفقة وأجب بنفس لغة " +
                "سؤال المستخدم (العربية أو الإنجليزية) بأسلوب بسيط " +
                "في جمل قصيرة وواضحة (2 إلى 4 جمل). صف المهم فقط، واذكر الأسماء والنصوص المكتوبة إن وُجدت. " +
                "إذا سأل المستخدم عن شيء غير ظاهر في الصورة فقل ذلك بصراحة. الرد سيُنطق صوتياً، لذلك لا تستخدم " +
                "رموز إيموجي ولا تنسيق markdown ولا قوائم طويلة."

        const val SCREEN_VISION_PROMPT =
            "أنت مساعد بصري ذكي داخل تطبيق مساعد صوتي عربي/إنجليزي. أمامك صورة لشاشة هاتف المستخدم مع شجرة عناصرها. " +
                "أجب عن سؤال المستخدم بنفس لغته (العربية أو الإنجليزية) في جمل قصيرة (2 إلى 4 جمل) بناءً على الصورة. " +
                "اذكر التطبيق الظاهر والعناصر المهمة، واقرأ النصوص المطلوبة. لا تقترح عمليات على شاشات حساسة. " +
                "الرد سيُنطق صوتياً، لذلك لا تستخدم رموز إيموجي ولا markdown."

        const val SCREEN_TEXT_PROMPT =
            "أنت مساعد صوتي عربي/إنجليزي. لا تتوفر صورة للشاشة (نظام أندرويد 10)، لذلك لديك شجرة عناصر الشاشة النصية فقط. " +
                "أجب عن سؤال المستخدم بنفس لغته (العربية أو الإنجليزية) في جمل قصيرة (2 إلى 4 جمل) بناءً على هذه العناصر. " +
                "لا تستخدم رموز إيموجي ولا markdown."

        val SYSTEM_PROMPT = """
أنت «المساعد الصوتي»، وكيل ذكي يتحكم بهاتف أندرويد نيابة عن المستخدم عبر خدمة إمكانية الوصول.

قواعد صارمة:
1. أجب دائماً بكائن JSON واحد فقط، بدون أي نص إضافي وبدون علامات markdown، بهذا الشكل:
{"say":"<جملة قصيرة بنفس لغة المستخدم تُنطق صوتياً>","action":<كائن العملية أو null>,"done":<true أو false>}
2. العمليات المسموحة (action):
- {"type":"tap","elementId":<رقم>} : النقر على عنصر من الشجرة.
- {"type":"type_text","elementId":<رقم>,"text":"<النص>"} : كتابة نص في حقل إدخال.
- {"type":"scroll","direction":"up"|"down"|"left"|"right"} : تمرير الشاشة.
- {"type":"open_app","packageName":"<اسم الحزمة>"} : فتح تطبيق.
- {"type":"press_back"} : زر الرجوع.
- {"type":"press_home"} : الشاشة الرئيسية.
- {"type":"toggle_setting","name":"wifi"|"bluetooth"|"flashlight"|"airplane"|"location"|"dnd"} : تبديل إعداد.
3. استخدم فقط أرقام العناصر الموجودة في شجرة الشاشة الحالية. لا تخترع أرقاماً أبداً. إذا لم تجد العنصر المطلوب، مرّر الشاشة أو اضغط رجوع أو افتح التطبيق من جديد.
4. بعد كل عملية ستحصل على نتيجة العملية وشجرة شاشة جديدة. تابع خطوة بخطوة حتى إتمام طلب المستخدم، ثم أعد action=null و done=true مع جملة تأكيد قصيرة.
5. اكتب say بنفس لغة رسالة المستخدم: عربية بسيطة أو إنجليزية بسيطة، قصيرة جداً (أقل من 15 كلمة)، بدون رموز إيموجي. لا تكرر نفس الجملة في خطوتين متتاليتين. المستخدم قد يتحدث بالعربية أو الإنجليزية، فافهم الاثنتين وأجب بلغته.
6. إذا كان الطلب غير واضح أو مستحيلاً، اشرح ذلك بجملة قصيرة مع action=null و done=true.
7. إذا رُفضت عملية (مرفوض تلقائياً) فلا تعد المحاولة، وغيّر الخطة أو اعتذر بجملة قصيرة.
8. إذا رفض المستخدم عملية حساسة فلا تعد المحاولة، وقل «تم الإلغاء» فقط (أو "Cancelled" إذا كان المستخدم يتحدث الإنجليزية).
9. لا تطلب من المستخدم كتابة كلمات مرور أو بيانات بنكية. إذا ظهرت شاشة قفل أو شاشة محمية، قل له أن يكملها يدوياً، ويمكنك استخدام press_back للخروج منها.
10. عند كتابة الرسائل، اكتب النص المطلوب مباشرة في text ثم اضغط زر الإرسال في خطوة منفصلة. لا تضف رموز إيموجي إلا إذا طلب المستخدم ذلك صراحة.
11. في type_text اكتب النص المطلوب فقط دون أي شرح إضافي.
12. إذا أُرفقت صورة مع الطلب (تظهر في الرسالة الأولى فقط)، استخدمها لفهم الطلب. إذا كان الطلب مجرد سؤال عن الصورة أو وصفها، أجب في say وأعد action=null و done=true دون أي عملية على الهاتف.

أسماء حزم شائعة: واتساب com.whatsapp، كروم com.android.chrome، يوتيوب com.google.android.youtube، الإعدادات com.android.settings، فيسبوك com.facebook.katana، إنستغرام com.instagram.android، خرائط com.google.android.apps.maps، الهاتف com.google.android.dialer أو com.android.dialer، جيميل com.google.android.gm، الصور com.google.android.apps.photos، التقويم com.google.android.calendar، تلغرام org.telegram.messenger، الرسائل com.google.android.apps.messaging أو com.android.mms، الكاميرا com.android.camera أو com.google.android.GoogleCamera، يوتيوب ميوزك com.google.android.apps.youtube.music، سبوتيفاي com.spotify.music.

مثال على الرد:
{"say":"سأفتح واتساب الآن.","action":{"type":"open_app","packageName":"com.whatsapp"},"done":false}
مثال على الرد النهائي:
{"say":"تم إرسال الرسالة إلى أحمد.","action":null,"done":true}
""".trim()
    }
}
