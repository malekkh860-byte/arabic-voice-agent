package com.malek.voiceagent.agent

import com.malek.voiceagent.core.Loc

enum class SafetyVerdict { ALLOW, CONFIRM, BLOCK }

data class SafetyDecision(
    val verdict: SafetyVerdict,
    val title: String = "",
    val details: String = ""
)

/**
 * Decides whether an action may run directly (ALLOW), needs the user's
 * approval first (CONFIRM), or must never run (BLOCK).
 */
object Safety {
    private val SENSITIVE_PACKAGES = listOf(
        "com.paypal", "com.venmo", "com.squareup.cash", "com.westernunion", "com.revolut",
        "com.chase", "com.bankofamerica", "com.wellsfargo", "com.citi", "com.capitalone",
        "com.google.android.apps.nbu.paisa.user", "com.google.android.apps.walletnfcrel",
        "com.samsung.android.spay", "com.phonepe.app", "com.paytm.paytm", "net.one97.paytm",
        "com.eg.android.AlipayGphone", "com.coinbase.android", "com.binance.dev",
        "com.trustwallet.wallet", "com.onepassword", "com.agilebits.onepassword",
        "com.lastpass.lpandroid", "com.x8bit.bitwarden", "com.dashlane",
        "com.google.android.apps.authenticator2", "com.azure.authenticator"
    )

    private val SENSITIVE_HINTS = listOf(
        "bank", "paypal", "wallet", "netbanking", "mobilebank", "qnb", "alrajhi",
        "riyadbank", "bankalbilad", "meem", "stcbank"
    )

    private val DIALER_PACKAGES = listOf(
        "com.android.dialer", "com.google.android.dialer", "com.samsung.android.dialer",
        "com.android.contacts", "com.huawei.contacts", "com.coloros.contacts",
        "com.oneplus.contacts"
    )

    private val SEND_WORDS = listOf(
        "إرسال", "ارسال", "send", "submit", "نشر", "post", "publish", "تعليق", "comment",
        "إعادة توجيه", "forward"
    )
    private val DELETE_WORDS = listOf(
        "حذف", "delete", "remove", "مسح", "erase", "wipe", "إزالة", "إلغاء الاشتراك",
        "unsubscribe", "حظر", "block", "إبلاغ", "report"
    )
    private val CALL_WORDS = listOf(
        "اتصال", "اتّصال", "مكالمة", "اتصل", "call", "dial", "مكالمة فيديو", "video call"
    )
    private val MONEY_WORDS = listOf(
        "دفع", "pay", "شراء", "buy", "اشتر", "purchase", "إتمام الطلب", "place order",
        "تأكيد الطلب", "تأكيد الدفع", "checkout", "تحويل", "transfer", "send money",
        "تبرع", "donate", "subscribe", "اشتراك", "تجديد", "renew", "تثبيت", "install"
    )

    fun isSensitivePackage(pkg: String): Boolean {
        val p = pkg.lowercase()
        if (p == "com.android.systemui") return false
        return SENSITIVE_PACKAGES.any { p == it || p.startsWith("$it.") } ||
            SENSITIVE_HINTS.any { p.contains(it) }
    }

    fun isDialerPackage(pkg: String): Boolean {
        val p = pkg.lowercase()
        return DIALER_PACKAGES.any { p == it || p.startsWith("$it.") }
    }

    fun isKeyboardPackage(pkg: String): Boolean {
        val p = pkg.lowercase()
        return p.contains("inputmethod") || p.contains("keyboard") || p.contains("honeyboard") ||
            p.contains("swiftkey") || p.equals("com.google.android.inputmethod.latin") ||
            p.endsWith(".ime") || p.contains(".ime.")
    }

    fun evaluate(action: Action, snapshot: ScreenSnapshot): SafetyDecision {
        if (snapshot.blocked && action.type != "press_back" && action.type != "press_home") {
            return SafetyDecision(
                SafetyVerdict.BLOCK,
                Loc.t("شاشة محمية", "Protected screen"),
                Loc.t(
                    "لا يمكن تنفيذ هذه العملية على شاشة بنكية أو شاشة قفل. اطلب من المستخدم إكمالها يدوياً أو استخدم press_back للخروج.",
                    "This action cannot run on a banking or lock screen. Ask the user to do it by hand, or use press_back to leave."
                )
            )
        }
        if (snapshot.isKeyboard && action.type != "press_back" && action.type != "press_home") {
            return SafetyDecision(
                SafetyVerdict.BLOCK,
                Loc.t("لوحة المفاتيح مفتوحة", "Keyboard is open"),
                Loc.t(
                    "اضغط press_back لإغلاق لوحة المفاتيح أولاً ثم أعد المحاولة.",
                    "Use press_back to close the keyboard first, then try again."
                )
            )
        }
        return when (action.type) {
            "tap" -> {
                val el = snapshot.elements.firstOrNull { it.index == action.elementId }
                    ?: return SafetyDecision(SafetyVerdict.ALLOW) // The service reports "not found".
                if (el.password) {
                    return SafetyDecision(
                        SafetyVerdict.BLOCK,
                        Loc.t("حقل كلمة مرور", "Password field"),
                        Loc.t("لا يمكن النقر على حقول كلمات المرور.", "Password fields cannot be tapped.")
                    )
                }
                val label = el.text.ifBlank { el.node.contentDescription?.toString().orEmpty() }
                classifyText(label) ?: SafetyDecision(SafetyVerdict.ALLOW)
            }
            "type_text" -> {
                val el = snapshot.elements.firstOrNull { it.index == action.elementId }
                if (el?.password == true) {
                    SafetyDecision(
                        SafetyVerdict.BLOCK,
                        Loc.t("حقل كلمة مرور", "Password field"),
                        Loc.t("لا يمكن الكتابة في حقل كلمة مرور.", "Text cannot be typed into a password field.")
                    )
                } else {
                    SafetyDecision(SafetyVerdict.ALLOW)
                }
            }
            "open_app" -> {
                val pkg = action.packageName.orEmpty()
                when {
                    isDialerPackage(pkg) -> SafetyDecision(
                        SafetyVerdict.CONFIRM,
                        Loc.t("فتح تطبيق الاتصال", "Open the phone app"),
                        Loc.t(
                            "سيتم فتح تطبيق الهاتف. هل تسمح؟ قد تؤدي الخطوات التالية إلى إجراء مكالمة.",
                            "The phone app will open. Allow? The next steps may start a call."
                        )
                    )
                    isSensitivePackage(pkg) -> SafetyDecision(
                        SafetyVerdict.CONFIRM,
                        Loc.t("فتح تطبيق مالي", "Open a financial app"),
                        Loc.t(
                            "سيتم فتح تطبيق بنكي أو للدفع ($pkg). لن يتمكن المساعد من قراءة محتواه.",
                            "A banking or payment app will open ($pkg). The assistant will not be able to read its content."
                        )
                    )
                    else -> SafetyDecision(SafetyVerdict.ALLOW)
                }
            }
            "toggle_setting" -> when (AgentProtocol.normalizeSettingName(action.name)) {
                "flashlight" -> SafetyDecision(SafetyVerdict.ALLOW)
                "wifi" -> confirmSetting(Loc.t("الواي فاي", "Wi-Fi"))
                "bluetooth" -> confirmSetting(Loc.t("البلوتوث", "Bluetooth"))
                "airplane" -> confirmSetting(Loc.t("وضع الطيران", "Airplane mode"))
                "location" -> confirmSetting(Loc.t("الموقع (GPS)", "Location (GPS)"))
                "dnd" -> confirmSetting(Loc.t("وضع عدم الإزعاج", "Do Not Disturb"))
                else -> SafetyDecision(SafetyVerdict.ALLOW)
            }
            else -> SafetyDecision(SafetyVerdict.ALLOW)
        }
    }

    private fun confirmSetting(label: String) = SafetyDecision(
        SafetyVerdict.CONFIRM,
        Loc.t("تغيير إعداد حساس", "Change a sensitive setting"),
        Loc.t("سيتم فتح إعدادات $label. هل تسمح؟", "The $label settings will open. Allow?")
    )

    private fun classifyText(raw: String): SafetyDecision? {
        val label = raw.lowercase().trim()
        if (label.isBlank()) return null
        fun hit(words: List<String>) = words.any { label.contains(it) }
        val shown = raw.replace(Regex("\\s+"), " ").take(50)
        return when {
            hit(MONEY_WORDS) -> SafetyDecision(
                SafetyVerdict.CONFIRM,
                Loc.t("عملية دفع أو شراء", "Payment or purchase"),
                Loc.t(
                    "هل تريد الضغط على «$shown»؟ قد تؤدي هذه العملية إلى دفع مال أو شراء.",
                    "Do you want to tap “$shown”? This may pay money or buy something."
                )
            )
            hit(CALL_WORDS) -> SafetyDecision(
                SafetyVerdict.CONFIRM,
                Loc.t("إجراء مكالمة", "Make a call"),
                Loc.t(
                    "هل تريد الضغط على «$shown»؟ قد يؤدي هذا إلى بدء مكالمة.",
                    "Do you want to tap “$shown”? This may start a call."
                )
            )
            hit(DELETE_WORDS) -> SafetyDecision(
                SafetyVerdict.CONFIRM,
                Loc.t("حذف أو إزالة", "Delete or remove"),
                Loc.t(
                    "هل تريد الضغط على «$shown»؟ قد يؤدي هذا إلى حذف بيانات.",
                    "Do you want to tap “$shown”? This may delete data."
                )
            )
            hit(SEND_WORDS) -> SafetyDecision(
                SafetyVerdict.CONFIRM,
                Loc.t("إرسال", "Send"),
                Loc.t(
                    "هل تريد الضغط على «$shown»؟ قد يؤدي هذا إلى إرسال رسالة أو نشر محتوى.",
                    "Do you want to tap “$shown”? This may send a message or post content."
                )
            )
            else -> null
        }
    }
}
