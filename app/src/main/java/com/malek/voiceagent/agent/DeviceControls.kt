package com.malek.voiceagent.agent

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import com.malek.voiceagent.core.Loc
import com.malek.voiceagent.service.AgentAccessibilityService

/**
 * Phone controls that do not need the accessibility tree: opening apps,
 * settings panels, the flashlight, and the MIUI/reliability helpers.
 */
object DeviceControls {
    private var torchOn = false

    fun openApp(context: Context, packageName: String): ActionResult {
        val pkg = packageName.trim()
        if (pkg.isBlank()) return ActionResult(false, Loc.t("لم يتم تحديد اسم الحزمة.", "No package name was given."))
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage(pkg)
            ?: pm.getLeanbackLaunchIntentForPackage(pkg)
            ?: return ActionResult(false, Loc.t("التطبيق $pkg غير مثبت على هذا الجهاز أو لا يملك شاشة رئيسية.", "The app $pkg is not installed on this device or has no main screen."))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            context.startActivity(intent)
            ActionResult(true, Loc.t("تم فتح التطبيق $pkg.", "Opened the app $pkg."))
        } catch (e: Exception) {
            val why = e.message ?: Loc.t("خطأ غير معروف", "unknown error")
            ActionResult(false, Loc.t("تعذر فتح التطبيق $pkg: $why", "Could not open the app $pkg: $why"))
        }
    }

    /** [name] must already be normalized with [AgentProtocol.normalizeSettingName]. */
    fun toggleSetting(context: Context, name: String): ActionResult = when (name) {
        "flashlight" -> toggleTorch(context)
        "wifi" -> openWithFallback(
            context, Intent(Settings.Panel.ACTION_WIFI), Settings.ACTION_WIFI_SETTINGS,
            Loc.t("لوحة الواي فاي", "Wi-Fi panel"),
            Loc.t("اضغط على المفتاح لتفعيل الواي فاي أو إيقافه.", "Tap the switch to turn Wi-Fi on or off.")
        )
        "bluetooth" -> openSettings(
            context, Settings.ACTION_BLUETOOTH_SETTINGS,
            Loc.t("إعدادات البلوتوث", "Bluetooth settings"),
            Loc.t("اضغط على المفتاح لتفعيل البلوتوث أو إيقافه.", "Tap the switch to turn Bluetooth on or off.")
        )
        "airplane" -> openSettings(
            context, Settings.ACTION_AIRPLANE_MODE_SETTINGS,
            Loc.t("إعدادات وضع الطيران", "Airplane mode settings"),
            Loc.t("بدّل وضع الطيران من هنا.", "Switch airplane mode from here.")
        )
        "location" -> openSettings(
            context, Settings.ACTION_LOCATION_SOURCE_SETTINGS,
            Loc.t("إعدادات الموقع", "Location settings"),
            Loc.t("بدّل الموقع من هنا.", "Switch location from here.")
        )
        "dnd" -> toggleDnd(context)
        else -> ActionResult(
            false,
            Loc.t(
                "إعداد غير معروف: $name. المدعوم: wifi, bluetooth, flashlight, airplane, location, dnd.",
                "Unknown setting: $name. Supported: wifi, bluetooth, flashlight, airplane, location, dnd."
            )
        )
    }

    private fun safeStart(context: Context, intent: Intent): Boolean = try {
        context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        false
    }

    private fun openSettings(context: Context, action: String, label: String, hint: String): ActionResult {
        return if (safeStart(context, Intent(action))) {
            ActionResult(true, Loc.t("تم فتح $label. $hint", "Opened $label. $hint"))
        } else {
            ActionResult(false, Loc.t("تعذر فتح $label على هذا الجهاز.", "Could not open $label on this device."))
        }
    }

    private fun openWithFallback(
        context: Context, primary: Intent, fallbackAction: String, label: String, hint: String
    ): ActionResult {
        val ok = safeStart(context, primary) || safeStart(context, Intent(fallbackAction))
        return if (ok) ActionResult(true, Loc.t("تم فتح $label. $hint", "Opened $label. $hint"))
        else ActionResult(false, Loc.t("تعذر فتح $label على هذا الجهاز.", "Could not open $label on this device."))
    }

    private fun toggleTorch(context: Context): ActionResult {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return ActionResult(false, Loc.t("لا يوجد كشاف (فلاش) في هذا الجهاز.", "This device has no flashlight."))
            val next = !torchOn
            cm.setTorchMode(cameraId, next)
            torchOn = next
            ActionResult(true, if (next) Loc.t("تم تشغيل الكشاف.", "Flashlight is on.") else Loc.t("تم إطفاء الكشاف.", "Flashlight is off."))
        } catch (e: Exception) {
            val why = e.message ?: Loc.t("خطأ غير معروف", "unknown error")
            ActionResult(false, Loc.t("تعذر التحكم بالكشاف: $why", "Could not control the flashlight: $why"))
        }
    }

    private fun toggleDnd(context: Context): ActionResult {
        return try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (!nm.isNotificationPolicyAccessGranted) {
                val ok = safeStart(context, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                return if (ok) {
                    ActionResult(true, Loc.t("لمنح إذن «الوصول إلى وضع عدم الإزعاج» اضغط على «المساعد الصوتي» ثم فعّل المفتاح، وبعدها أعد الطلب.", "To grant “Do Not Disturb access”, tap “Voice Assistant”, turn the switch on, then ask again."))
                } else {
                    ActionResult(false, Loc.t("تعذر فتح إعدادات عدم الإزعاج.", "Could not open Do Not Disturb settings."))
                }
            }
            val currentlyDnd = nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
            val target = if (currentlyDnd) {
                NotificationManager.INTERRUPTION_FILTER_ALL
            } else {
                NotificationManager.INTERRUPTION_FILTER_PRIORITY
            }
            nm.setInterruptionFilter(target)
            ActionResult(
                true,
                if (currentlyDnd) Loc.t("تم إيقاف وضع عدم الإزعاج.", "Do Not Disturb is off.") else Loc.t("تم تشغيل وضع عدم الإزعاج (الأولوية).", "Do Not Disturb is on (priority).")
            )
        } catch (e: Exception) {
            val why = e.message ?: Loc.t("خطأ غير معروف", "unknown error")
            ActionResult(false, Loc.t("تعذر تغيير وضع عدم الإزعاج: $why", "Could not change Do Not Disturb: $why"))
        }
    }

    // ---------- Guide screen helpers ----------

    fun openAccessibilitySettings(context: Context) {
        if (!safeStart(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))) {
            safeStart(context, Intent(Settings.ACTION_SETTINGS))
        }
    }

    fun isAccessibilityEnabled(context: Context): Boolean {
        val expected = ComponentName(context, AgentAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        return enabled.split(':').any { ComponentName.unflattenFromString(it.trim()) == expected }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun requestIgnoreBatteryOptimization(context: Context) {
        if (isIgnoringBatteryOptimizations(context)) return
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        )
        if (!safeStart(context, direct)) {
            safeStart(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    /** Opens the Autostart screen of MIUI/HyperOS and other common brands. */
    fun openAutostartSettings(context: Context) {
        val candidates = listOf(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ComponentName("com.miui.securitycenter", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"),
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            ComponentName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity")
        )
        for (component in candidates) {
            if (safeStart(context, Intent().setComponent(component))) return
        }
        openAppDetails(context)
    }

    fun openAppDetails(context: Context) {
        safeStart(
            context,
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        )
    }
}
