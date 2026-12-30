package com.malek.voiceagent.voice

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.malek.voiceagent.MainActivity
import com.malek.voiceagent.R
import com.malek.voiceagent.core.AppGraph
import com.malek.voiceagent.core.Loc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Optional wake word listener ("hey Malek" / "هاي مالك" / "أهلاً مالك").
 *
 * It runs as a microphone foreground service while the app is NOT on screen.
 * The service owns its own SpeechRecognizer and alternates between English and
 * Arabic sessions, because Android 12 has no language switch. When the wake
 * phrase is heard it opens the assistant in listening mode, so the user sees
 * the microphone window and then says the command. While the app is on screen
 * the service releases the microphone, so the two recognizers never collide.
 *
 * Limits: Android does not let a normal app replace Google Assistant, so this
 * does not work on the lock screen and stops if the system kills the service.
 */
class WakeWordService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var listening = false
    private var sessionStartedAt = 0L
    private var lastWakeAt = 0L
    private var sessionId = 0
    private var useArabic = false

    private fun newListener(id: Int) = object : RecognitionListener {
        private fun stale() = id != sessionId

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onError(error: Int) {
            if (stale()) return
            listening = false
            // A busy or broken recognizer is recreated on the next tick.
            if (error == SpeechRecognizer.ERROR_CLIENT ||
                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                error == SpeechRecognizer.ERROR_AUDIO ||
                error == SpeechRecognizer.ERROR_SERVER
            ) {
                releaseMic()
            }
        }

        override fun onResults(results: Bundle?) {
            if (stale()) return
            listening = false
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull().orEmpty()
            checkWake(text)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (stale()) return
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull().orEmpty()
            checkWake(text)
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!active) return
            val now = System.currentTimeMillis()
            val hasMic = ContextCompat.checkSelfPermission(
                this@WakeWordService, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            // Do not touch the microphone while the app is on screen, while the
            // user is talking to it, or while the agent is busy.
            val blocked = !hasMic ||
                AppGraph.appVisible ||
                AppGraph.speech.isListening.value ||
                AppGraph.engine.busy.value
            if (blocked) {
                if (listening || recognizer != null) releaseMic()
            } else {
                if (listening && now - sessionStartedAt > SESSION_MAX_MS) releaseMic()
                if (!listening) startSession(now)
            }
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (!startAsForeground()) {
            stopSelf()
            return
        }
        active = true
        instance = this
        handler.post(tick)

        // A sensitive action needs the approval card in the app. When the app is
        // not visible, refuse it and say why instead of waiting forever.
        serviceScope.launch {
            AppGraph.engine.pendingApproval.collect { approval ->
                if (approval != null && !AppGraph.appVisible) {
                    AppGraph.speech.speak(Loc.t("هذه العملية تحتاج موافقتك. افتح التطبيق ثم أعد الطلب.", "This action needs your approval. Open the app and ask again."))
                    AppGraph.engine.reject()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onDestroy() {
        active = false
        handler.removeCallbacks(tick)
        releaseMic()
        if (instance === this) instance = null
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ------------------------------------------------------------ foreground

    private fun startAsForeground(): Boolean {
        return try {
            val nm = getSystemService(NotificationManager::class.java)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                nm?.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        Loc.t("كلمة التنبيه", "Wake word"),
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = Loc.t("إشعار دائم أثناء الاستماع لكلمة hey Malek أو أهلاً مالك", "Ongoing notification while listening for the wake word")
                        setShowBadge(false)
                    }
                )
            }
            val openApp = PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle(Loc.t("المساعد الصوتي يستمع لـ «hey Malek» أو «أهلاً مالك»", "Voice Assistant is listening for “hey Malek”"))
                .setContentText(Loc.t("قل «hey Malek» أو «أهلاً مالك» ثم أمرك. تظهر نافذة الميكروفون تلقائياً.", "Say “hey Malek” or “أهلاً مالك”, then your command. The mic window opens by itself."))
                .setContentIntent(openApp)
                .setOngoing(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
            true
        } catch (e: Exception) {
            false
        }
    }

    // ----------------------------------------------------------- recognition

    private fun startSession(now: Long) {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return
        val id = ++sessionId
        val sr = try {
            recognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also {
                recognizer = it
            }
        } catch (e: Exception) {
            return
        }
        try {
            sr.setRecognitionListener(newListener(id))
        } catch (e: Exception) {
            releaseMic()
            return
        }
        // Alternate between English and Arabic sessions so both "hey Malek"
        // and "هاي مالك / أهلاً مالك" are recognized on Android 12.
        useArabic = !useArabic
        val language = if (useArabic) WAKE_LANGUAGE_AR else WAKE_LANGUAGE_EN
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        try {
            sr.startListening(intent)
            listening = true
            sessionStartedAt = now
        } catch (e: Exception) {
            listening = false
        }
    }

    /** Cancels the session and destroys the recognizer to free the microphone. */
    private fun releaseMic() {
        listening = false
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

    private fun checkWake(raw: String) {
        if (!active || raw.isBlank()) return
        if (!matchesWake(raw)) return
        val now = System.currentTimeMillis()
        if (now - lastWakeAt < WAKE_COOLDOWN_MS) return
        lastWakeAt = now
        releaseMic()
        AppGraph.logStore.add("user", Loc.t("كلمة التنبيه: hey Malek", "Wake word: hey Malek"), true)
        // Show the mic window: bring the assistant to the front in listening mode.
        try {
            val open = Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_ASSIST
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            }
            startActivity(open)
        } catch (e: Exception) {
            val why = e.message ?: Loc.t("خطأ غير معروف", "unknown error")
            AppGraph.logStore.add("wake", Loc.t("تعذر فتح نافذة الميكروفون: $why", "Could not open the mic window: $why"), false)
        }
    }

    private fun matchesWake(text: String): Boolean {
        val clean = text.lowercase()
            .replace(ARABIC_DIACRITICS, "")
            .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ٱ', 'ا')
            .replace('ى', 'ي')
        val tokens = clean.split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
        for (i in 0 until tokens.size - 1) {
            if (tokens[i] in WAKE_GREETINGS && tokens[i + 1] in WAKE_NAMES) return true
        }
        // The recognizer may return the whole wake phrase as one word ("heymalek").
        val joined = tokens.joinToString("")
        return WAKE_GREETINGS.any { g -> WAKE_NAMES.any { n -> joined == g + n } }
    }

    companion object {
        const val CHANNEL_ID = "wake_word"
        private const val NOTIFICATION_ID = 1001
        private const val TICK_MS = 400L
        private const val SESSION_MAX_MS = 7_000L
        private const val WAKE_COOLDOWN_MS = 4_000L
        private const val WAKE_LANGUAGE_EN = "en-US"
        private const val WAKE_LANGUAGE_AR = "ar-SA"

        private val ARABIC_DIACRITICS = Regex("[\\u064B-\\u065F\\u0670\\u0640]")

        /** Greetings after removing hamza and diacritics. */
        private val WAKE_GREETINGS = setOf(
            "hey", "hi", "hay", "hello", "هي", "هاي", "هاى", "هيي", "هلا", "هالا",
            "هلو", "الو", "يا", "حي", "حيا", "حياك", "اهلا", "اهلن", "اهلين"
        )

        /** Names "Malek" and its Arabic spellings, after the same normalization. */
        private val WAKE_NAMES = setOf(
            "malek", "malik", "malekh", "malick", "mallik", "mallick", "melik",
            "mellik", "mallek", "malleck", "malak", "malekk", "malk",
            "مالك", "ماليك", "ملاك", "ملك"
        )

        @Volatile
        private var instance: WakeWordService? = null

        /**
         * Releases the microphone while the app screen itself is listening.
         * Runs on the main thread because both share the same process.
         */
        fun pauseForApp() {
            val svc = instance ?: return
            if (Looper.myLooper() == Looper.getMainLooper()) {
                svc.releaseMic()
            } else {
                svc.handler.post { svc.releaseMic() }
            }
        }

        /** Starts the listener. Does nothing without the microphone permission. */
        fun start(context: Context) {
            val granted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
            try {
                ContextCompat.startForegroundService(
                    context, Intent(context, WakeWordService::class.java)
                )
            } catch (e: Exception) {
                // Starting a foreground service can be blocked by the system.
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, WakeWordService::class.java))
            } catch (e: Exception) {
                // Ignore.
            }
        }
    }
}
