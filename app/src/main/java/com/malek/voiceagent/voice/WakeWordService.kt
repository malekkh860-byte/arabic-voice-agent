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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Optional wake word listener ("hey Malek").
 *
 * It runs as a microphone foreground service while the app is NOT on screen.
 * The service owns its own SpeechRecognizer, listens in a loop, and when the
 * wake phrase is heard it starts the normal voice command flow with the
 * shared [SpeechController] and [com.malek.voiceagent.agent.AgentEngine].
 * Everything runs in the background (no screen jump). Sensitive actions are
 * refused with a spoken message; the user opens the app to approve them.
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

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onError(error: Int) {
            listening = false
        }

        override fun onResults(results: Bundle?) {
            listening = false
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull().orEmpty()
            checkWake(text)
        }

        override fun onPartialResults(partialResults: Bundle?) {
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
                if (listening) cancelSession()
            } else {
                if (listening && now - sessionStartedAt > SESSION_MAX_MS) cancelSession()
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
        handler.post(tick)

        // A sensitive action needs the approval card in the app. When the app is
        // not visible, refuse it and say why instead of waiting forever.
        serviceScope.launch {
            AppGraph.engine.pendingApproval.collect { approval ->
                if (approval != null && !AppGraph.appVisible) {
                    AppGraph.speech.speak("هذه العملية تحتاج موافقتك. افتح التطبيق ثم أعد الطلب.")
                    AppGraph.engine.reject()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onDestroy() {
        active = false
        handler.removeCallbacks(tick)
        cancelSession()
        try {
            recognizer?.destroy()
        } catch (e: Exception) {
            // Ignore release errors.
        }
        recognizer = null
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
                        "كلمة التنبيه",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "إشعار دائم أثناء الاستماع لكلمة hey Malek"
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
                .setContentTitle("المساعد الصوتي يستمع لـ «hey Malek»")
                .setContentText("قل «hey Malek» ثم أمرك. اضغط للعودة إلى التطبيق.")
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
        val sr = try {
            recognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also {
                it.setRecognitionListener(listener)
                recognizer = it
            }
        } catch (e: Exception) {
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, WAKE_LANGUAGE)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, WAKE_LANGUAGE)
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

    private fun cancelSession() {
        listening = false
        try {
            recognizer?.cancel()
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
        cancelSession()
        AppGraph.logStore.add("user", "كلمة التنبيه: hey Malek", true)
        AppGraph.speech.onResult = { text -> AppGraph.engine.send(text) }
        AppGraph.speech.startListening()
    }

    private fun matchesWake(text: String): Boolean {
        val tokens = text.lowercase()
            .split(Regex("[^\\p{L}]+"))
            .filter { it.isNotEmpty() }
        for (i in 0 until tokens.size - 1) {
            if (tokens[i] in WAKE_GREETINGS && tokens[i + 1] in WAKE_NAMES) return true
        }
        return false
    }

    companion object {
        const val CHANNEL_ID = "wake_word"
        private const val NOTIFICATION_ID = 1001
        private const val TICK_MS = 400L
        private const val SESSION_MAX_MS = 9_000L
        private const val WAKE_COOLDOWN_MS = 4_000L
        private const val WAKE_LANGUAGE = "en-US"

        private val WAKE_GREETINGS = setOf("hey", "hi", "hay", "هي", "هاي", "يا", "هلا")
        private val WAKE_NAMES = setOf(
            "malek", "malik", "malekh", "malick", "mallik", "mallick",
            "melik", "mellik", "mallek", "مالك", "ماليك"
        )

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
