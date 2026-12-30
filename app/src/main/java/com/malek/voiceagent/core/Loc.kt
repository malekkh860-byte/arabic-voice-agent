package com.malek.voiceagent.core

import androidx.compose.runtime.staticCompositionLocalOf

/** Current app language: "ar" (default) or "en". */
object Loc {
    @Volatile
    var lang: String = "ar"

    val isEnglish: Boolean get() = lang == "en"

    /** Returns [ar] or [en] for the current language. */
    fun t(ar: String, en: String): String = if (lang == "en") en else ar
}

/** Compose language value, provided by MainScreen from the settings. */
val LocalAppLang = staticCompositionLocalOf { "ar" }
