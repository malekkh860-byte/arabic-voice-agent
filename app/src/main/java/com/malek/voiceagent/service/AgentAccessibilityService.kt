package com.malek.voiceagent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.malek.voiceagent.agent.Action
import com.malek.voiceagent.agent.ActionResult
import com.malek.voiceagent.agent.AgentProtocol
import com.malek.voiceagent.agent.DeviceControls
import com.malek.voiceagent.agent.Safety
import com.malek.voiceagent.agent.ScreenSnapshot
import com.malek.voiceagent.agent.UiElement
import com.malek.voiceagent.core.Loc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Reads the screen as a compressed numbered tree and executes the actions
 * requested by the AI model. Every action works on a fresh snapshot, and
 * password fields and banking/payment apps are never read.
 */
class AgentAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        connected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Events are ignored; the screen is read on demand for each step.
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        clearInstance()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        clearInstance()
        super.onDestroy()
    }

    private fun clearInstance() {
        if (instance === this) instance = null
        connected.value = false
    }

    // ---------------------------------------------------------------- capture

    fun capture(): ScreenSnapshot {
        val root = pickRoot()
        if (root == null) {
            return ScreenSnapshot(
                packageName = "", elements = emptyList(), fingerprint = "none", blocked = false,
                blockedReason = null, isKeyboard = false, hasPasswordField = false,
                summary = Loc.t("لا توجد شاشة نشطة حالياً.", "There is no active screen now.")
            )
        }
        val pkg = root.packageName?.toString().orEmpty()

        if (Safety.isKeyboardPackage(pkg)) {
            return ScreenSnapshot(
                packageName = pkg, elements = emptyList(), fingerprint = "keyboard", blocked = false,
                blockedReason = null, isKeyboard = true, hasPasswordField = false,
                summary = Loc.t("لوحة المفاتيح مفتوحة ولا تظهر عناصر التطبيق. اضغط press_back لإغلاقها ثم أعد قراءة الشاشة.", "The keyboard is open and no app elements are shown. Use press_back to close it, then read the screen again.")
            )
        }

        val elements = ArrayList<UiElement>(MAX_ELEMENTS)
        traverse(root, 0, elements)

        val hasPassword = elements.any { it.password } || containsPassword(root, 0, intArrayOf(0))
        val sensitive = Safety.isSensitivePackage(pkg)
        val isLockScreen = pkg == "com.android.systemui" && hasPassword
        val blocked = sensitive || isLockScreen
        val reason = when {
            sensitive -> Loc.t("تطبيق مالي أو دفع", "financial or payment app")
            isLockScreen -> Loc.t("شاشة قفل", "lock screen")
            else -> null
        }

        val fingerprintSource = buildString {
            append(pkg).append('|')
            elements.forEach {
                append(it.type).append(':').append(it.text).append(':')
                    .append(it.bounds.flattenToString()).append(';')
            }
        }
        val fingerprint = Integer.toHexString(fingerprintSource.hashCode()) + ":" + elements.size

        val summary = if (blocked) {
            Loc.t(
                "⚠️ شاشة محمية ($reason): لا يمكن قراءة محتواها ولا تنفيذ إجراءات عليها. المتاح فقط: press_back أو press_home للخروج.",
                "⚠️ Protected screen ($reason): its content cannot be read and no actions can run on it. Only press_back or press_home are allowed to leave."
            )
        } else {
            buildSummary(pkg, elements)
        }

        return ScreenSnapshot(
            packageName = pkg,
            elements = if (blocked) emptyList() else elements,
            fingerprint = fingerprint,
            blocked = blocked,
            blockedReason = reason,
            isKeyboard = false,
            hasPasswordField = hasPassword,
            summary = summary
        )
    }

    private fun pickRoot(): AccessibilityNodeInfo? {
        val appRoots = try {
            windows
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .sortedByDescending { it.isActive }
                .mapNotNull { it.root }
        } catch (e: Exception) {
            emptyList()
        }
        val otherApp = appRoots.firstOrNull { root ->
            val pkg = root.packageName?.toString().orEmpty()
            pkg != packageName && !Safety.isKeyboardPackage(pkg)
        }
        return otherApp ?: appRoots.firstOrNull { it.packageName?.toString() != packageName }
        ?: appRoots.firstOrNull() ?: rootInActiveWindow
    }

    private fun buildSummary(pkg: String, elements: List<UiElement>): String {
        val label = try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (e: Exception) {
            ""
        }
        val sb = StringBuilder()
        sb.append(Loc.t("التطبيق: ", "App: ")).append(pkg)
        if (label.isNotBlank()) sb.append(" (").append(label).append(')')
        sb.append('\n')
        if (elements.isEmpty()) {
            sb.append(Loc.t("(لا توجد عناصر ظاهرة على الشاشة)", "(No visible elements on the screen)"))
            return sb.toString()
        }
        sb.append(Loc.t("العناصر (", "Elements (")).append(elements.size).append("):\n")
        elements.forEach { sb.append(it.describe()).append('\n') }
        return sb.toString().trimEnd()
    }

    private fun traverse(node: AccessibilityNodeInfo, depth: Int, out: MutableList<UiElement>) {
        if (out.size >= MAX_ELEMENTS || depth > MAX_DEPTH) return
        val visible = node.isVisibleToUser
        val cls = node.className?.toString().orEmpty()
        val simple = cls.substringAfterLast('.')
        val rawText = node.text?.toString()?.trim().orEmpty()
        val rawDesc = node.contentDescription?.toString()?.trim().orEmpty()
        val editable = node.isEditable || simple.contains("EditText") || simple.contains("AutoComplete")
        val password = node.isPassword
        val clickable = node.isClickable || node.isCheckable || editable
        val scrollable = node.isScrollable
        val text = if (password) "" else rawText.ifBlank { rawDesc }
        val interesting = text.isNotBlank() || clickable || scrollable || isInterestingType(simple)

        if (interesting && visible) {
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            if (bounds.width() > 0 && bounds.height() > 0) {
                // Note: the node is retained in UiElement so later actions
                // (tap/type) can use it. It is not recycled here on purpose;
                // recycling it would invalidate those actions. Nodes are
                // released by the system when the snapshot goes out of scope.
                out.add(
                    UiElement(
                        index = out.size + 1,
                        node = node,
                        type = typeOf(simple, node),
                        text = cleanText(text),
                        clickable = clickable,
                        editable = editable,
                        password = password,
                        scrollable = scrollable,
                        checked = node.isChecked,
                        bounds = bounds
                    )
                )
            }
        }
        if (out.size >= MAX_ELEMENTS) return
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            traverse(child, depth + 1, out)
            if (out.size >= MAX_ELEMENTS) return
        }
    }

    private fun isInterestingType(simple: String): Boolean = when {
        simple.contains("Button") || simple.contains("CheckBox") || simple.contains("Switch") -> true
        simple.contains("ToggleButton") || simple.contains("RadioButton") || simple.contains("Tab") -> true
        simple.contains("Chip") || simple.contains("SeekBar") || simple.contains("Spinner") -> true
        simple.contains("TextView") || simple.contains("EditText") -> true
        else -> false
    }

    private fun typeOf(simple: String, node: AccessibilityNodeInfo): String = when {
        simple.contains("EditText") || simple.contains("AutoComplete") || node.isEditable -> "input"
        simple.contains("Switch") || simple.contains("ToggleButton") -> "switch"
        simple.contains("CheckBox") || simple.contains("RadioButton") -> "check"
        simple.contains("Button") || simple.contains("Chip") || simple.contains("Tab") -> "button"
        simple.contains("ImageView") -> "image"
        simple.contains("RecyclerView") || simple.contains("ListView") || simple.contains("GridView") -> "list"
        simple.contains("ScrollView") || simple.contains("HorizontalScrollView") -> "scroll"
        simple.contains("TextView") -> "text"
        node.isClickable -> "button"
        else -> simple.lowercase().ifBlank { "view" }
    }

    private fun cleanText(text: String): String =
        text.replace(Regex("\\s+"), " ").replace('"', '\'').take(MAX_TEXT_LENGTH)

    private fun containsPassword(node: AccessibilityNodeInfo, depth: Int, counter: IntArray): Boolean {
        if (counter[0] > 500 || depth > 24) return false
        counter[0]++
        if (node.isPassword) return true
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (containsPassword(child, depth + 1, counter)) return true
        }
        return false
    }

    /**
     * Takes a screenshot of the default display (Android 11+). Returns null on
     * Android 10 or when the system refuses, so callers can fall back to the tree text.
     */
    suspend fun captureScreenshotBitmap(): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val latch = CountDownLatch(1)
        val result = AtomicReference<Bitmap?>(null)
        val executor = Executors.newSingleThreadExecutor()
        return try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                executor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        try {
                            val buffer = screenshot.hardwareBuffer
                            val wrapped = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                            if (wrapped != null) {
                                result.set(wrapped.copy(Bitmap.Config.ARGB_8888, false))
                            }
                            buffer.close()
                        } catch (e: Exception) {
                            result.set(null)
                        } finally {
                            latch.countDown()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        result.set(null)
                        latch.countDown()
                    }
                }
            )
            withContext(Dispatchers.IO) { latch.await(3, TimeUnit.SECONDS) }
            result.get()
        } catch (e: Exception) {
            null
        } finally {
            executor.shutdown()
        }
    }

    // ---------------------------------------------------------------- actions

    /** Executes one action on the current live screen. Must run on the main thread. */
    fun execute(action: Action): ActionResult {
        return try {
            when (action.type) {
                "tap" -> doTap(action)
                "type_text" -> doType(action)
                "scroll" -> doScroll(action)
                "open_app" -> {
                    val pkg = action.packageName?.trim().orEmpty()
                    if (pkg.isBlank()) ActionResult(false, Loc.t("لم يتم تحديد اسم الحزمة (packageName).", "No package name (packageName) was given."))
                    else DeviceControls.openApp(this, pkg)
                }
                "press_back" -> global(GLOBAL_ACTION_BACK, Loc.t("تم الضغط على زر الرجوع.", "Pressed back."))
                "press_home" -> global(GLOBAL_ACTION_HOME, Loc.t("تم الانتقال إلى الشاشة الرئيسية.", "Went to the home screen."))
                "toggle_setting" ->
                    DeviceControls.toggleSetting(this, AgentProtocol.normalizeSettingName(action.name))
                else -> ActionResult(
                    false,
                    Loc.t(
                        "عملية غير مدعومة: ${action.type}. المدعوم: ${AgentProtocol.ALLOWED_TYPES.joinToString(", ")}",
                        "Unsupported action: ${action.type}. Supported: ${AgentProtocol.ALLOWED_TYPES.joinToString(", ")}"
                    )
                )
            }
        } catch (e: Exception) {
            val why = e.message ?: e.javaClass.simpleName
            ActionResult(false, Loc.t("خطأ أثناء التنفيذ: $why", "Error while running: $why"))
        }
    }

    private fun doTap(action: Action): ActionResult {
        val id = action.elementId ?: return ActionResult(false, Loc.t("لم يتم تحديد رقم العنصر (elementId).", "No element number (elementId) was given."))
        val snap = capture()
        if (snap.blocked) return ActionResult(false, Loc.t("الشاشة محمية ولا يمكن التفاعل معها.", "The screen is protected and cannot be used."))
        val el = snap.elements.firstOrNull { it.index == id }
            ?: return ActionResult(false, Loc.t("العنصر #$id غير موجود في الشجرة الحالية. اختر رقماً من الشجرة الجديدة.", "Element #$id is not in the current tree. Pick a number from the new tree."))
        if (el.bounds.width() <= 0 || el.bounds.height() <= 0) {
            return ActionResult(false, Loc.t("العنصر #$id غير مرئي.", "Element #$id is not visible."))
        }
        if (el.password) return ActionResult(false, Loc.t("لا يمكن النقر على حقل كلمة مرور.", "A password field cannot be tapped."))

        var target: AccessibilityNodeInfo = el.node
        var hops = 0
        while (!target.isClickable && target.parent != null && hops < 4) {
            target = target.parent
            hops++
        }
        val clicked = target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        if (clicked) return ActionResult(true, Loc.t("تم النقر على العنصر #$id (${el.labelForLog()}).", "Tapped element #$id (${el.labelForLog()})."))
        return if (tapGesture(el.bounds.exactCenterX(), el.bounds.exactCenterY())) {
            ActionResult(true, Loc.t("تم النقر على العنصر #$id (${el.labelForLog()}).", "Tapped element #$id (${el.labelForLog()})."))
        } else {
            ActionResult(false, Loc.t("فشل النقر على العنصر #$id.", "Failed to tap element #$id."))
        }
    }

    private fun doType(action: Action): ActionResult {
        val id = action.elementId ?: return ActionResult(false, Loc.t("لم يتم تحديد رقم العنصر (elementId).", "No element number (elementId) was given."))
        val text = action.text ?: return ActionResult(false, Loc.t("لم يتم تحديد النص المطلوب كتابته (text).", "No text to type (text) was given."))
        val snap = capture()
        if (snap.blocked) return ActionResult(false, Loc.t("الشاشة محمية ولا يمكن التفاعل معها.", "The screen is protected and cannot be used."))
        val el = snap.elements.firstOrNull { it.index == id }
            ?: return ActionResult(false, Loc.t("العنصر #$id غير موجود في الشجرة الحالية. اختر رقماً من الشجرة الجديدة.", "Element #$id is not in the current tree. Pick a number from the new tree."))

        var target: AccessibilityNodeInfo = el.node
        var hops = 0
        while (!target.isEditable && target.parent != null && hops < 4) {
            target = target.parent
            hops++
        }
        if (target.isPassword || el.password) {
            return ActionResult(false, Loc.t("لا يمكن الكتابة في حقل كلمة مرور. اطلب من المستخدم كتابتها بنفسه.", "Cannot type into a password field. Ask the user to type it by hand."))
        }
        if (!target.isEditable) {
            return ActionResult(false, Loc.t("العنصر #$id ليس حقل إدخال.", "Element #$id is not a text field."))
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) ActionResult(true, Loc.t("تمت كتابة النص في العنصر #$id.", "Typed the text into element #$id."))
        else ActionResult(false, Loc.t("فشلت الكتابة في العنصر #$id.", "Failed to type into element #$id."))
    }

    private fun doScroll(action: Action): ActionResult {
        val dir = action.direction?.trim()?.lowercase()
        if (dir != "up" && dir != "down" && dir != "left" && dir != "right") {
            return ActionResult(false, Loc.t("اتجاه التمرير غير صالح. استخدم: up أو down أو left أو right.", "Invalid scroll direction. Use: up, down, left or right."))
        }
        val snap = capture()
        if (snap.blocked) return ActionResult(false, Loc.t("الشاشة محمية ولا يمكن التفاعل معها.", "The screen is protected and cannot be used."))

        val scrollable = snap.elements
            .filter { it.scrollable && it.bounds.width() > 0 && it.bounds.height() > 0 }
            .maxByOrNull { it.bounds.width().toLong() * it.bounds.height() }
        val forward = dir == "down" || dir == "left"
        if (scrollable != null) {
            val nodeAction = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            if (scrollable.node.performAction(nodeAction)) {
                return ActionResult(true, Loc.t("تم التمرير $dir.", "Scrolled $dir."))
            }
        }
        // Fallback: a swipe gesture in the middle of the screen.
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()
        val coords = when (dir) {
            "down" -> floatArrayOf(w * 0.5f, h * 0.72f, w * 0.5f, h * 0.30f)
            "up" -> floatArrayOf(w * 0.5f, h * 0.30f, w * 0.5f, h * 0.72f)
            "left" -> floatArrayOf(w * 0.80f, h * 0.5f, w * 0.20f, h * 0.5f)
            else -> floatArrayOf(w * 0.20f, h * 0.5f, w * 0.80f, h * 0.5f)
        }
        return if (swipeGesture(coords[0], coords[1], coords[2], coords[3])) {
            ActionResult(true, Loc.t("تم التمرير $dir.", "Scrolled $dir."))
        } else {
            ActionResult(false, Loc.t("تعذر التمرير $dir.", "Could not scroll $dir."))
        }
    }

    private fun global(action: Int, okMessage: String): ActionResult {
        return if (performGlobalAction(action)) ActionResult(true, okMessage)
        else ActionResult(false, Loc.t("تعذر تنفيذ الإجراء العام.", "Could not run the global action."))
    }

    private fun tapGesture(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 60)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    private fun swipeGesture(x1: Float, y1: Float, x2: Float, y2: Float): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 300)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    companion object {
        private const val MAX_ELEMENTS = 80
        private const val MAX_DEPTH = 16
        private const val MAX_TEXT_LENGTH = 70

        @Volatile
        var instance: AgentAccessibilityService? = null
            private set

        /** True while the user has enabled the service in the system settings. */
        val connected = MutableStateFlow(false)
    }
}
