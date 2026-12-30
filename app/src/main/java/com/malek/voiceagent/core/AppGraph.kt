package com.malek.voiceagent.core

import android.content.Context
import com.malek.voiceagent.agent.AgentEngine
import com.malek.voiceagent.ai.AiRouter
import com.malek.voiceagent.voice.SpeechController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Tiny manual dependency graph. Keeps the app free of DI libraries. */
object AppGraph {
    lateinit var appContext: Context
        private set

    /** True while the main screen is visible (used by the wake word service). */
    @Volatile
    var appVisible: Boolean = false

    private val _assistRequestAt = MutableStateFlow(0L)

    /** Set when the app is opened as the default digital assistant (ACTION_ASSIST). */
    val assistRequestAt: StateFlow<Long> = _assistRequestAt

    val settingsStore: SettingsStore by lazy { SettingsStore(appContext) }
    val logStore: LogStore by lazy { LogStore(appContext) }
    val router: AiRouter by lazy {
        AiRouter(
            settingsProvider = { settingsStore.settings.value },
            onCooldown = { isPrimary, keyIndex, until ->
                settingsStore.markKeyCooldown(isPrimary, keyIndex, until)
            }
        )
    }
    val speech: SpeechController by lazy { SpeechController(appContext) }
    val engine: AgentEngine by lazy {
        AgentEngine(appContext, settingsStore, logStore, router) { text -> speech.speak(text) }
    }

    fun requestAssistListen() {
        _assistRequestAt.value = System.currentTimeMillis()
    }

    fun clearAssistRequest() {
        _assistRequestAt.value = 0L
    }

    fun init(context: Context) {
        appContext = context.applicationContext
    }
}
