package com.malek.voiceagent.ai

import com.malek.voiceagent.core.AppSettings
import com.malek.voiceagent.core.ProviderConfig
import com.malek.voiceagent.core.ProviderKind
import kotlinx.coroutines.CancellationException

data class AiReply(
    val text: String,
    val usedFallback: Boolean,
    val providerName: String,
    val keyLabel: String
)

/**
 * Uses all configured API keys in order:
 *  1. keys of the primary provider that are not in cooldown,
 *  2. keys of the secondary provider (if enabled),
 *  3. if every key is in cooldown, the key that recovers first is tried anyway.
 *
 * When a key runs out of quota (429) or is rejected (401/403), it is put in a
 * cooldown through [onCooldown] and the next key/provider is used immediately.
 */
class AiRouter(
    private val settingsProvider: () -> AppSettings,
    private val onCooldown: (isPrimary: Boolean, keyIndex: Int, until: Long) -> Unit
) {
    private data class Candidate(
        val config: ProviderConfig,
        val key: String,
        val keyIndex: Int,
        val isPrimary: Boolean
    )

    suspend fun generate(request: AiRequest): AiReply {
        val settings = settingsProvider()
        val now = System.currentTimeMillis()

        val candidates = ArrayList<Candidate>()
        collectUsable(candidates, settings.primary, isPrimary = true, now = now)
        if (settings.secondaryEnabled) {
            collectUsable(candidates, settings.secondary, isPrimary = false, now = now)
        }

        if (candidates.isEmpty()) {
            // Either nothing is configured, or every key is cooling down.
            val allCooling = ArrayList<Candidate>()
            collectAll(allCooling, settings.primary, isPrimary = true)
            if (settings.secondaryEnabled) collectAll(allCooling, settings.secondary, isPrimary = false)
            if (allCooling.isEmpty()) throw AiException(0, missingConfigMessage(settings))
            // Try the key that recovers first: the quota may already be back.
            allCooling.sortedBy { it.config.keys.getOrNull(it.keyIndex)?.exhaustedUntil ?: Long.MAX_VALUE }
                .take(1)
                .forEach { candidates.add(it) }
        }

        val attempts = ArrayList<String>()
        var lastError: AiException? = null

        for (candidate in candidates) {
            try {
                val text = AiClient.generate(candidate.config, request, candidate.key)
                return AiReply(
                    text = text,
                    usedFallback = !candidate.isPrimary,
                    providerName = candidate.config.displayName(),
                    keyLabel = mask(candidate.key)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiException) {
                lastError = e
                attempts.add("${candidate.config.model} [${mask(candidate.key)}]: ${e.message}")
                when {
                    e.rateLimited -> {
                        onCooldown(candidate.isPrimary, candidate.keyIndex, System.currentTimeMillis() + COOLDOWN_RATE_MS)
                    }
                    e.code == 401 || e.code == 403 || e.message.contains("مفتاح API") -> {
                        onCooldown(candidate.isPrimary, candidate.keyIndex, System.currentTimeMillis() + COOLDOWN_AUTH_MS)
                    }
                }
            }
        }

        if (candidates.size == 1 && lastError != null) throw lastError
        val summary = attempts.take(3).joinToString(" | ").take(320)
        val message = if (lastError?.rateLimited == true && attempts.size > 1) {
            "انتهت حصة جميع المفاتيح المجرّبة. أضف مفتاحاً جديداً أو حاول لاحقاً. التفاصيل: $summary"
        } else {
            "فشلت جميع المحاولات (${attempts.size}): $summary"
        }
        throw AiException(lastError?.code ?: 0, message, lastError?.rateLimited == true)
    }

    /**
     * Tests one provider configuration (all its keys, usable keys first).
     * Marks exhausted/rejected keys in cooldown, like [generate] does.
     */
    suspend fun test(config: ProviderConfig, isPrimary: Boolean): String {
        val model = config.model.ifBlank { return "اختر اسم الموديل أولاً ❌" }
        if (config.kind == ProviderKind.OPENAI && config.baseUrl.isBlank()) {
            return "أضف عنوان Base URL أولاً ❌"
        }
        val entries = config.keys.withIndex().filter { it.value.key.isNotBlank() }
        if (entries.isEmpty()) return "أضف مفتاح API أولاً ❌"

        val now = System.currentTimeMillis()
        val ordered = entries.sortedBy { it.value.exhaustedUntil }
        val request = AiRequest(
            system = "أنت مساعد لاختبار الاتصال. أجب بجملة قصيرة جداً.",
            user = "قل: تم الاتصال",
            maxTokens = 1024,
            jsonMode = false
        )
        val errors = ArrayList<String>()
        for ((index, entry) in ordered) {
            try {
                val reply = AiClient.generate(config, request, entry.key)
                val wasCooling = entry.exhaustedUntil > now
                val keyNote = "المفتاح رقم ${index + 1} (${entry.masked()})" +
                    if (wasCooling) " — عادت الحصة" else ""
                return "متصل مع النموذج: $model ✅ (${config.kind.label} — $keyNote) — الرد: " +
                    reply.replace(Regex("\\s+"), " ").take(40)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiException) {
                if (e.rateLimited) {
                    onCooldown(isPrimary, index, System.currentTimeMillis() + COOLDOWN_RATE_MS)
                } else if (e.code == 401 || e.code == 403 || e.message.contains("مفتاح API")) {
                    onCooldown(isPrimary, index, System.currentTimeMillis() + COOLDOWN_AUTH_MS)
                }
                errors.add("المفتاح رقم ${index + 1}: ${e.message}")
            }
        }
        return "فشل الاتصال مع النموذج: $model ❌ — " + errors.take(2).joinToString(" | ").take(300)
    }

    /** Fetches the live model list of one provider using its first usable key. */
    suspend fun fetchModels(config: ProviderConfig): List<ModelInfo> {
        val keys = config.activeKeys()
        if (keys.isEmpty()) return emptyList()
        if (config.kind == ProviderKind.OPENAI && config.baseUrl.isBlank()) return emptyList()
        val now = System.currentTimeMillis()
        val entry = keys.firstOrNull { !it.isCoolingDown(now) } ?: keys.first()
        return try {
            AiClient.listModels(config, entry.key).take(200)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun collectUsable(
        out: MutableList<Candidate>,
        config: ProviderConfig,
        isPrimary: Boolean,
        now: Long
    ) {
        if (!config.isConfigured()) return
        config.keys.forEachIndexed { index, entry ->
            if (entry.key.isNotBlank() && !entry.isCoolingDown(now)) {
                out.add(Candidate(config, entry.key, index, isPrimary))
            }
        }
    }

    private fun collectAll(out: MutableList<Candidate>, config: ProviderConfig, isPrimary: Boolean) {
        if (!config.isConfigured()) return
        config.keys.forEachIndexed { index, entry ->
            if (entry.key.isNotBlank()) out.add(Candidate(config, entry.key, index, isPrimary))
        }
    }

    private fun missingConfigMessage(settings: AppSettings): String {
        val primary = settings.primary
        return when {
            primary.activeKeys().isEmpty() -> "أضف مفتاح API للمزوّد الأساسي من الإعدادات أولاً."
            primary.kind == ProviderKind.OPENAI && primary.baseUrl.isBlank() ->
                "أضف عنوان Base URL للمزوّد الأساسي من الإعدادات."
            else -> "أكمل إعدادات المزوّد الأساسي (اسم الموديل) من الإعدادات."
        }
    }

    companion object {
        /** Quota/rate-limit cooldown: 5 minutes. */
        const val COOLDOWN_RATE_MS = 5 * 60 * 1000L
        /** Invalid/rejected key cooldown: 60 minutes. */
        const val COOLDOWN_AUTH_MS = 60 * 60 * 1000L

        fun mask(key: String): String = when {
            key.length <= 8 -> "••••"
            else -> key.take(4) + "…" + key.takeLast(4)
        }
    }
}
