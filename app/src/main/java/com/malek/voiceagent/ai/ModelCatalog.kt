package com.malek.voiceagent.ai

import com.malek.voiceagent.core.Loc
import com.malek.voiceagent.core.ProviderKind

/** One model in the model list (bundled catalog or fetched live from the provider). */
data class ModelInfo(
    val id: String,
    val title: String,
    val note: String = ""
)

/** Curated model presets. Live lists can also be fetched from the provider. */
object ModelCatalog {
    val GEMINI: List<ModelInfo> get() = listOf(
        ModelInfo("gemini-2.5-flash", "Gemini 2.5 Flash", Loc.t("سريع ومتوازن — الافتراضي", "Fast and balanced — default")),
        ModelInfo("gemini-2.5-flash-lite", "Gemini 2.5 Flash Lite", Loc.t("الأسرع والأخف", "Fastest and lightest")),
        ModelInfo("gemini-2.5-pro", "Gemini 2.5 Pro", Loc.t("الأقوى في الاستدلال", "Strongest reasoning")),
        ModelInfo("gemini-flash-latest", "Gemini Flash — أحدث إصدار", Loc.t("يحوّلك تلقائياً إلى أحدث موديل Flash", "Moves automatically to the newest Flash model")),
        ModelInfo("gemini-flash-lite-latest", "Gemini Flash Lite — أحدث إصدار", Loc.t("أخف موديل Flash", "Lightest Flash model")),
        ModelInfo("gemini-2.0-flash", "Gemini 2.0 Flash", Loc.t("جيل سابق", "Older generation")),
        ModelInfo("gemini-2.0-flash-lite", "Gemini 2.0 Flash Lite", Loc.t("جيل سابق خفيف", "Older light generation"))
    )

    val OPENROUTER_FREE: List<ModelInfo> get() = listOf(
        ModelInfo("meta-llama/llama-3.3-70b-instruct:free", "OpenRouter: Llama 3.3 70B", Loc.t("مجاني", "Free")),
        ModelInfo("deepseek/deepseek-chat-v3-0324:free", "OpenRouter: DeepSeek V3", Loc.t("مجاني", "Free")),
        ModelInfo("google/gemini-2.0-flash-exp:free", "OpenRouter: Gemini 2.0 Flash Exp", Loc.t("مجاني", "Free")),
        ModelInfo("qwen/qwen-2.5-72b-instruct:free", "OpenRouter: Qwen 2.5 72B", Loc.t("مجاني", "Free")),
        ModelInfo("mistralai/mistral-small-3.2-24b-instruct:free", "OpenRouter: Mistral Small 3.2", Loc.t("مجاني", "Free")),
        ModelInfo("meta-llama/llama-4-scout:free", "OpenRouter: Llama 4 Scout", Loc.t("مجاني", "Free"))
    )

    /** Presets shown before the user fetches the live list from the provider. */
    fun presetsFor(kind: ProviderKind, baseUrl: String): List<ModelInfo> = when (kind) {
        ProviderKind.GEMINI -> GEMINI
        ProviderKind.OPENAI -> if (baseUrl.contains("openrouter", ignoreCase = true)) OPENROUTER_FREE else emptyList()
    }
}
