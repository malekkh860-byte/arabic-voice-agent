package com.malek.voiceagent.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.malek.voiceagent.agent.DeviceControls
import com.malek.voiceagent.service.AgentAccessibilityService
import com.malek.voiceagent.ui.theme.PrimaryDark
import com.malek.voiceagent.ui.theme.PrimaryGreen
import com.malek.voiceagent.ui.theme.SurfaceHigh
import com.malek.voiceagent.ui.theme.TextDim
import com.malek.voiceagent.ui.theme.TextMain
import com.malek.voiceagent.ui.theme.WarningYellow

@Composable
fun GuideScreen() {
    val context = LocalContext.current
    val connected by AgentAccessibilityService.connected.collectAsStateWithLifecycle()

    var accessibilityEnabled by remember { mutableStateOf(DeviceControls.isAccessibilityEnabled(context)) }
    var batteryOk by remember { mutableStateOf(DeviceControls.isIgnoringBatteryOptimizations(context)) }
    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> micGranted = granted }

    LifecycleResumeEffect(Unit) {
        accessibilityEnabled = DeviceControls.isAccessibilityEnabled(context)
        batteryOk = DeviceControls.isIgnoringBatteryOptimizations(context)
        micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        onPauseOrDispose { }
    }
    LaunchedEffect(connected) {
        if (connected) accessibilityEnabled = true
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("الصلاحيات والاستقرار", "Permissions and stability"), tr("خطوات بسيطة ليعمل المساعد على MIUI وبقية الأجهزة", "Simple steps so the assistant works on MIUI and other phones"))
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val accessibilityOn = connected || accessibilityEnabled
            GuideCard(
                index = "1",
                title = tr("خدمة إمكانية الوصول", "Accessibility service"),
                status = if (accessibilityOn) {
                    if (connected) tr("مفعّلة ومتصلة", "On and connected") else tr("مفعّلة — أعد فتح التطبيق", "On — reopen the app")
                } else {
                    tr("غير مفعّلة", "Off")
                },
                statusOk = accessibilityOn,
                description = tr(
                    "تمنح المساعد القدرة على قراءة الشاشة والنقر والكتابة والتمرير. بدونها لن ينفّذ أي أمر على الهاتف.",
                    "Lets the assistant read the screen and tap, type and scroll. Without it, no command runs on the phone."
                ),
                steps = tr(
                    "الإعدادات ← الإعدادات الإضافية ← إمكانية الوصول ← التطبيقات المثبتة ← المساعد الصوتي ← تشغيل.\nعلى MIUI/HyperOS: الإعدادات ← إمكانية الوصول ← التطبيقات المثبتة.",
                    "Settings → Additional settings → Accessibility → Installed apps → Voice Assistant → Turn on.\nOn MIUI/HyperOS: Settings → Accessibility → Installed apps."
                ),
                done = accessibilityOn,
                buttonText = tr("فتح إعدادات إمكانية الوصول", "Open accessibility settings"),
                onAction = { DeviceControls.openAccessibilitySettings(context) }
            )

            GuideCard(
                index = "2",
                title = tr("إذن الميكروفون", "Microphone permission"),
                status = if (micGranted) tr("ممنوح", "Granted") else tr("غير ممنوح", "Not granted"),
                statusOk = micGranted,
                description = tr(
                    "يستخدمه المساعد لتحويل أوامرك الصوتية العربية أو الإنجليزية إلى نص عبر خدمة التعرّف على الكلام في الجهاز.",
                    "Used to turn your spoken Arabic or English command into text with the on-device speech recognition service."
                ),
                steps = tr(
                    "عند الضغط على الزر اختر «أثناء استخدام التطبيق» ثم «السماح».",
                    "Tap the button, choose “While using the app”, then “Allow”."
                ),
                done = micGranted,
                buttonText = if (micGranted) tr("الإذن ممنوح", "Permission granted") else tr("منح إذن الميكروفون", "Grant microphone permission"),
                onAction = { micPermission.launch(Manifest.permission.RECORD_AUDIO) }
            )

            GuideCard(
                index = "3",
                title = tr("إيقاف تحسين البطارية", "Battery optimization"),
                status = if (batteryOk) tr("التحسين متجاهَل", "Optimization ignored") else tr("التحسين مفعّل", "Optimization on"),
                statusOk = batteryOk,
                description = tr(
                    "يمنع النظام من إيقاف خدمة التحكم بالهاتف أثناء عدم استخدام الشاشة.",
                    "Stops the system from closing the phone-control service while the screen is off."
                ),
                steps = tr(
                    "اضغط على الزر ثم اختر «السماح» في نافذة النظام. على MIUI يمكنك أيضاً اختيار «بدون قيود» من معلومات التطبيق ← توفير البطارية.",
                    "Tap the button, then choose “Allow” in the system window. On MIUI you can also choose “No restrictions” in App info → Battery saver."
                ),
                done = batteryOk,
                buttonText = if (batteryOk) tr("تحسين البطارية متجاهَل", "Battery optimization ignored") else tr("إيقاف تحسين البطارية", "Turn off battery optimization"),
                onAction = { DeviceControls.requestIgnoreBatteryOptimization(context) }
            )

            GuideCard(
                index = "4",
                title = tr("التشغيل التلقائي (Autostart)", "Autostart"),
                status = tr("خطوة يدوية على MIUI", "Manual step on MIUI"),
                statusOk = false,
                description = tr(
                    "يسمح للمساعد بالعمل بعد إعادة تشغيل الهاتف. هذه القائمة خاصة بكل شركة ولا يمكن قراءة حالتها تلقائياً.",
                    "Lets the assistant work after the phone restarts. This list is different on each brand and its state cannot be read automatically."
                ),
                steps = tr(
                    "اضغط على الزر، ثم ابحث عن «المساعد الصوتي» في القائمة وفعّل المفتاح. إن لم تُفتح القائمة، افتح معلومات التطبيق وفعّل «التشغيل التلقائي» يدوياً.",
                    "Tap the button, find “Voice Assistant” in the list, then turn the switch on. If the list does not open, open App info and turn on “Autostart” by hand."
                ),
                done = false,
                buttonText = tr("فتح إعدادات التشغيل التلقائي", "Open autostart settings"),
                onAction = { DeviceControls.openAutostartSettings(context) }
            )

            SectionCard(title = tr("لماذا نحتاج هذه الصلاحيات؟", "Why do we need these permissions?")) {
                Text(
                    text = tr(
                        "• إمكانية الوصول: لقراءة الشاشة وتنفيذ النقر والكتابة والتمرير فقط عند طلبك.\n" +
                            "• الميكروفون: لسماع أمرك الصوتي فقط.\n" +
                            "• الكاميرا: فقط أثناء فتح شاشة الكاميرا المباشرة.\n" +
                            "• الإنترنت: للاتصال بمزوّد الذكاء الاصطناعي الذي تختاره.\n" +
                            "• لا نقرأ كلمات المرور ولا شاشات البنوك، ولا نرسل محتوى الشاشة إلا لمزوّد الذكاء الاصطناعي المضبوط في الإعدادات.",
                        "• Accessibility: to read the screen and tap, type and scroll only when you ask.\n" +
                            "• Microphone: to hear your spoken command only.\n" +
                            "• Camera: only while the live camera screen is open.\n" +
                            "• Internet: to connect to the AI provider you choose.\n" +
                            "• We never read passwords or banking screens, and screen content is sent only to the AI provider set in Settings."
                    ),
                    color = TextDim,
                    style = MaterialTheme.typography.bodySmall,
                    lineHeight = 22.sp
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun GuideCard(
    index: String,
    title: String,
    status: String,
    statusOk: Boolean,
    description: String,
    steps: String,
    done: Boolean,
    buttonText: String,
    onAction: () -> Unit
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(if (done) PrimaryGreen else SurfaceHigh),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (done) "✓" else index,
                    color = if (done) PrimaryDark else TextMain,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextMain
                )
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelMedium,
                    color = when {
                        statusOk -> PrimaryGreen
                        done -> TextDim
                        else -> WarningYellow
                    }
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = description,
            color = TextMain,
            style = MaterialTheme.typography.bodyMedium,
            lineHeight = 22.sp
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = steps,
            color = TextDim,
            style = MaterialTheme.typography.bodySmall,
            lineHeight = 20.sp
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onAction,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (done) SurfaceHigh else PrimaryGreen,
                contentColor = if (done) TextMain else PrimaryDark
            )
        ) {
            Text(buttonText, fontWeight = FontWeight.Bold)
        }
    }
}
