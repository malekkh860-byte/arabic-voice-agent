package com.malek.voiceagent.agent

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.malek.voiceagent.core.Loc

/** One element of the current screen, with the number the AI uses to address it. */
data class UiElement(
    val index: Int,
    val node: AccessibilityNodeInfo,
    val type: String,
    val text: String,
    val clickable: Boolean,
    val editable: Boolean,
    val password: Boolean,
    val scrollable: Boolean,
    val checked: Boolean,
    val bounds: Rect
) {
    /** Compact line for the prompt: `3 button "إرسال" (tap) [820,1900][980,2060]`. */
    fun describe(): String {
        val sb = StringBuilder()
        sb.append(index).append(' ').append(type).append(' ')
        when {
            password -> sb.append("\"[").append(Loc.t("كلمة مرور", "password")).append("]\"")
            text.isNotBlank() -> sb.append('"').append(text).append('"')
            type == "input" -> sb.append("\"\"")
        }
        val flags = ArrayList<String>(3)
        if (clickable) flags.add("tap")
        if (editable) flags.add("input")
        if (scrollable) flags.add("scroll")
        if (checked) flags.add("checked")
        if (flags.isNotEmpty()) sb.append(" (").append(flags.joinToString(",")).append(')')
        if (clickable) {
            sb.append(" [").append(bounds.left).append(',').append(bounds.top).append("][")
                .append(bounds.right).append(',').append(bounds.bottom).append(']')
        }
        return sb.toString().trim()
    }

    fun labelForLog(): String = (if (password) Loc.t("كلمة مرور", "password") else text).ifBlank { type }.take(30)
}

/** An immutable picture of the screen at one moment. */
data class ScreenSnapshot(
    val packageName: String,
    val elements: List<UiElement>,
    val fingerprint: String,
    val blocked: Boolean,
    val blockedReason: String?,
    val isKeyboard: Boolean,
    val hasPasswordField: Boolean,
    val summary: String
)

data class ActionResult(val ok: Boolean, val message: String)
