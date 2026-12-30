package com.malek.voiceagent.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import com.malek.voiceagent.core.Loc
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Locale

/**
 * Voice input with the built-in Android SpeechRecognizer (Arabic + English)
 * and voice output with the built-in Android TextToSpeech (Arabic + English).
 * Replies are spoken in the language of the text. No cloud SDKs.
 */
class SpeechController(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsArabicSupported = false
    private var ttsEnglishSupported = false
    private var pendingSpeech: String? = null
    private var cancelledByUser = false
    private var stopRequested = false
    private var retried = false
    private var simpleIntent = false
    private var sessionId = 0
    private var retryRunnable: Runnable? = null

    val isListening = MutableStateFlow(false)
    val partialText = MutableStateFlow("")
    val speechError = MutableStateFlow<String?>(null)
    val ttsAvailable = MutableStateFlow(true)

    /** Called on the main thread with the final recognized text. */
    var onResult: ((String) -> Unit)? = null

    // ------------------------------------------------------------------ TTS

    fun initTts() {
        if (tts != null) return
        ttsReady = false
        var engineRef: TextToSpeech? = null
        engineRef = TextToSpeech(appContext) { status ->
            val engine = engineRef
            if (status == TextToSpeech.SUCCESS && engine != null) {
                ttsArabicSupported = isLanguageOk(engine, ARABIC_PRIMARY)
                ttsEnglishSupported = isLanguageOk(engine, ENGLISH)
                val supported = ttsArabicSupported || ttsEnglishSupported
                ttsAvailable.value = supported
                ttsReady = true
                val pending = pendingSpeech
                pendingSpeech = null
                if (pending != null && supported) speakNow(pending)
            } else {
                ttsAvailable.value = false
            }
        }
        tts = engineRef
    }

    fun speak(text: String) {
        if (text.isBlank()) return
        if (!ttsReady || tts == null) {
            pendingSpeech = text.take(400)
            return
        }
        if (!ttsArabicSupported && !ttsEnglishSupported) return
        speakNow(text)
    }

    private fun isLanguageOk(engine: TextToSpeech, locale: Locale): Boolean = try {
        val result = engine.isLanguageAvailable(locale)
        result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
    } catch (e: Exception) {
        false
    }

    private fun localeFor(text: String): Locale {
        val hasArabic = ARABIC_LETTERS.containsMatchIn(text)
        return when {
            hasArabic && ttsArabicSupported -> ARABIC_PRIMARY
            !hasArabic && ttsEnglishSupported -> ENGLISH
            ttsArabicSupported -> ARABIC_PRIMARY
            else -> ENGLISH
        }
    }

    private fun speakNow(text: String) {
        val engine = tts ?: return
        try {
            engine.language = localeFor(text)
            engine.setSpeechRate(0.95f)
            engine.setPitch(1.0f)
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "agent-${System.nanoTime()}")
        } catch (e: Exception) {
            // Speaking must never crash the agent.
        }
    }

    fun stopSpeaking() {
        try {
            tts?.stop()
        } catch (e: Exception) {
            // Ignore.
        }
    }

    // ----------------------------------------------------------- Recognition

    /**
     * One listener per session. [id] makes callbacks from an old, cancelled
     * recognizer harmless after a new session has started.
     */
    private fun newListener(id: Int) = object : RecognitionListener {
        private fun stale() = id != sessionId

        override fun onReadyForSpeech(params: Bundle?) {
            if (!stale()) speechError.value = null
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) = Unit

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() = Unit

        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onError(error: Int) {
            if (stale()) return
            isListening.value = false
            partialText.value = ""
            if (cancelledByUser) {
                cancelledByUser = false
                return
            }
            val languageIssue = error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
            if (languageIssue && !simpleIntent) {
                // Some recognizers (Android 12 / MIUI) reject the bilingual extras.
                simpleIntent = true
                retryAfter(400L)
                return
            }
            if (!retried && (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                    error == SpeechRecognizer.ERROR_CLIENT ||
                    error == SpeechRecognizer.ERROR_AUDIO ||
                    error == SpeechRecognizer.ERROR_SERVER)
            ) {
                // Usually another listener held the microphone (for example the
                // wake word service which just released it). Try once more with
                // a fresh recognizer instead of showing an error.
                retryAfter(700L)
                return
            }
            speechError.value = errorMessage(error)
        }

        override fun onResults(results: Bundle?) {
            if (stale()) return
            isListening.value = false
            partialText.value = ""
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull().orEmpty().trim()
            if (text.isNotEmpty()) {
                onResult?.invoke(text)
            } else if (!cancelledByUser) {
                speechError.value = Loc.t("لم أفهم الكلام، أعد المحاولة.", "I did not understand the speech. Try again.")
            }
            cancelledByUser = false
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (stale()) return
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull().orEmpty()
            if (text.isNotBlank()) partialText.value = text
        }
    }

    fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            speechError.value = Loc.t("خدمة التعرّف على الكلام غير متاحة على هذا الجهاز. ثبّت تطبيق Google من متجر Play.", "Speech recognition is not available on this device. Install the Google app from Play Store.")
            return
        }
        // Only one recognizer may use the microphone: pause the wake word
        // listener first, and stop any reply that is still being spoken.
        WakeWordService.pauseForApp()
        stopSpeaking()
        retryRunnable?.let { mainHandler.removeCallbacks(it) }
        retryRunnable = null
        stopRequested = false
        retried = false
        simpleIntent = false
        startSession()
    }

    private fun startSession() {
        speechError.value = null
        partialText.value = ""
        cancelledByUser = false
        releaseRecognizer()
        val id = ++sessionId
        // The app language picks the main recognition language. Both Arabic and
        // English stay allowed, so commands work in either language at any time.
        val primary = if (Loc.isEnglish) "en-US" else "ar-SA"
        val secondary = if (Loc.isEnglish) "ar-SA" else "en-US"
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, primary)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, primary)
            if (!simpleIntent) {
                // Ask the recognizer to switch between Arabic and English in one
                // session. Recognizers that do not support it ignore or reject
                // these extras; the rejection path retries without them.
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, true)
                putStringArrayListExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES,
                    arrayListOf(primary, secondary)
                )
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                putStringArrayListExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,
                    arrayListOf(primary, secondary)
                )
            }
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        val sr = try {
            SpeechRecognizer.createSpeechRecognizer(appContext).also {
                it.setRecognitionListener(newListener(id))
                recognizer = it
            }
        } catch (e: Exception) {
            val why = e.message ?: Loc.t("خطأ غير معروف", "unknown error")
            speechError.value = Loc.t("تعذر تشغيل الميكروفون: $why", "Could not start the microphone: $why")
            return
        }
        try {
            sr.startListening(intent)
            isListening.value = true
        } catch (e: Exception) {
            isListening.value = false
            releaseRecognizer()
            val why = e.message ?: Loc.t("خطأ غير معروف", "unknown error")
            speechError.value = Loc.t("تعذر بدء الاستماع: $why", "Could not start listening: $why")
        }
    }

    private fun retryAfter(delayMs: Long) {
        retried = true
        releaseRecognizer()
        val r = Runnable { if (!stopRequested) startSession() }
        retryRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun releaseRecognizer() {
        sessionId++
        val old = recognizer
        recognizer = null
        try {
            old?.cancel()
        } catch (e: Exception) {
            // Ignore.
        }
        try {
            old?.destroy()
        } catch (e: Exception) {
            // Ignore.
        }
    }

    /** Stops listening without showing an error message. */
    fun stopListening() {
        stopRequested = true
        retryRunnable?.let { mainHandler.removeCallbacks(it) }
        retryRunnable = null
        if (isListening.value) cancelledByUser = true
        releaseRecognizer()
        isListening.value = false
        partialText.value = ""
    }

    private fun errorMessage(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO ->
            Loc.t("مشكلة في الميكروفون. تحقق من عدم استخدامه من تطبيق آخر.", "Microphone problem. Check that no other app is using it.")
        SpeechRecognizer.ERROR_CLIENT -> Loc.t("توقف الاستماع. اضغط على الميكروفون مرة أخرى.", "Listening stopped. Tap the microphone again.")
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
            Loc.t("إذن الميكروفون مطلوب. امنحه من تبويب «الصلاحيات».", "Microphone permission is required. Grant it from the Permissions tab.")
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            Loc.t("خدمة التعرّف على الكلام تحتاج اتصالاً بالإنترنت.", "Speech recognition needs an internet connection.")
        SpeechRecognizer.ERROR_NO_MATCH -> Loc.t("لم أفهم الكلام، أعد المحاولة.", "I did not understand the speech. Try again.")
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> Loc.t("المستمع مشغول، انتظر لحظة ثم أعد المحاولة.", "The listener is busy. Wait a moment and try again.")
        SpeechRecognizer.ERROR_SERVER -> Loc.t("خطأ في خدمة التعرّف على الكلام. أعد المحاولة.", "Speech recognition service error. Try again.")
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Loc.t("لم أسمع أي كلام. اضغط على الميكروفون وتحدّث.", "I did not hear any speech. Tap the microphone and talk.")
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ->
            Loc.t("لغة التعرّف على الكلام (العربية أو الإنجليزية) غير مدعومة على هذا الجهاز.", "Speech recognition language (Arabic or English) is not supported on this device.")
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
            Loc.t("خدمة التعرّف على الكلام غير متاحة. ثبّت تطبيق Google من متجر Play.", "Speech recognition is not available. Install the Google app from Play Store.")
        else -> Loc.t("تعذر التعرّف على الكلام (رمز $error).", "Speech recognition failed (code $error).")
    }

    companion object {
        private val ARABIC_PRIMARY: Locale = Locale("ar", "SA")
        private val ENGLISH: Locale = Locale.US
        private val ARABIC_LETTERS = Regex("[\\u0600-\\u06FF]")
    }
}
