package com.malek.voiceagent.ai

import com.malek.voiceagent.core.ProviderKind

/** One model in the model list (bundled catalog or fetched live from the provider). */
data class ModelInfo(
    val id: String,
    val title: String,
    val note: String = ""
)

/** Curated model presets. Live lists can also be fetched from the provider. */
object ModelCatalog {
    val GEMINI: List<ModelInfo> = listOf(
        ModelInfo("gemini-2.5-flash", "Gemini 2.5 Flash", "سريع ومتوازن — الافتراضي"),
        ModelInfo("gemini-2.5-flash-lite", "Gemini 2.5 Flash Lite", "الأسرع والأخف"),
        ModelInfo("gemini-2.5-pro", "Gemini 2.5 Pro", "الأقوى في الاستدلال"),
        ModelInfo("gemini-flash-latest", "Gemini Flash — أحدث إصدار", "يحوّلك تلقائياً إلى أحدث موديل Flash"),
        ModelInfo("gemini-flash-lite-latest", "Gemini Flash Lite — أحدث إصدار", "أخف موديل Flash"),
        ModelInfo("gemini-2.0-flash", "Gemini 2.0 Flash", "جيل سابق"),
        ModelInfo("gemini-2.0-flash-lite", "Gemini 2.0 Flash Lite", "جيل سابق خفيف")
    )

    val OPENROUTER_FREE: List<ModelInfo> = listOf(
        ModelInfo("meta-llama/llama-3.3-70b-instruct:free", "OpenRouter: Llama 3.3 70B", "مجاني"),
        ModelInfo("deepseek/deepseek-chat-v3-0324:free", "OpenRouter: DeepSeek V3", "مجاني"),
        ModelInfo("google/gemini-2.0-flash-exp:free", "OpenRouter: Gemini 2.0 Flash Exp", "مجاني"),
        ModelInfo("qwen/qwen-2.5-72b-instruct:free", "OpenRouter: Qwen 2.5 72B", "مجاني"),
        ModelInfo("mistralai/mistral-small-3.2-24b-instruct:free", "OpenRouter: Mistral Small 3.2", "مجاني"),
        ModelInfo("meta-llama/llama-4-scout:free", "OpenRouter: Llama 4 Scout", "مجاني")
    )

    /** Presets shown before the user fetches the live list from the provider. */
    fun presetsFor(kind: ProviderKind, baseUrl: String): List<ModelInfo> = when (kind) {
        ProviderKind.GEMINI -> GEMINI
        ProviderKind.OPENAI -> if (baseUrl.contains("openrouter", ignoreCase = true)) OPENROUTER_FREE else emptyList()
    }
}
