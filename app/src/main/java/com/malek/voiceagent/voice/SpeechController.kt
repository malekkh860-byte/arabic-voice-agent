package com.malek.voiceagent.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Locale

/**
 * Voice input with the built-in Android SpeechRecognizer (Arabic) and voice
 * output with the built-in Android TextToSpeech (Arabic). No cloud SDKs.
 */
class SpeechController(context: Context) {
    private val appContext = context.applicationContext

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsArabicSupported: Boolean? = null
    private var pendingSpeech: String? = null
    private var cancelledByUser = false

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
                val result = try {
                    engine.setLanguage(ARABIC_PRIMARY)
                } catch (e: Exception) {
                    TextToSpeech.LANG_NOT_SUPPORTED
                }
                val supported = result != TextToSpeech.LANG_MISSING_DATA &&
                    result != TextToSpeech.LANG_NOT_SUPPORTED
                ttsArabicSupported = supported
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
        if (ttsArabicSupported == false) return
        speakNow(text)
    }

    private fun speakNow(text: String) {
        val engine = tts ?: return
        try {
            engine.language = ARABIC_PRIMARY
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

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            speechError.value = null
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) = Unit

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            isListening.value = false
            partialText.value = ""
            if (cancelledByUser) {
                cancelledByUser = false
                return
            }
            speechError.value = errorMessage(error)
        }

        override fun onResults(results: Bundle?) {
            isListening.value = false
            partialText.value = ""
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull().orEmpty().trim()
            if (text.isNotEmpty()) {
                onResult?.invoke(text)
            } else if (!cancelledByUser) {
                speechError.value = "لم أفهم الكلام، أعد المحاولة."
            }
            cancelledByUser = false
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull().orEmpty()
            if (text.isNotBlank()) partialText.value = text
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            speechError.value = "خدمة التعرّف على الكلام غير متاحة على هذا الجهاز. ثبّت تطبيق Google من متجر Play."
            return
        }
        speechError.value = null
        partialText.value = ""
        cancelledByUser = false
        val sr = try {
            recognizer ?: SpeechRecognizer.createSpeechRecognizer(appContext).also {
                it.setRecognitionListener(recognitionListener)
                recognizer = it
            }
        } catch (e: Exception) {
            speechError.value = "تعذر تشغيل الميكروفون: ${e.message ?: "خطأ غير معروف"}"
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-SA")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try {
            sr.startListening(intent)
            isListening.value = true
        } catch (e: Exception) {
            isListening.value = false
            speechError.value = "تعذر بدء الاستماع: ${e.message ?: "خطأ غير معروف"}"
        }
    }

    /** Stops listening without showing an error message. */
    fun stopListening() {
        if (isListening.value) cancelledByUser = true
        try {
            recognizer?.cancel()
        } catch (e: Exception) {
            // Ignore.
        }
        isListening.value = false
        partialText.value = ""
    }

    private fun errorMessage(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO ->
            "مشكلة في الميكروفون. تحقق من عدم استخدامه من تطبيق آخر."
        SpeechRecognizer.ERROR_CLIENT -> "توقف الاستماع."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
            "إذن الميكروفون مطلوب. امنحه من تبويب «الصلاحيات»."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "خدمة التعرّف على الكلام تحتاج اتصالاً بالإنترنت."
        SpeechRecognizer.ERROR_NO_MATCH -> "لم أفهم الكلام، أعد المحاولة."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "المستمع مشغول، انتظر لحظة ثم أعد المحاولة."
        SpeechRecognizer.ERROR_SERVER -> "خطأ في خدمة التعرّف على الكلام. أعد المحاولة."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "لم أسمع أي كلام. اضغط على الميكروفون وتحدّث."
        12 -> "اللغة العربية غير مدعومة في خدمة التعرّف على الكلام على هذا الجهاز."
        13 -> "خدمة التعرّف على الكلام غير متاحة. ثبّت تطبيق Google من متجر Play."
        else -> "تعذر التعرّف على الكلام (رمز $error)."
    }

    companion object {
        private val ARABIC_PRIMARY: Locale = Locale("ar", "SA")
    }
}
