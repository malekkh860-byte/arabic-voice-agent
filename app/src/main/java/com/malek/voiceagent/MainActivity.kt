package com.malek.voiceagent

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.malek.voiceagent.core.AppGraph
import com.malek.voiceagent.ui.MainScreen
import com.malek.voiceagent.ui.theme.AgentTheme
import com.malek.voiceagent.voice.WakeWordService

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        AppGraph.init(applicationContext)
        AppGraph.speech.initTts()
        if (savedInstanceState == null) handleAssistIntent(intent)
        // Restart the wake word listener if the user enabled it earlier.
        if (AppGraph.settingsStore.settings.value.wakeWordEnabled) {
            WakeWordService.start(this)
        }
        setContent {
            // The whole app is Arabic, so the layout direction is always RTL.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                AgentTheme {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        MainScreen()
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAssistIntent(intent)
    }

    /** Opened as the default digital assistant: jump to chat and start listening. */
    private fun handleAssistIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_ASSIST) {
            AppGraph.requestAssistListen()
        }
    }

    override fun onResume() {
        super.onResume()
        AppGraph.appVisible = true
        // Free the microphone from the wake word listener for the in-app mic.
        WakeWordService.pauseForApp()
    }

    override fun onPause() {
        AppGraph.appVisible = false
        super.onPause()
    }
}
