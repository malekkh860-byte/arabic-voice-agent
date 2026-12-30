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
import com.malek.voiceagent.service.AgentAccessibilityService

/**
 * Phone controls that do not need the accessibility tree: opening apps,
 * settings panels, the flashlight, and the MIUI/reliability helpers.
 */
object DeviceControls {
    private var torchOn = false

    fun openApp(context: Context, packageName: String): ActionResult {
        val pkg = packageName.trim()
        if (pkg.isBlank()) return ActionResult(false, "لم يتم تحديد اسم الحزمة.")
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage(pkg)
            ?: pm.getLeanbackLaunchIntentForPackage(pkg)
            ?: return ActionResult(false, "التطبيق $pkg غير مثبت على هذا الجهاز أو لا يملك شاشة رئيسية.")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            context.startActivity(intent)
            ActionResult(true, "تم فتح التطبيق $pkg.")
        } catch (e: Exception) {
            ActionResult(false, "تعذر فتح التطبيق $pkg: ${e.message ?: "خطأ غير معروف"}")
        }
    }

    /** [name] must already be normalized with [AgentProtocol.normalizeSettingName]. */
    fun toggleSetting(context: Context, name: String): ActionResult = when (name) {
        "flashlight" -> toggleTorch(context)
        "wifi" -> openWithFallback(
            context, Intent(Settings.Panel.ACTION_WIFI), Settings.ACTION_WIFI_SETTINGS,
            "لوحة الواي فاي", "اضغط على المفتاح لتفعيل الواي فاي أو إيقافه."
        )
        "bluetooth" -> openSettings(
            context, Settings.ACTION_BLUETOOTH_SETTINGS,
            "إعدادات البلوتوث", "اضغط على المفتاح لتفعيل البلوتوث أو إيقافه."
        )
        "airplane" -> openSettings(
            context, Settings.ACTION_AIRPLANE_MODE_SETTINGS,
            "إعدادات وضع الطيران", "بدّل وضع الطيران من هنا."
        )
        "location" -> openSettings(
            context, Settings.ACTION_LOCATION_SOURCE_SETTINGS,
            "إعدادات الموقع", "بدّل الموقع من هنا."
        )
        "dnd" -> toggleDnd(context)
        else -> ActionResult(
            false,
            "إعداد غير معروف: $name. المدعوم: wifi, bluetooth, flashlight, airplane, location, dnd."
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
            ActionResult(true, "تم فتح $label. $hint")
        } else {
            ActionResult(false, "تعذر فتح $label على هذا الجهاز.")
        }
    }

    private fun openWithFallback(
        context: Context, primary: Intent, fallbackAction: String, label: String, hint: String
    ): ActionResult {
        val ok = safeStart(context, primary) || safeStart(context, Intent(fallbackAction))
        return if (ok) ActionResult(true, "تم فتح $label. $hint")
        else ActionResult(false, "تعذر فتح $label على هذا الجهاز.")
    }

    private fun toggleTorch(context: Context): ActionResult {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return ActionResult(false, "لا يوجد كشاف (فلاش) في هذا الجهاز.")
            val next = !torchOn
            cm.setTorchMode(cameraId, next)
            torchOn = next
            ActionResult(true, if (next) "تم تشغيل الكشاف." else "تم إطفاء الكشاف.")
        } catch (e: Exception) {
            ActionResult(false, "تعذر التحكم بالكشاف: ${e.message ?: "خطأ غير معروف"}")
        }
    }

    private fun toggleDnd(context: Context): ActionResult {
        return try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (!nm.isNotificationPolicyAccessGranted) {
                val ok = safeStart(context, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                return if (ok) {
                    ActionResult(true, "لمنح إذن «الوصول إلى وضع عدم الإزعاج» اضغط على «المساعد الصوتي» ثم فعّل المفتاح، وبعدها أعد الطلب.")
                } else {
                    ActionResult(false, "تعذر فتح إعدادات عدم الإزعاج.")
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
                if (currentlyDnd) "تم إيقاف وضع عدم الإزعاج." else "تم تشغيل وضع عدم الإزعاج (الأولوية)."
            )
        } catch (e: Exception) {
            ActionResult(false, "تعذر تغيير وضع عدم الإزعاج: ${e.message ?: "خطأ غير معروف"}")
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
