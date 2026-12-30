package com.malek.voiceagent.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.malek.voiceagent.ai.AiRouter
import com.malek.voiceagent.ai.ModelCatalog
import com.malek.voiceagent.ai.ModelInfo
import com.malek.voiceagent.core.APP_VERSION
import com.malek.voiceagent.core.ApiKeyEntry
import com.malek.voiceagent.core.ATTRIBUTION
import com.malek.voiceagent.core.AppGraph
import com.malek.voiceagent.core.ProviderConfig
import com.malek.voiceagent.core.ProviderKind
import com.malek.voiceagent.core.REPO_URL
import com.malek.voiceagent.core.SettingsStore
import com.malek.voiceagent.ui.theme.Border
import com.malek.voiceagent.ui.theme.DangerRed
import com.malek.voiceagent.ui.theme.GreenContainer
import com.malek.voiceagent.ui.theme.PrimaryDark
import com.malek.voiceagent.ui.theme.PrimaryGreen
import com.malek.voiceagent.ui.theme.SurfaceBg
import com.malek.voiceagent.ui.theme.SurfaceHigh
import com.malek.voiceagent.ui.theme.TextDim
import com.malek.voiceagent.ui.theme.TextMain
import com.malek.voiceagent.ui.theme.WarningYellow
import com.malek.voiceagent.voice.WakeWordService
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(settingsStore: SettingsStore, router: AiRouter) {
    val settings by settingsStore.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && settingsStore.settings.value.wakeWordEnabled) WakeWordService.start(context)
    }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("الإعدادات", "المزوّدون والمفاتيح والنماذج والصوت")
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionCard(title = "المزوّد الأساسي") {
                ProviderEditorBody(
                    config = settings.primary,
                    isPrimary = true,
                    onChange = { updated -> settingsStore.update { current -> current.copy(primary = updated) } },
                    onTest = { config -> router.test(config, true) },
                    onFetchModels = { config -> router.fetchModels(config) }
                )
            }

            SectionCard {
                ToggleRow(
                    title = "المزوّد الاحتياطي",
                    subtitle = "مزوّد ثانٍ بمفاتهجه الخاصة. يُستخدم تلقائياً عند انتهاء حصة كل مفاتيح الأساسي أو فشلها.",
                    checked = settings.secondaryEnabled,
                    onChange = { checked -> settingsStore.update { it.copy(secondaryEnabled = checked) } }
                )
                if (settings.secondaryEnabled) {
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = Border)
                    Spacer(Modifier.height(12.dp))
                    ProviderEditorBody(
                        config = settings.secondary,
                        isPrimary = false,
                        onChange = { updated -> settingsStore.update { current -> current.copy(secondary = updated) } },
                        onTest = { config -> router.test(config, false) },
                        onFetchModels = { config -> router.fetchModels(config) }
                    )
                }
            }

            SectionCard(title = "الصوت") {
                ToggleRow(
                    title = "نطق ردود المساعد",
                    subtitle = "قراءة الردود بصوت عربي عبر محرك TTS في الجهاز",
                    checked = settings.speakReplies,
                    onChange = { value -> settingsStore.update { it.copy(speakReplies = value) } }
                )
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = Border)
                Spacer(Modifier.height(8.dp))
                ToggleRow(
                    title = "كتم الصوت",
                    subtitle = "إيقاف كل الردود الصوتية مؤقتاً",
                    checked = settings.ttsMuted,
                    onChange = { value ->
                        settingsStore.update { it.copy(ttsMuted = value) }
                        if (value) AppGraph.speech.stopSpeaking()
                    }
                )
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = Border)
                Spacer(Modifier.height(8.dp))
                ToggleRow(
                    title = "كلمة التنبيه «hey Malek»",
                    subtitle = "يستمع في الخلفية عندما يكون التطبيق مغلقاً. قل «hey Malek» ثم أمرك مباشرة. يظهر إشعار دائم، ولا يعمل على شاشة القفل.",
                    checked = settings.wakeWordEnabled,
                    onChange = { on ->
                        settingsStore.update { it.copy(wakeWordEnabled = on) }
                        if (!on) {
                            WakeWordService.stop(context)
                        } else {
                            val micOk = ContextCompat.checkSelfPermission(
                                context, Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (micOk) WakeWordService.start(context)
                            else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(
                                    context, Manifest.permission.POST_NOTIFICATIONS
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    }
                )
            }

            SectionCard(title = "حول التطبيق") {
                Text(
                    text = "المساعد الصوتي — إصدار $APP_VERSION",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMain,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "مساعد صوتي عربي مفتوح المصدر (رخصة MIT). يعمل بالكامل على الهاتف، بدون روت وبدون حاسوب.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextDim,
                    lineHeight = 20.sp
                )
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(GreenContainer)
                        .padding(14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = ATTRIBUTION,
                        color = PrimaryGreen,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = REPO_URL.removePrefix("https://"),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextDim
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "مفاتيح API محفوظة مشفّرة على الجهاز عبر Android Keystore، ولا تُرسل إلا إلى مزوّد الذكاء الاصطناعي الذي تختاره.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextDim,
                    lineHeight = 20.sp
                )
            }

            AttributionFooter()
        }
    }
}

@Composable
private fun ProviderEditorBody(
    config: ProviderConfig,
    isPrimary: Boolean,
    onChange: (ProviderConfig) -> Unit,
    onTest: suspend (ProviderConfig) -> String,
    onFetchModels: suspend (ProviderConfig) -> List<ModelInfo>
) {
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testOk by remember { mutableStateOf(false) }
    var newKey by remember { mutableStateOf("") }
    var showNewKey by remember { mutableStateOf(false) }

    var modelsExpanded by remember { mutableStateOf(false) }
    var fetchedModels by remember(config.kind) { mutableStateOf<List<ModelInfo>>(emptyList()) }
    var fetching by remember { mutableStateOf(false) }
    var fetchAttempted by remember(config.kind) { mutableStateOf(false) }
    var modelFilter by remember { mutableStateOf("") }

    LaunchedEffect(config.model, config.kind, config.keys.size) {
        if (!testing) testResult = null
    }

    // ---- Provider kind
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Pill(
            text = "Google Gemini",
            selected = config.kind == ProviderKind.GEMINI,
            onClick = {
                if (config.kind != ProviderKind.GEMINI) {
                    onChange(
                        config.copy(
                            kind = ProviderKind.GEMINI,
                            baseUrl = "",
                            model = SettingsStore.DEFAULT_GEMINI_MODEL
                        )
                    )
                }
            },
            modifier = Modifier.weight(1f)
        )
        Pill(
            text = "OpenAI متوافق",
            selected = config.kind == ProviderKind.OPENAI,
            onClick = {
                if (config.kind != ProviderKind.OPENAI) {
                    onChange(
                        config.copy(
                            kind = ProviderKind.OPENAI,
                            baseUrl = config.baseUrl.ifBlank { SettingsStore.DEFAULT_OPENAI_BASE_URL },
                            model = ""
                        )
                    )
                }
            },
            modifier = Modifier.weight(1f)
        )
    }

    Spacer(Modifier.height(12.dp))

    // ---- Base URL (OpenAI-compatible only)
    if (config.kind == ProviderKind.OPENAI) {
        OutlinedTextField(
            value = config.baseUrl,
            onValueChange = { onChange(config.copy(baseUrl = it)) },
            label = { Text("عنوان Base URL") },
            supportingText = {
                Text(
                    text = "مثال: https://openrouter.ai/api/v1 أو عنوان Cloudflare Workers AI أو خادمك الخاص",
                    color = TextDim
                )
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = fieldColors()
        )
        Spacer(Modifier.height(8.dp))
    }

    // ---- API keys pool
    val now = System.currentTimeMillis()
    Text(
        text = "مفاتيح API (${config.activeKeys().size})",
        color = TextMain,
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.Bold
    )
    Text(
        text = "يمكنك إضافة عدة مفاتيح. عند انتهاء حصة مفتاح (429) أو رفضه ينتقل المساعد تلقائياً إلى المفتاح التالي ثم إلى المزوّد الاحتياطي.",
        color = TextDim,
        style = MaterialTheme.typography.bodySmall,
        lineHeight = 18.sp
    )
    Spacer(Modifier.height(8.dp))

    config.keys.forEachIndexed { index, entry ->
        if (entry.key.isNotBlank()) {
            KeyRow(
                index = index,
                entry = entry,
                now = now,
                onDelete = { onChange(config.copy(keys = config.keys.filterIndexed { i, _ -> i != index })) },
                onReactivate = {
                    onChange(
                        config.copy(
                            keys = config.keys.mapIndexed { i, e ->
                                if (i == index) e.copy(exhaustedUntil = 0L) else e
                            }
                        )
                    )
                }
            )
            Spacer(Modifier.height(6.dp))
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = newKey,
            onValueChange = { newKey = it },
            modifier = Modifier.weight(1f),
            label = { Text("أضف مفتاح API") },
            placeholder = {
                Text(
                    text = if (config.kind == ProviderKind.GEMINI) "AIza..." else "sk-...",
                    color = TextDim
                )
            },
            singleLine = true,
            visualTransformation = if (showNewKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showNewKey = !showNewKey }) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = if (showNewKey) "إخفاء المفتاح" else "إظهار المفتاح",
                        tint = if (showNewKey) PrimaryGreen else TextDim
                    )
                }
            },
            shape = RoundedCornerShape(14.dp),
            colors = fieldColors()
        )
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = {
                val key = newKey.trim()
                if (key.isNotEmpty()) {
                    onChange(config.copy(keys = config.keys + ApiKeyEntry(key = key)))
                    newKey = ""
                }
            },
            enabled = newKey.isNotBlank(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryGreen, contentColor = PrimaryDark)
        ) {
            Text("إضافة", fontWeight = FontWeight.Bold)
        }
    }

    Spacer(Modifier.height(12.dp))

    // ---- Current model + connection test
    OutlinedTextField(
        value = config.model,
        onValueChange = { onChange(config.copy(model = it)) },
        label = { Text("اسم الموديل الحالي") },
        supportingText = {
            Text(
                text = if (config.kind == ProviderKind.GEMINI) {
                    "مثال: gemini-2.5-flash أو gemini-flash-latest"
                } else {
                    "مثال: meta-llama/llama-3.3-70b-instruct:free أو @cf/meta/llama-3.1-8b-instruct"
                },
                color = TextDim
            )
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = fieldColors()
    )

    Spacer(Modifier.height(6.dp))

    Button(
        onClick = {
            if (testing) return@Button
            testing = true
            testResult = null
            scope.launch {
                val result = onTest(config)
                testOk = result.startsWith("متصل")
                testResult = result
                testing = false
            }
        },
        enabled = !testing,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = SurfaceHigh, contentColor = TextMain)
    ) {
        if (testing) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = PrimaryGreen,
                strokeWidth = 2.dp
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(if (testing) "جارٍ الاختبار..." else "اختبار الاتصال")
    }

    val result = testResult
    if (result != null) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = result,
            color = if (testOk) PrimaryGreen else DangerRed,
            style = MaterialTheme.typography.bodySmall,
            lineHeight = 20.sp
        )
    }

    // ---- Model list with a test button for every model
    Spacer(Modifier.height(10.dp))
    HorizontalDivider(color = Border)
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "قائمة النماذج",
            color = TextMain,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = { modelsExpanded = !modelsExpanded }) {
            Text(if (modelsExpanded) "إخفاء" else "عرض", color = PrimaryGreen)
        }
        TextButton(
            onClick = {
                if (fetching) return@TextButton
                fetching = true
                fetchAttempted = false
                scope.launch {
                    val list = onFetchModels(config)
                    fetchedModels = list
                    fetching = false
                    fetchAttempted = true
                    if (list.isNotEmpty()) modelsExpanded = true
                }
            },
            enabled = !fetching
        ) {
            Text(if (fetching) "جارٍ الجلب..." else "تحديث من المزوّد", color = PrimaryGreen)
        }
    }

    if (modelsExpanded) {
        Spacer(Modifier.height(4.dp))
        val presets = ModelCatalog.presetsFor(config.kind, config.baseUrl)
        val all = (fetchedModels + presets)
            .filter { it.id.isNotBlank() }
            .distinctBy { it.id }
        if (fetchAttempted && fetchedModels.isEmpty() && !fetching) {
            Text(
                text = "تعذر جلب القائمة من المزوّد. تحقق من المفتاح والعنوان، أو اختر من القائمة المحفوظة.",
                color = WarningYellow,
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 18.sp
            )
            Spacer(Modifier.height(6.dp))
        }
        if (all.isEmpty()) {
            Text(
                text = "لا توجد نماذج محفوظة لهذا المزوّد. اضغط «تحديث من المزوّد» أو اكتب اسم الموديل يدوياً بالأعلى.",
                color = TextDim,
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 18.sp
            )
        } else {
            OutlinedTextField(
                value = modelFilter,
                onValueChange = { modelFilter = it },
                label = { Text("بحث في النماذج (${all.size})") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = fieldColors()
            )
            Spacer(Modifier.height(8.dp))
            val shown = all
                .filter {
                    modelFilter.isBlank() ||
                        it.id.contains(modelFilter, ignoreCase = true) ||
                        it.title.contains(modelFilter, ignoreCase = true)
                }
                .take(150)
            shown.forEach { model ->
                key(model.id) {
                    ModelRow(
                        model = model,
                        selected = model.id == config.model,
                        onSelect = { onChange(config.copy(model = model.id)) },
                        onTest = { onTest(config.copy(model = model.id)) }
                    )
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
    }
}

@Composable
private fun KeyRow(
    index: Int,
    entry: ApiKeyEntry,
    now: Long,
    onDelete: () -> Unit,
    onReactivate: () -> Unit
) {
    val cooling = entry.isCoolingDown(now)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceHigh)
            .padding(start = 12.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "المفتاح ${index + 1} — ${entry.masked()}",
                color = TextMain,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            if (cooling) {
                val minutes = ((entry.exhaustedUntil - now) / 60_000L) + 1L
                Text(
                    text = "منتهي الحصة مؤقتاً — يعود بعد $minutes دقيقة",
                    color = WarningYellow,
                    style = MaterialTheme.typography.labelSmall
                )
            } else {
                Text(
                    text = "نشط",
                    color = PrimaryGreen,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
        if (cooling) {
            TextButton(onClick = onReactivate) {
                Text("إعادة تفعيل", color = TextDim, style = MaterialTheme.typography.labelSmall)
            }
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = "حذف المفتاح",
                tint = TextDim
            )
        }
    }
}

@Composable
private fun ModelRow(
    model: ModelInfo,
    selected: Boolean,
    onSelect: () -> Unit,
    onTest: suspend () -> String
) {
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var ok by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) GreenContainer else SurfaceHigh)
            .border(1.dp, if (selected) PrimaryGreen else Color.Transparent, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = model.title,
                    color = TextMain,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (model.note.isNotBlank()) "${model.id} — ${model.note}" else model.id,
                    color = TextDim,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            if (selected) {
                Text(
                    text = "محدد ✓",
                    color = PrimaryGreen,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = onSelect,
                enabled = !selected,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
            ) {
                Text(if (selected) "محدد" else "اختيار", color = if (selected) TextDim else PrimaryGreen)
            }
            TextButton(
                onClick = {
                    if (testing) return@TextButton
                    testing = true
                    result = null
                    scope.launch {
                        val r = onTest()
                        ok = r.startsWith("متصل")
                        result = r
                        testing = false
                    }
                },
                enabled = !testing,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
            ) {
                Text(if (testing) "جارٍ الاختبار..." else "اختبار الاتصال", color = PrimaryGreen)
            }
        }
        val r = result
        if (r != null) {
            Text(
                text = r,
                color = if (ok) PrimaryGreen else DangerRed,
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 18.sp
            )
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = TextMain,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                color = TextDim,
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 18.sp
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = PrimaryDark,
                checkedTrackColor = PrimaryGreen,
                uncheckedThumbColor = TextDim,
                uncheckedTrackColor = SurfaceHigh,
                uncheckedBorderColor = Border
            )
        )
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = PrimaryGreen,
    unfocusedBorderColor = Border,
    focusedLabelColor = PrimaryGreen,
    unfocusedLabelColor = TextDim,
    cursorColor = PrimaryGreen,
    focusedTextColor = TextMain,
    unfocusedTextColor = TextMain,
    focusedContainerColor = SurfaceBg,
    unfocusedContainerColor = SurfaceBg,
    focusedSupportingTextColor = TextDim,
    unfocusedSupportingTextColor = TextDim
)
