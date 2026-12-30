package com.malek.voiceagent.ai

import com.malek.voiceagent.core.Loc
import com.malek.voiceagent.core.ProviderConfig
import com.malek.voiceagent.core.ProviderKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * One failed AI request. [code] is the HTTP status, or 0 for network/config errors.
 * [rateLimited] is true for quota and rate-limit errors (HTTP 429, 503, RESOURCE_EXHAUSTED...).
 */
class AiException(
    val code: Int,
    override val message: String,
    val rateLimited: Boolean = false
) : Exception(message)

/** A small base64 image sent together with the user text (vision). */
data class ImagePart(
    val base64: String,
    val mimeType: String = "image/jpeg"
)

data class AiRequest(
    val system: String,
    val user: String,
    val images: List<ImagePart> = emptyList(),
    val maxTokens: Int = 4096,
    val jsonMode: Boolean = true
)

/**
 * Minimal HTTP client for Google Gemini and any OpenAI-compatible endpoint.
 * It uses HttpURLConnection and org.json only, so the APK stays small.
 */
object AiClient {
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 60_000
    private const val GEMINI_BASE = "https://generativelanguage.googleapis.com/v1beta/models/"
    private const val GEMINI_LIST_URL = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200"

    /**
     * Sends one request with one API key. The caller (AiRouter) picks the key
     * and handles rotation between keys and providers.
     */
    suspend fun generate(config: ProviderConfig, request: AiRequest, apiKey: String): String =
        withContext(Dispatchers.IO) {
            validate(config, apiKey)
            when (config.kind) {
                ProviderKind.GEMINI -> callGemini(config, request, apiKey.trim())
                ProviderKind.OPENAI -> callOpenAi(config, request, apiKey.trim())
            }
        }

    /** Lists the models offered by the provider account. */
    suspend fun listModels(config: ProviderConfig, apiKey: String): List<ModelInfo> =
        withContext(Dispatchers.IO) {
            when (config.kind) {
                ProviderKind.GEMINI -> listGeminiModels(apiKey.trim())
                ProviderKind.OPENAI -> listOpenAiModels(config, apiKey.trim())
            }
        }

    private fun validate(config: ProviderConfig, apiKey: String) {
        if (apiKey.isBlank()) throw AiException(0, Loc.t("مفتاح API غير مُدخل.", "API key is missing."))
        if (config.model.isBlank()) throw AiException(0, Loc.t("اسم الموديل غير مُدخل.", "Model name is missing."))
        if (config.kind == ProviderKind.OPENAI && config.baseUrl.isBlank()) {
            throw AiException(0, Loc.t("عنوان Base URL غير مُدخل.", "Base URL is missing."))
        }
    }

    // ------------------------------------------------------------- Gemini

    private fun callGemini(config: ProviderConfig, request: AiRequest, apiKey: String): String {
        val model = config.model.trim().removePrefix("models/")
        val url = "$GEMINI_BASE$model:generateContent"
        val parts = JSONArray()
        request.images.forEach { image ->
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject().put("mime_type", image.mimeType).put("data", image.base64)
                )
            )
        }
        parts.put(JSONObject().put("text", request.user))

        val generationConfig = JSONObject().apply {
            put("temperature", 0.2)
            put("maxOutputTokens", request.maxTokens)
            if (request.jsonMode) put("responseMimeType", "application/json")
        }
        val body = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", request.system)))
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put("role", "user").put("parts", parts)
                )
            )
            put("generationConfig", generationConfig)
        }
        val res = postJson(url, mapOf("x-goog-api-key" to apiKey), body.toString())
        if (res.code !in 200..299) throw httpError(res)

        val root = parseJson(res.body)
            ?: throw AiException(res.code, Loc.t("استجابة غير صالحة من Gemini (ليست JSON).", "Invalid response from Gemini (not JSON)."))
        root.optJSONObject("error")?.let {
            throw AiException(res.code, Loc.t("خطأ من Gemini: ${it.optString("message").take(200)}", "Gemini error: ${it.optString("message").take(200)}"))
        }

        val candidates = root.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            val block = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            throw AiException(
                res.code,
                if (block.isNotBlank()) Loc.t("رفض Gemini الطلب ($block).", "Gemini refused the request ($block).")
                else Loc.t("لم يُرجع Gemini أي رد.", "Gemini returned no reply.")
            )
        }
        val candidate = candidates.getJSONObject(0)
        val outParts = candidate.optJSONObject("content")?.optJSONArray("parts")
        val text = StringBuilder()
        if (outParts != null) {
            for (i in 0 until outParts.length()) {
                val part = outParts.optJSONObject(i) ?: continue
                if (part.optBoolean("thought", false)) continue // Skip thinking parts of 2.5 models.
                text.append(part.optString("text", ""))
            }
        }
        val out = text.toString().trim()
        if (out.isEmpty()) {
            val finish = candidate.optString("finishReason", "")
            val why = when (finish) {
                "MAX_TOKENS" -> Loc.t("انتهى حد طول الرد قبل اكتماله (MAX_TOKENS).", "The reply hit the length limit before it was complete (MAX_TOKENS).")
                "SAFETY", "PROHIBITED_CONTENT" -> Loc.t("رفض Gemini هذا الطلب لأسباب تتعلق بالسلامة.", "Gemini refused this request for safety reasons.")
                else -> Loc.t("رد Gemini فارغ.", "Gemini returned an empty reply.")
            }
            throw AiException(res.code, why)
        }
        return out
    }

    private fun listGeminiModels(apiKey: String): List<ModelInfo> {
        val res = getJson(GEMINI_LIST_URL, mapOf("x-goog-api-key" to apiKey))
        if (res.code !in 200..299) throw httpError(res)
        val root = parseJson(res.body) ?: return emptyList()
        val array = root.optJSONArray("models") ?: return emptyList()
        val out = ArrayList<ModelInfo>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.optString("name").removePrefix("models/")
            if (id.isBlank() || !id.startsWith("gemini")) continue
            val methods = o.optJSONArray("supportedGenerationMethods")
            val canGenerate = methods == null ||
                (0 until methods.length()).any { methods.optString(it) == "generateContent" }
            if (!canGenerate) continue
            out.add(ModelInfo(id = id, title = o.optString("displayName").ifBlank { id }, note = "Gemini"))
        }
        return out.sortedBy { it.id }
    }

    // -------------------------------------------------- OpenAI-compatible

    private fun callOpenAi(config: ProviderConfig, request: AiRequest, apiKey: String): String {
        val base = config.baseUrl.trim().trimEnd('/')
        val url = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        // Only "model" and "messages" are sent: newest reasoning models reject
        // "temperature" and "max_tokens", so leaving them out keeps compatibility.
        val content: Any = if (request.images.isEmpty()) {
            request.user
        } else {
            JSONArray().apply {
                put(JSONObject().put("type", "text").put("text", request.user))
                request.images.forEach { image ->
                    put(
                        JSONObject().put("type", "image_url").put(
                            "image_url",
                            JSONObject().put("url", "data:${image.mimeType};base64,${image.base64}")
                        )
                    )
                }
            }
        }
        val body = JSONObject().apply {
            put("model", config.model.trim())
            put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", request.system))
                    .put(JSONObject().put("role", "user").put("content", content))
            )
        }
        val res = postJson(url, mapOf("Authorization" to "Bearer $apiKey"), body.toString())
        if (res.code !in 200..299) throw httpError(res)

        val root = parseJson(res.body)
            ?: throw AiException(res.code, Loc.t("استجابة غير صالحة من المزوّد (ليست JSON).", "Invalid response from the provider (not JSON)."))
        root.optJSONObject("error")?.let {
            throw AiException(res.code, Loc.t("خطأ من المزوّد: ${it.optString("message").take(200)}", "Provider error: ${it.optString("message").take(200)}"))
        }
        val choices = root.optJSONArray("choices")
        val contentText = choices?.optJSONObject(0)?.optJSONObject("message")
            ?.optString("content", "").orEmpty().trim()
        if (contentText.isEmpty()) {
            val finish = choices?.optJSONObject(0)?.optString("finish_reason", "").orEmpty()
            throw AiException(
                res.code,
                Loc.t(
                    "رد فارغ من المزوّد${if (finish.isNotBlank()) " ($finish)" else ""}",
                    "Empty reply from the provider${if (finish.isNotBlank()) " ($finish)" else ""}"
                )
            )
        }
        return contentText
    }

    private fun listOpenAiModels(config: ProviderConfig, apiKey: String): List<ModelInfo> {
        val base = config.baseUrl.trim().trimEnd('/').removeSuffix("/chat/completions")
        val res = getJson("$base/models", mapOf("Authorization" to "Bearer $apiKey"))
        if (res.code !in 200..299) throw httpError(res)
        val root = parseJson(res.body) ?: return emptyList()
        val array = root.optJSONArray("data") ?: root.optJSONArray("models") ?: return emptyList()
        val out = ArrayList<ModelInfo>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.optString("id").ifBlank { o.optString("name") }
            if (id.isBlank()) continue
            out.add(ModelInfo(id = id, title = o.optString("name").ifBlank { id }, note = ""))
        }
        return out
    }

    // --------------------------------------------------------------- HTTP

    private data class HttpResult(val code: Int, val body: String)

    private fun postJson(url: String, headers: Map<String, String>, body: String): HttpResult {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                instanceFollowRedirects = false
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                headers.forEach { (key, value) -> setRequestProperty(key, value) }
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            return readResponse(conn)
        } catch (e: IOException) {
            throw AiException(
                0,
                Loc.t(
                    "تعذر الاتصال بالخادم. تحقق من الإنترنت ومن صحة العنوان (${e.javaClass.simpleName}).",
                    "Could not connect to the server. Check the internet and the address (${e.javaClass.simpleName})."
                )
            )
        } catch (e: SecurityException) {
            throw AiException(0, Loc.t("عنوان الخادم غير آمن أو غير مسموح.", "The server address is not secure or not allowed."))
        } finally {
            conn?.disconnect()
        }
    }

    private fun getJson(url: String, headers: Map<String, String>): HttpResult {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
                headers.forEach { (key, value) -> setRequestProperty(key, value) }
            }
            return readResponse(conn)
        } catch (e: IOException) {
            throw AiException(
                0,
                Loc.t(
                    "تعذر الاتصال بالخادم. تحقق من الإنترنت ومن صحة العنوان (${e.javaClass.simpleName}).",
                    "Could not connect to the server. Check the internet and the address (${e.javaClass.simpleName})."
                )
            )
        } finally {
            conn?.disconnect()
        }
    }

    private fun readResponse(conn: HttpURLConnection): HttpResult {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        return HttpResult(code, text)
    }

    private fun parseJson(text: String): JSONObject? = try {
        JSONObject(text.trim().removePrefix("\uFEFF"))
    } catch (e: Exception) {
        null
    }

    private fun httpError(res: HttpResult): AiException {
        val body = res.body
        val lower = body.lowercase()
        val parsed = parseJson(body)
        val detail = (parsed?.optJSONObject("error")?.optString("message")
            ?: parsed?.optString("message")?.takeIf { it.isNotBlank() }
            ?: parsed?.optString("detail")?.takeIf { it.isNotBlank() }
            ?: body.take(200)).orEmpty()

        val rateLimited = res.code == 429 || res.code == 503 || res.code == 529 ||
            lower.contains("resource_exhausted") || lower.contains("quota") ||
            lower.contains("rate limit") || lower.contains("rate_limit") ||
            lower.contains("too many requests")

        val message = when {
            lower.contains("api key") || lower.contains("api_key") || lower.contains("unauthorized") ->
                Loc.t("مفتاح API غير صحيح أو غير مصرّح به (${res.code}).", "The API key is wrong or not authorized (${res.code}).")
            res.code == 429 -> Loc.t("تم تجاوز الحد المسموح أو انتهت الحصة (429).", "Rate limit reached or quota is over (429).")
            res.code == 401 || res.code == 403 -> Loc.t("مفتاح API غير مقبول أو غير مصرّح به (${res.code}).", "The API key is not accepted or not authorized (${res.code}).")
            res.code == 402 -> Loc.t("رصيد الحساب غير كافٍ (402).", "The account balance is not enough (402).")
            res.code == 404 -> Loc.t("الموديل أو العنوان غير موجود (404). تحقق من اسم الموديل.", "The model or address was not found (404). Check the model name.")
            res.code == 400 -> Loc.t("طلب مرفوض (400). تحقق من اسم الموديل وإعداداته.", "Request rejected (400). Check the model name and its settings.")
            res.code in 500..599 -> Loc.t("الخادم مشغول أو به خطأ مؤقت (${res.code}).", "The server is busy or has a temporary error (${res.code}).")
            else -> Loc.t("فشل الطلب (${res.code}).", "The request failed (${res.code}).")
        }
        val suffix = if (detail.isNotBlank()) {
            Loc.t(" التفاصيل: ", " Details: ") + detail.replace(Regex("\\s+"), " ").take(160)
        } else {
            ""
        }
        return AiException(res.code, "$message$suffix", rateLimited = rateLimited)
    }
}
