package com.malek.voiceagent.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF0B0F14)
val SurfaceBg = Color(0xFF131A22)
val SurfaceHigh = Color(0xFF1B2430)
val Border = Color(0xFF253040)
val PrimaryGreen = Color(0xFF3DDC97)
val PrimaryDark = Color(0xFF04231A)
val GreenContainer = Color(0xFF143D2E)
val BubbleUser = Color(0xFF1D5C46)
val BubbleAgent = Color(0xFF18222E)
val TextMain = Color(0xFFE9EFF5)
val TextDim = Color(0xFF93A3B4)
val DangerRed = Color(0xFFFF6B6B)
val WarningYellow = Color(0xFFFFC857)
val WarningBg = Color(0xFF2A2213)
val DangerBg = Color(0xFF3A1E1E)
val DangerText = Color(0xFFFFC9C9)

private val AgentColors = darkColorScheme(
    primary = PrimaryGreen,
    onPrimary = PrimaryDark,
    primaryContainer = GreenContainer,
    onPrimaryContainer = Color(0xFFB9F5DC),
    secondary = Color(0xFF7FB5FF),
    onSecondary = Color(0xFF06203F),
    background = Bg,
    onBackground = TextMain,
    surface = SurfaceBg,
    onSurface = TextMain,
    surfaceVariant = SurfaceHigh,
    onSurfaceVariant = TextDim,
    outline = Border,
    error = DangerRed,
    onError = Color(0xFF2A0000)
)

@Composable
fun AgentTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = AgentColors, content = content)
}
