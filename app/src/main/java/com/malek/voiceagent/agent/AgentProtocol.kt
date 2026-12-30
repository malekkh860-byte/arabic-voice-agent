package com.malek.voiceagent.agent

import com.malek.voiceagent.core.Loc
import org.json.JSONObject

/** One phone action requested by the AI model. */
data class Action(
    val type: String,
    val elementId: Int? = null,
    val text: String? = null,
    val direction: String? = null,
    val packageName: String? = null,
    val name: String? = null
) {
    fun describe(): String = when (type) {
        "tap" -> Loc.t("النقر على العنصر #${elementId ?: "?"}", "Tap element #${elementId ?: "?"}")
        "type_text" -> Loc.t(
            "كتابة \"${text.orEmpty().take(40)}\" في العنصر #${elementId ?: "?"}",
            "Type \"${text.orEmpty().take(40)}\" in element #${elementId ?: "?"}"
        )
        "scroll" -> Loc.t("التمرير ${directionArabic(direction)}", "Scroll ${directionEnglish(direction)}")
        "open_app" -> Loc.t("فتح التطبيق ${packageName ?: "?"}", "Open app ${packageName ?: "?"}")
        "press_back" -> Loc.t("الضغط على زر الرجوع", "Press back")
        "press_home" -> Loc.t("الذهاب إلى الشاشة الرئيسية", "Go to the home screen")
        "toggle_setting" -> Loc.t("تبديل الإعداد: ${settingArabic(name)}", "Toggle setting: ${settingEnglish(name)}")
        else -> type
    }

    private fun directionArabic(d: String?): String = when (d?.lowercase()) {
        "up" -> "للأعلى"
        "down" -> "للأسفل"
        "left" -> "لليسار"
        "right" -> "لليمين"
        else -> d.orEmpty()
    }

    private fun directionEnglish(d: String?): String = d?.lowercase().orEmpty()

    private fun settingEnglish(n: String?): String = when (AgentProtocol.normalizeSettingName(n)) {
        "wifi" -> "Wi-Fi"
        "bluetooth" -> "Bluetooth"
        "flashlight" -> "Flashlight"
        "airplane" -> "Airplane mode"
        "location" -> "Location"
        "dnd" -> "Do Not Disturb"
        else -> n.orEmpty()
    }

    private fun settingArabic(n: String?): String = when (AgentProtocol.normalizeSettingName(n)) {
        "wifi" -> "الواي فاي"
        "bluetooth" -> "البلوتوث"
        "flashlight" -> "الكشاف"
        "airplane" -> "وضع الطيران"
        "location" -> "الموقع"
        "dnd" -> "عدم الإزعاج"
        else -> n.orEmpty()
    }
}

data class AgentDecision(
    val say: String,
    val action: Action?,
    val done: Boolean
)

/** Parses the strict JSON protocol that the model must answer with. */
object AgentProtocol {
    val ALLOWED_TYPES = listOf(
        "tap", "type_text", "scroll", "open_app", "press_back", "press_home", "toggle_setting"
    )

    fun normalizeSettingName(raw: String?): String {
        val n = raw.orEmpty().trim().lowercase().replace("-", "_").replace(" ", "_")
        return when (n) {
            "wifi", "wi_fi", "wi-fi", "wlan", "wifi_on", "wifi_off", "toggle_wifi", "الواي_فاي", "واي_فاي" -> "wifi"
            "bluetooth", "bt", "toggle_bluetooth" -> "bluetooth"
            "flashlight", "torch", "flash", "light", "الكشاف", "كشاف", "الفلاش" -> "flashlight"
            "airplane", "airplane_mode", "flight_mode", "flight", "طيران", "وضع_الطيران" -> "airplane"
            "location", "gps", "location_mode", "الموقع" -> "location"
            "dnd", "do_not_disturb", "silent", "عدم_الإزعاج" -> "dnd"
            else -> n
        }
    }

    fun parse(raw: String): AgentDecision? {
        val cleaned = raw.trim()
            .removePrefix("```json").removePrefix("```JSON").removePrefix("```")
            .removeSuffix("```").trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val jsonText = cleaned.substring(start, end + 1)
        val obj = try {
            JSONObject(jsonText)
        } catch (e: Exception) {
            try {
                JSONObject(jsonText.replace(Regex(",\\s*([}\\]])"), "$1"))
            } catch (e2: Exception) {
                return null
            }
        }
        val say = obj.optString("say", "").trim()
        val declaredDone = obj.optBoolean("done", false)
        val actionObj = obj.optJSONObject("action")
        val action = if (actionObj == null) null else parseAction(actionObj)
        return AgentDecision(say = say, action = action, done = declaredDone || action == null)
    }

    private fun parseAction(o: JSONObject): Action? {
        val type = o.optString("type", "").trim().lowercase()
        if (type.isBlank()) return null
        val elementId = when {
            o.has("elementId") && !o.isNull("elementId") ->
                o.optString("elementId").trim().toIntOrNull() ?: o.optInt("elementId", -1).takeIf { it > 0 }
            o.has("element_id") -> o.optString("element_id").trim().toIntOrNull()
            else -> null
        }
        val text = if (o.has("text") && !o.isNull("text")) o.optString("text") else null
        val pkg = o.optString("packageName", "").ifBlank { o.optString("package", "") }.ifBlank { null }
        val name = o.optString("name", "").ifBlank { o.optString("setting", "") }.ifBlank { null }
        val direction = o.optString("direction", "").ifBlank { null }
        return Action(
            type = type,
            elementId = elementId,
            text = text,
            direction = direction,
            packageName = pkg,
            name = name
        )
    }
}
