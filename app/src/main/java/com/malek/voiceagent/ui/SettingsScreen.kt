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
        ScreenHeader(tr("الإعدادات", "Settings"), tr("المزوّدون والمفاتيح والنماذج والصوت", "Providers, keys, models and voice"))
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionCard(title = tr("لغة التطبيق", "App language")) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Pill(
                        text = "العربية",
                        selected = settings.language == "ar",
                        onClick = { settingsStore.update { it.copy(language = "ar") } },
                        modifier = Modifier.weight(1f)
                    )
                    Pill(
                        text = "English",
                        selected = settings.language == "en",
                        onClick = { settingsStore.update { it.copy(language = "en") } },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = tr(
                        "تتغير لغة الواجهة والرسائل فوراً. يمكنك دائماً التحدث بالعربية أو الإنجليزية، والردود تُنطق بلغة الرد.",
                        "The interface and messages change right away. You can always speak Arabic or English, and replies are spoken in the language of the reply."
                    ),
                    color = TextDim,
                    style = MaterialTheme.typography.bodySmall,
                    lineHeight = 18.sp
                )
            }

            SectionCard(title = tr("المزوّد الأساسي", "Primary provider")) {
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
                    title = tr("المزوّد الاحتياطي", "Backup provider"),
                    subtitle = tr(
                        "مزوّد ثانٍ بمفاتهجه الخاصة. يُستخدم تلقائياً عند انتهاء حصة كل مفاتيح الأساسي أو فشلها.",
                        "A second provider with its own keys. It is used automatically when every primary key runs out of quota or fails."
                    ),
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

            SectionCard(title = tr("الصوت", "Voice")) {
                ToggleRow(
                    title = tr("نطق ردود المساعد", "Speak assistant replies"),
                    subtitle = tr(
                        "قراءة الردود بالعربية أو الإنجليزية عبر محرك TTS في الجهاز",
                        "Read replies aloud in Arabic or English with the device TTS engine"
                    ),
                    checked = settings.speakReplies,
                    onChange = { value -> settingsStore.update { it.copy(speakReplies = value) } }
                )
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = Border)
                Spacer(Modifier.height(8.dp))
                ToggleRow(
                    title = tr("كتم الصوت", "Mute sound"),
                    subtitle = tr("إيقاف كل الردود الصوتية مؤقتاً", "Stop all voice replies for now"),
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
                    title = tr("كلمة التنبيه «hey Malek»", "Wake word “hey Malek”"),
                    subtitle = tr(
                        "يستمع في الخلفية عندما يكون التطبيق مغلقاً. قل «hey Malek» أو «أهلاً مالك» ثم أمرك مباشرة. يظهر إشعار دائم، ولا يعمل على شاشة القفل.",
                        "Listens in the background when the app is closed. Say “hey Malek” or “أهلاً مالك”, then your command. A permanent notification is shown. It does not work on the lock screen."
                    ),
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

            SectionCard(title = tr("حول التطبيق", "About the app")) {
                Text(
                    text = tr("المساعد الصوتي — إصدار $APP_VERSION", "Voice Assistant — version $APP_VERSION"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMain,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = tr(
                        "مساعد صوتي عربي مفتوح المصدر (رخصة MIT). يعمل بالكامل على الهاتف، بدون روت وبدون حاسوب.",
                        "Open-source voice assistant for Arabic and English (MIT license). It runs fully on the phone, with no root and no computer."
                    ),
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
                    text = tr(
                        "مفاتيح API محفوظة مشفّرة على الجهاز عبر Android Keystore، ولا تُرسل إلا إلى مزوّد الذكاء الاصطناعي الذي تختاره.",
                        "API keys are stored encrypted on the device with Android Keystore, and are sent only to the AI provider you choose."
                    ),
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
            text = tr("OpenAI متوافق", "OpenAI-compatible"),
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
            label = { Text(tr("عنوان Base URL", "Base URL")) },
            supportingText = {
                Text(
                    text = tr(
                        "مثال: https://openrouter.ai/api/v1 أو عنوان Cloudflare Workers AI أو خادمك الخاص",
                        "Example: https://openrouter.ai/api/v1, or a Cloudflare Workers AI URL, or your own server"
                    ),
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
        text = tr("مفاتيح API (${config.activeKeys().size})", "API keys (${config.activeKeys().size})"),
        color = TextMain,
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.Bold
    )
    Text(
        text = tr(
            "يمكنك إضافة عدة مفاتيح. عند انتهاء حصة مفتاح (429) أو رفضه ينتقل المساعد تلقائياً إلى المفتاح التالي ثم إلى المزوّد الاحتياطي.",
            "You can add several keys. When a key runs out of quota (429) or is rejected, the assistant moves automatically to the next key, then to the backup provider."
        ),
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
            label = { Text(tr("أضف مفتاح API", "Add API key")) },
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
                        contentDescription = if (showNewKey) tr("إخفاء المفتاح", "Hide key") else tr("إظهار المفتاح", "Show key"),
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
            Text(tr("إضافة", "Add"), fontWeight = FontWeight.Bold)
        }
    }

    Spacer(Modifier.height(12.dp))

    // ---- Current model + connection test
    OutlinedTextField(
        value = config.model,
        onValueChange = { onChange(config.copy(model = it)) },
        label = { Text(tr("اسم الموديل الحالي", "Current model name")) },
        supportingText = {
            Text(
                text = if (config.kind == ProviderKind.GEMINI) {
                    tr("مثال: gemini-2.5-flash أو gemini-flash-latest", "Example: gemini-2.5-flash or gemini-flash-latest")
                } else {
                    tr(
                        "مثال: meta-llama/llama-3.3-70b-instruct:free أو @cf/meta/llama-3.1-8b-instruct",
                        "Example: meta-llama/llama-3.3-70b-instruct:free or @cf/meta/llama-3.1-8b-instruct"
                    )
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
                testOk = AiRouter.testSucceeded(result)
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
        Text(if (testing) tr("جارٍ الاختبار...", "Testing…") else tr("اختبار الاتصال", "Test connection"))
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
            text = tr("قائمة النماذج", "Model list"),
            color = TextMain,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = { modelsExpanded = !modelsExpanded }) {
            Text(if (modelsExpanded) tr("إخفاء", "Hide") else tr("عرض", "Show"), color = PrimaryGreen)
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
            Text(if (fetching) tr("جارٍ الجلب...", "Loading…") else tr("تحديث من المزوّد", "Refresh from provider"), color = PrimaryGreen)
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
                text = tr(
                    "تعذر جلب القائمة من المزوّد. تحقق من المفتاح والعنوان، أو اختر من القائمة المحفوظة.",
                    "Could not load the list from the provider. Check the key and the URL, or choose from the saved list."
                ),
                color = WarningYellow,
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 18.sp
            )
            Spacer(Modifier.height(6.dp))
        }
        if (all.isEmpty()) {
            Text(
                text = tr(
                    "لا توجد نماذج محفوظة لهذا المزوّد. اضغط «تحديث من المزوّد» أو اكتب اسم الموديل يدوياً بالأعلى.",
                    "There are no saved models for this provider. Tap “Refresh from provider” or type the model name above."
                ),
                color = TextDim,
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 18.sp
            )
        } else {
            OutlinedTextField(
                value = modelFilter,
                onValueChange = { modelFilter = it },
                label = { Text(tr("بحث في النماذج (${all.size})", "Search models (${all.size})")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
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
                text = tr("المفتاح ${index + 1} — ${entry.masked()}", "Key ${index + 1} — ${entry.masked()}"),
                color = TextMain,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            if (cooling) {
                val minutes = ((entry.exhaustedUntil - now) / 60_000L) + 1L
                Text(
                    text = tr("منتهي الحصة مؤقتاً — يعود بعد $minutes دقيقة", "Out of quota for now — back in $minutes min"),
                    color = WarningYellow,
                    style = MaterialTheme.typography.labelSmall
                )
            } else {
                Text(
                    text = tr("نشط", "Active"),
                    color = PrimaryGreen,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
        if (cooling) {
            TextButton(onClick = onReactivate) {
                Text(tr("إعادة تفعيل", "Reactivate"), color = TextDim, style = MaterialTheme.typography.labelSmall)
            }
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = tr("حذف المفتاح", "Delete key"),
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
                    text = tr("محدد ✓", "Selected ✓"),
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
                Text(if (selected) tr("محدد", "Selected") else tr("اختيار", "Choose"), color = if (selected) TextDim else PrimaryGreen)
            }
            TextButton(
                onClick = {
                    if (testing) return@TextButton
                    testing = true
                    result = null
                    scope.launch {
                        val r = onTest()
                        ok = AiRouter.testSucceeded(r)
                        result = r
                        testing = false
                    }
                },
                enabled = !testing,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
            ) {
                Text(if (testing) tr("جارٍ الاختبار...", "Testing…") else tr("اختبار الاتصال", "Test connection"), color = PrimaryGreen)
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
