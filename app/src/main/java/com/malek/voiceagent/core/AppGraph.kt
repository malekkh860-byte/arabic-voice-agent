package com.malek.voiceagent.core

import android.content.Context
import com.malek.voiceagent.agent.AgentEngine
import com.malek.voiceagent.ai.AiRouter
import com.malek.voiceagent.voice.SpeechController

/** Tiny manual dependency graph. Keeps the app free of DI libraries. */
object AppGraph {
    lateinit var appContext: Context
        private set

    /** True while the main screen is visible (used by the wake word service). */
    @Volatile
    var appVisible: Boolean = false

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

    fun init(context: Context) {
        appContext = context.applicationContext
    }
}
