package com.malek.voiceagent.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class ProviderKind {
    GEMINI, OPENAI;

    fun label(): String = when (this) {
        GEMINI -> "Google Gemini"
        OPENAI -> Loc.t("OpenAI متوافق", "OpenAI compatible")
    }
}

/** One API key. [exhaustedUntil] is the time (ms) when the key becomes usable again. */
data class ApiKeyEntry(
    val key: String = "",
    val exhaustedUntil: Long = 0L
) {
    fun isCoolingDown(now: Long = System.currentTimeMillis()): Boolean = exhaustedUntil > now

    fun masked(): String = when {
        key.length <= 8 -> "••••••"
        else -> key.take(4) + "…" + key.takeLast(4)
    }
}

data class ProviderConfig(
    val kind: ProviderKind = ProviderKind.GEMINI,
    val keys: List<ApiKeyEntry> = emptyList(),
    val baseUrl: String = "",
    val model: String = ""
) {
    fun activeKeys(): List<ApiKeyEntry> = keys.filter { it.key.isNotBlank() }

    fun isConfigured(): Boolean = when (kind) {
        ProviderKind.GEMINI -> activeKeys().isNotEmpty() && model.isNotBlank()
        ProviderKind.OPENAI -> activeKeys().isNotEmpty() && baseUrl.isNotBlank() && model.isNotBlank()
    }

    fun displayName(): String = when (kind) {
        ProviderKind.GEMINI -> "Gemini (${model.ifBlank { Loc.t("بدون موديل", "no model") }})"
        ProviderKind.OPENAI -> "OpenAI (${model.ifBlank { Loc.t("بدون موديل", "no model") }})"
    }
}

data class AppSettings(
    val primary: ProviderConfig = ProviderConfig(
        ProviderKind.GEMINI,
        keys = emptyList(),
        model = SettingsStore.DEFAULT_GEMINI_MODEL
    ),
    val secondary: ProviderConfig = ProviderConfig(ProviderKind.OPENAI, keys = emptyList()),
    val secondaryEnabled: Boolean = false,
    val speakReplies: Boolean = true,
    val ttsMuted: Boolean = false,
    val wakeWordEnabled: Boolean = false,
    /** "ar" (default) or "en". */
    val language: String = "ar"
)

/**
 * Stores the settings in SharedPreferences. API keys (and their cooldown
 * times) are encrypted with [SecurePrefs] (Android Keystore) before saving.
 */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("voice_agent_settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings

    private fun load(): AppSettings {
        val primaryKind = enumOrDefault(prefs.getString(K_PRIMARY_KIND, null), ProviderKind.GEMINI)
        val secondaryKind = enumOrDefault(prefs.getString(K_SECONDARY_KIND, null), ProviderKind.OPENAI)
        return AppSettings(
            primary = ProviderConfig(
                kind = primaryKind,
                keys = loadKeys(K_PRIMARY_KEYS, K_PRIMARY_KEY_LEGACY),
                baseUrl = prefs.getString(K_PRIMARY_URL, "").orEmpty()
                    .ifBlank { if (primaryKind == ProviderKind.OPENAI) DEFAULT_OPENAI_BASE_URL else "" },
                model = prefs.getString(K_PRIMARY_MODEL, "").orEmpty()
                    .ifBlank { if (primaryKind == ProviderKind.GEMINI) DEFAULT_GEMINI_MODEL else "" }
            ),
            secondary = ProviderConfig(
                kind = secondaryKind,
                keys = loadKeys(K_SECONDARY_KEYS, K_SECONDARY_KEY_LEGACY),
                baseUrl = prefs.getString(K_SECONDARY_URL, "").orEmpty()
                    .ifBlank { if (secondaryKind == ProviderKind.OPENAI) DEFAULT_OPENAI_BASE_URL else "" },
                model = prefs.getString(K_SECONDARY_MODEL, "").orEmpty()
            ),
            secondaryEnabled = prefs.getBoolean(K_SECONDARY_ENABLED, false),
            speakReplies = prefs.getBoolean(K_SPEAK_REPLIES, true),
            ttsMuted = prefs.getBoolean(K_TTS_MUTED, false),
            wakeWordEnabled = prefs.getBoolean(K_WAKE_WORD, false),
            language = prefs.getString(K_LANGUAGE, "ar").orEmpty().let { if (it == "en") "en" else "ar" }
        ).also { Loc.lang = it.language }
    }

    private fun loadKeys(keysPref: String, legacyKeyPref: String): List<ApiKeyEntry> {
        val encrypted = prefs.getString(keysPref, "").orEmpty()
        if (encrypted.isNotBlank()) {
            val json = SecurePrefs.decrypt(encrypted)
            val parsed = parseKeys(json)
            if (parsed != null) return parsed
        }
        // Migrate the old single-key format if it exists.
        val legacy = SecurePrefs.decrypt(prefs.getString(legacyKeyPref, "").orEmpty())
        return if (legacy.isNotBlank()) listOf(ApiKeyEntry(key = legacy)) else emptyList()
    }

    private fun parseKeys(json: String): List<ApiKeyEntry>? {
        if (json.isBlank()) return null
        return try {
            val array = JSONArray(json)
            val list = ArrayList<ApiKeyEntry>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val key = o.optString("k")
                if (key.isNotBlank()) list.add(ApiKeyEntry(key = key, exhaustedUntil = o.optLong("u", 0L)))
            }
            list
        } catch (e: Exception) {
            null
        }
    }

    private fun encodeKeys(keys: List<ApiKeyEntry>): String {
        val array = JSONArray()
        keys.forEach { entry ->
            if (entry.key.isNotBlank()) {
                array.put(JSONObject().put("k", entry.key).put("u", entry.exhaustedUntil))
            }
        }
        return array.toString()
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        Loc.lang = next.language
        prefs.edit()
            .putString(K_PRIMARY_KIND, next.primary.kind.name)
            .putString(K_PRIMARY_KEYS, SecurePrefs.encrypt(encodeKeys(next.primary.keys)))
            .putString(K_PRIMARY_URL, next.primary.baseUrl)
            .putString(K_PRIMARY_MODEL, next.primary.model)
            .putString(K_SECONDARY_KIND, next.secondary.kind.name)
            .putString(K_SECONDARY_KEYS, SecurePrefs.encrypt(encodeKeys(next.secondary.keys)))
            .putString(K_SECONDARY_URL, next.secondary.baseUrl)
            .putString(K_SECONDARY_MODEL, next.secondary.model)
            .putBoolean(K_SECONDARY_ENABLED, next.secondaryEnabled)
            .putBoolean(K_SPEAK_REPLIES, next.speakReplies)
            .putBoolean(K_TTS_MUTED, next.ttsMuted)
            .putBoolean(K_WAKE_WORD, next.wakeWordEnabled)
            .putString(K_LANGUAGE, next.language)
            .remove(K_PRIMARY_KEY_LEGACY)
            .remove(K_SECONDARY_KEY_LEGACY)
            .apply()
    }

    /** Marks one key as temporarily out of quota (or invalid) until [until]. */
    fun markKeyCooldown(isPrimary: Boolean, keyIndex: Int, until: Long) {
        update { settings ->
            fun apply(cfg: ProviderConfig): ProviderConfig {
                if (keyIndex !in cfg.keys.indices) return cfg
                return cfg.copy(
                    keys = cfg.keys.mapIndexed { index, entry ->
                        if (index == keyIndex) entry.copy(exhaustedUntil = until) else entry
                    }
                )
            }
            if (isPrimary) settings.copy(primary = apply(settings.primary))
            else settings.copy(secondary = apply(settings.secondary))
        }
    }

    private fun enumOrDefault(name: String?, default: ProviderKind): ProviderKind =
        runCatching { ProviderKind.valueOf(name.orEmpty()) }.getOrDefault(default)

    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"
        const val DEFAULT_OPENAI_BASE_URL = "https://openrouter.ai/api/v1"

        private const val K_PRIMARY_KIND = "primary_kind"
        private const val K_PRIMARY_KEYS = "primary_keys_v2"
        private const val K_PRIMARY_KEY_LEGACY = "primary_key"
        private const val K_PRIMARY_URL = "primary_base_url"
        private const val K_PRIMARY_MODEL = "primary_model"
        private const val K_SECONDARY_KIND = "secondary_kind"
        private const val K_SECONDARY_KEYS = "secondary_keys_v2"
        private const val K_SECONDARY_KEY_LEGACY = "secondary_key"
        private const val K_SECONDARY_URL = "secondary_base_url"
        private const val K_SECONDARY_MODEL = "secondary_model"
        private const val K_SECONDARY_ENABLED = "secondary_enabled"
        private const val K_SPEAK_REPLIES = "speak_replies"
        private const val K_TTS_MUTED = "tts_muted"
        private const val K_WAKE_WORD = "wake_word_enabled"
        private const val K_LANGUAGE = "app_language"
    }
}
