package com.malek.voiceagent.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.malek.voiceagent.R
import com.malek.voiceagent.agent.AgentEngine
import com.malek.voiceagent.ai.ImagePart
import com.malek.voiceagent.core.AppSettings
import com.malek.voiceagent.core.ChatMessage
import com.malek.voiceagent.core.LocalAppLang
import com.malek.voiceagent.core.Loc
import com.malek.voiceagent.core.PendingApproval
import com.malek.voiceagent.ui.theme.Border
import com.malek.voiceagent.ui.theme.BubbleAgent
import com.malek.voiceagent.ui.theme.BubbleUser
import com.malek.voiceagent.ui.theme.DangerBg
import com.malek.voiceagent.ui.theme.DangerRed
import com.malek.voiceagent.ui.theme.DangerText
import com.malek.voiceagent.ui.theme.GreenContainer
import com.malek.voiceagent.ui.theme.PrimaryDark
import com.malek.voiceagent.ui.theme.PrimaryGreen
import com.malek.voiceagent.ui.theme.SurfaceBg
import com.malek.voiceagent.ui.theme.SurfaceHigh
import com.malek.voiceagent.ui.theme.TextDim
import com.malek.voiceagent.ui.theme.TextMain
import com.malek.voiceagent.ui.theme.WarningBg
import com.malek.voiceagent.ui.theme.WarningYellow
import com.malek.voiceagent.util.ImageUtils
import com.malek.voiceagent.voice.SpeechController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ChatScreen(
    engine: AgentEngine,
    speech: SpeechController,
    serviceConnected: Boolean,
    settings: AppSettings,
    assistAt: Long = 0L,
    onOpenGuide: () -> Unit,
    onOpenCamera: () -> Unit,
    onToggleMute: () -> Unit
) {
    val context = LocalContext.current
    val messages by engine.messages.collectAsStateWithLifecycle()
    val busy by engine.busy.collectAsStateWithLifecycle()
    val pending by engine.pendingApproval.collectAsStateWithLifecycle()
    val status by engine.status.collectAsStateWithLifecycle()
    val listening by speech.isListening.collectAsStateWithLifecycle()
    val partial by speech.partialText.collectAsStateWithLifecycle()
    val speechError by speech.speechError.collectAsStateWithLifecycle()
    val ttsAvailable by speech.ttsAvailable.collectAsStateWithLifecycle()

    var input by rememberSaveable { mutableStateOf("") }
    val pendingImage = remember { mutableStateOf<ImagePart?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) speech.startListening()
        else speech.speechError.value = Loc.t("إذن الميكروفون مطلوب لاستخدام الأوامر الصوتية.", "Microphone permission is required for voice commands.")
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val part = withContext(Dispatchers.IO) { ImageUtils.fromUri(context, uri) }
                if (part != null) {
                    pendingImage.value = part
                    speech.speechError.value = null
                } else {
                    speech.speechError.value = Loc.t("تعذر قراءة الصورة المختارة. جرّب صورة أخرى.", "Could not read the selected image. Try another one.")
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        speech.onResult = { text ->
            val image = pendingImage.value
            pendingImage.value = null
            engine.send(text, image)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            speech.onResult = null
            speech.stopListening()
        }
    }

    val tailVisible = pending != null || busy
    LaunchedEffect(messages.size, tailVisible) {
        val count = messages.size + if (tailVisible) 1 else 0
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    fun beginListening() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) speech.startListening() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun onMicClick() {
        if (listening) {
            speech.stopListening()
            return
        }
        beginListening()
    }

    // Opened as the default digital assistant: start listening right away.
    LaunchedEffect(assistAt) {
        if (assistAt > 0L && !busy && !listening) beginListening()
    }

    fun submit() {
        val image = pendingImage.value
        val text = input.trim()
        if (text.isEmpty() && image == null) return
        input = ""
        pendingImage.value = null
        engine.send(text, image)
    }

    fun pickImage() {
        speech.stopListening()
        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    Column(Modifier.fillMaxSize()) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = tr("المساعد الصوتي", "Voice Assistant"),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextMain
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(serviceConnected)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (serviceConnected) tr("التحكم بالهاتف متصل", "Phone control connected")
                        else tr("التحكم بالهاتف غير مفعّل", "Phone control off"),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (serviceConnected) TextDim else WarningYellow
                    )
                }
            }
            OutlinedButton(
                onClick = onToggleMute,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                border = BorderStroke(1.dp, if (settings.ttsMuted) WarningYellow else Border),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = if (settings.ttsMuted) WarningYellow else TextMain
                )
            ) {
                Text(
                    text = if (settings.ttsMuted) tr("الصوت مكتوم", "Sound muted") else tr("الصوت مفعّل", "Sound on"),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        if (!serviceConnected) {
            Banner(
                text = tr(
                    "خدمة إمكانية الوصول غير مفعّلة. اضغط هنا لفتح دليل الصلاحيات.",
                    "Accessibility service is off. Tap here to open the permissions guide."
                ),
                background = WarningBg,
                textColor = WarningYellow,
                onClick = onOpenGuide
            )
        }
        if (!ttsAvailable) {
            Banner(
                text = tr(
                    "قارئ النصوص (TTS) بالعربية أو الإنجليزية غير متوفر على هذا الجهاز. الردود ستظهر نصياً فقط.",
                    "Text-to-speech (Arabic or English) is not available on this device. Replies will be shown as text only."
                ),
                background = SurfaceBg,
                textColor = TextDim
            )
        }
        if (speechError != null) {
            Banner(
                text = speechError.orEmpty(),
                background = DangerBg,
                textColor = DangerText
            )
        }

        // Conversation
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (messages.isEmpty()) {
                item(key = "empty") { EmptyChat(enabled = !busy, onExample = { engine.send(it) }) }
            }
            items(messages, key = { it.id }) { msg -> MessageBubble(msg) }
            val approval = pending
            if (approval != null) {
                item(key = "approval") {
                    ApprovalCard(
                        approval = approval,
                        onApprove = { engine.approve() },
                        onReject = { engine.reject() }
                    )
                }
            }
            if (busy) {
                item(key = "status") {
                    StatusRow(
                        status = status,
                        onStop = {
                            speech.stopListening()
                            engine.stop()
                        }
                    )
                }
            }
        }

        // Pending attachment chip
        val attached = pendingImage.value
        if (attached != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(GreenContainer)
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_image),
                    contentDescription = null,
                    tint = PrimaryGreen,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = tr("صورة مرفقة — اكتب سؤالك أو تحدّث ثم أرسل", "Image attached — type or speak your question, then send"),
                    color = PrimaryGreen,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { pendingImage.value = null }) {
                    Text(tr("إزالة", "Remove"), color = PrimaryGreen)
                }
            }
        }

        // Quick actions: attach image, live camera, screen vision
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickAction(
                iconRes = R.drawable.ic_image,
                label = tr("صورة", "Image"),
                enabled = !busy && !listening,
                modifier = Modifier.weight(1f),
                onClick = { pickImage() }
            )
            QuickAction(
                iconRes = R.drawable.ic_camera,
                label = tr("الكاميرا المباشرة", "Live camera"),
                enabled = !busy && !listening,
                modifier = Modifier.weight(1f),
                onClick = {
                    speech.stopListening()
                    onOpenCamera()
                }
            )
            QuickAction(
                iconRes = R.drawable.ic_eye,
                label = tr("رؤية الشاشة", "See screen"),
                enabled = !busy && !listening,
                modifier = Modifier.weight(1f),
                onClick = {
                    val question = input.trim()
                    if (question.isNotEmpty()) input = ""
                    engine.describeScreen(question)
                }
            )
        }

        // Input bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = if (listening && partial.isNotBlank()) partial else input,
                onValueChange = { if (!listening) input = it },
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        text = when {
                            listening -> tr("أتسمّع...", "Listening…")
                            attached != null -> tr("اكتب سؤالك عن الصورة...", "Ask about the image…")
                            else -> tr("اكتب أمراً أو استخدم الميكروفون", "Type a command or use the microphone")
                        },
                        color = TextDim,
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                maxLines = 4,
                shape = RoundedCornerShape(22.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = PrimaryGreen,
                    unfocusedBorderColor = Border,
                    focusedContainerColor = SurfaceBg,
                    unfocusedContainerColor = SurfaceBg,
                    cursorColor = PrimaryGreen,
                    focusedTextColor = TextMain,
                    unfocusedTextColor = TextMain
                )
            )
            if ((input.isNotBlank() || attached != null) && !listening) {
                Spacer(Modifier.width(6.dp))
                IconButton(
                    onClick = { submit() },
                    enabled = !busy,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(SurfaceHigh)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = tr("إرسال", "Send"),
                        tint = if (busy) TextDim else PrimaryGreen
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            val micBackground = when {
                listening -> DangerRed
                busy -> SurfaceHigh
                else -> PrimaryGreen
            }
            val micTint = when {
                listening -> Color.White
                busy -> TextDim
                else -> PrimaryDark
            }
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(micBackground)
                    .clickable(enabled = !busy || listening) { onMicClick() },
                contentAlignment = Alignment.Center
            ) {
                if (listening) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = tr("إيقاف الاستماع", "Stop listening"),
                        tint = micTint,
                        modifier = Modifier.size(26.dp)
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_mic),
                        contentDescription = tr("الميكروفون", "Microphone"),
                        tint = micTint,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickAction(
    iconRes: Int,
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceBg)
            .border(1.dp, Border, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = if (enabled) PrimaryGreen else TextDim,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            color = if (enabled) TextMain else TextDim,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1
        )
    }
}

@Composable
private fun Banner(
    text: String,
    background: Color,
    textColor: Color,
    onClick: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(text = text, color = textColor, style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp)
    }
}

@Composable
private fun EmptyChat(enabled: Boolean, onExample: (String) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(74.dp)
                .clip(CircleShape)
                .background(GreenContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_mic),
                contentDescription = null,
                tint = PrimaryGreen,
                modifier = Modifier.size(34.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = tr("كيف أساعدك؟", "How can I help?"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = TextMain
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = tr(
                "تحدّث بالأمر أو اكتبه، وأرفق صورة أو شغّل الكاميرا المباشرة أو رؤية الشاشة.",
                "Speak or type a command, attach an image, or use the live camera or screen vision."
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = TextDim,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(14.dp))
        val examples = if (LocalAppLang.current == "en") listOf(
            "Open WhatsApp and send Ahmed: I am on my way",
            "Turn on the flashlight",
            "Open YouTube and search for morning adhkar",
            "Go to the home screen",
            "Turn off Wi-Fi"
        ) else listOf(
            "افتح واتساب وأرسل لأحمد: أنا في الطريق",
            "شغّل الكشاف",
            "افتح يوتيوب وابحث عن أذكار الصباح",
            "ارجع إلى الشاشة الرئيسية",
            "أوقف الواي فاي"
        )
        examples.forEach { example ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(SurfaceBg)
                    .border(1.dp, Border, RoundedCornerShape(14.dp))
                    .clickable(enabled = enabled) { onExample(example) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(text = example, color = TextMain, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun MessageBubble(msg: ChatMessage) {
    val isUser = msg.fromUser
    val shape = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomStart = if (isUser) 4.dp else 18.dp,
        bottomEnd = if (isUser) 18.dp else 4.dp
    )
    val background = when {
        msg.isError -> DangerBg
        isUser -> BubbleUser
        else -> BubbleAgent
    }
    val borderColor = when {
        msg.isError -> DangerRed.copy(alpha = 0.5f)
        isUser -> Color.Transparent
        else -> Border
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(shape)
                .background(background)
                .border(1.dp, borderColor, shape)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = msg.text,
                color = if (msg.isError) DangerText else TextMain,
                style = MaterialTheme.typography.bodyLarge,
                lineHeight = 24.sp
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = if (isUser) tr("أنت", "You") else tr("المساعد", "Assistant"),
                color = TextDim,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
private fun ApprovalCard(
    approval: PendingApproval,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(WarningBg)
            .border(1.5.dp, WarningYellow, RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = WarningYellow,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = tr("تأكيد مطلوب: ${approval.title}", "Confirmation needed: ${approval.title}"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = WarningYellow
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = approval.details,
            style = MaterialTheme.typography.bodyMedium,
            color = TextMain,
            lineHeight = 22.sp
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = tr("العملية: ${approval.actionLabel}", "Action: ${approval.actionLabel}"),
            style = MaterialTheme.typography.labelMedium,
            color = TextDim
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onApprove,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PrimaryGreen,
                    contentColor = PrimaryDark
                )
            ) {
                Text(tr("السماح", "Allow"), fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = onReject,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Border),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain)
            ) {
                Text(tr("رفض", "Reject"))
            }
        }
    }
}

@Composable
private fun StatusRow(status: String, onStop: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            color = PrimaryGreen,
            strokeWidth = 2.dp
        )
        Text(
            text = status.ifBlank { tr("جارٍ العمل...", "Working…") },
            modifier = Modifier.weight(1f),
            color = TextDim,
            style = MaterialTheme.typography.bodySmall
        )
        TextButton(
            onClick = onStop,
            colors = ButtonDefaults.textButtonColors(contentColor = DangerRed)
        ) {
            Text(tr("إيقاف", "Stop"))
        }
    }
}
