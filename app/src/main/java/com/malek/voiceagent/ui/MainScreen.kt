package com.malek.voiceagent.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.malek.voiceagent.R
import com.malek.voiceagent.core.AppGraph
import com.malek.voiceagent.core.LocalAppLang
import com.malek.voiceagent.service.AgentAccessibilityService
import com.malek.voiceagent.ui.theme.Bg
import com.malek.voiceagent.ui.theme.GreenContainer
import com.malek.voiceagent.ui.theme.PrimaryGreen
import com.malek.voiceagent.ui.theme.SurfaceBg
import com.malek.voiceagent.ui.theme.TextDim

@Composable
fun MainScreen() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val engine = remember { AppGraph.engine }
    val speech = remember { AppGraph.speech }
    val settingsStore = remember { AppGraph.settingsStore }
    val settings by settingsStore.settings.collectAsStateWithLifecycle()
    val connected by AgentAccessibilityService.connected.collectAsStateWithLifecycle()
    var showCamera by rememberSaveable { mutableStateOf(false) }
    val assistRequestAt by AppGraph.assistRequestAt.collectAsStateWithLifecycle()
    var chatAssistAt by remember { mutableStateOf(0L) }

    LaunchedEffect(assistRequestAt) {
        if (assistRequestAt > 0L) {
            showCamera = false
            tab = 0
            chatAssistAt = assistRequestAt
            AppGraph.clearAssistRequest()
        }
    }

    val english = settings.language == "en"
    CompositionLocalProvider(
        LocalAppLang provides settings.language,
        LocalLayoutDirection provides if (english) LayoutDirection.Ltr else LayoutDirection.Rtl
    ) {
    if (showCamera) {
        LiveCameraScreen(engine = engine, onClose = { showCamera = false })
        return@CompositionLocalProvider
    }

    Scaffold(
        containerColor = Bg,
        bottomBar = {
            Column(Modifier.imePadding()) {
                NavigationBar(
                    containerColor = SurfaceBg,
                    tonalElevation = 0.dp,
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    modifier = Modifier.navigationBarsPadding()
                ) {
                    val itemColors = NavigationBarItemDefaults.colors(
                        selectedIconColor = PrimaryGreen,
                        selectedTextColor = PrimaryGreen,
                        indicatorColor = GreenContainer,
                        unselectedIconColor = TextDim,
                        unselectedTextColor = TextDim
                    )
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        icon = {
                            Icon(
                                painter = painterResource(R.drawable.ic_mic),
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                        },
                        label = { Text(tr("المحادثة", "Chat")) },
                        colors = itemColors
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
                        label = { Text(tr("السجل", "Logs")) },
                        colors = itemColors
                    )
                    NavigationBarItem(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        icon = { Icon(Icons.Default.Lock, contentDescription = null) },
                        label = { Text(tr("الصلاحيات", "Permissions")) },
                        colors = itemColors
                    )
                    NavigationBarItem(
                        selected = tab == 3,
                        onClick = { tab = 3 },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text(tr("الإعدادات", "Settings")) },
                        colors = itemColors
                    )
                }
            }
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (tab) {
                0 -> ChatScreen(
                    engine = engine,
                    speech = speech,
                    serviceConnected = connected,
                    settings = settings,
                    assistAt = chatAssistAt,
                    onOpenGuide = { tab = 2 },
                    onOpenCamera = { showCamera = true },
                    onToggleMute = {
                        val nextMuted = !settings.ttsMuted
                        settingsStore.update { it.copy(ttsMuted = nextMuted) }
                        if (nextMuted) speech.stopSpeaking()
                    }
                )
                1 -> LogsScreen(logStore = AppGraph.logStore)
                2 -> GuideScreen()
                else -> SettingsScreen(settingsStore = settingsStore, router = AppGraph.router)
            }
        }
    }
    }
}
