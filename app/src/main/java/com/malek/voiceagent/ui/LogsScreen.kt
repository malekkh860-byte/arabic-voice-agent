package com.malek.voiceagent.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.malek.voiceagent.core.LogEntry
import com.malek.voiceagent.core.LogStore
import com.malek.voiceagent.ui.theme.Border
import com.malek.voiceagent.ui.theme.DangerRed
import com.malek.voiceagent.ui.theme.GreenContainer
import com.malek.voiceagent.ui.theme.PrimaryGreen
import com.malek.voiceagent.ui.theme.SurfaceBg
import com.malek.voiceagent.ui.theme.TextDim
import com.malek.voiceagent.ui.theme.TextMain
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LogsScreen(logStore: LogStore) {
    val entries by logStore.entries.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("سجل العمليات", "Action log"), tr("كل إجراء نفّذه المساعد ونتيجته", "Every action the assistant ran and its result")) {
            if (entries.isNotEmpty()) {
                IconButton(onClick = { logStore.clear() }) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = tr("مسح السجل", "Clear log"),
                        tint = TextDim
                    )
                }
            }
        }
        if (entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = tr("لا توجد عمليات بعد. جرّب أمراً صوتياً من تبويب المحادثة.", "No actions yet. Try a voice command from the Chat tab."),
                    color = TextDim,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(entries, key = { it.id }) { entry -> LogRow(entry) }
            }
        }
    }
}

@Composable
private fun LogRow(entry: LogEntry) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceBg)
            .border(1.dp, Border, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = if (entry.ok) Icons.Default.CheckCircle else Icons.Default.Warning,
            contentDescription = if (entry.ok) tr("نجحت", "Succeeded") else tr("فشلت", "Failed"),
            tint = if (entry.ok) PrimaryGreen else DangerRed,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(GreenContainer)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = kindLabel(entry.kind),
                        color = PrimaryGreen,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = formatTime(entry.time),
                    color = TextDim,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Spacer(Modifier.size(5.dp))
            Text(
                text = entry.description,
                color = TextMain,
                style = MaterialTheme.typography.bodyMedium,
                lineHeight = 21.sp
            )
        }
    }
}

@Composable
private fun kindLabel(kind: String): String = when (kind) {
    "tap" -> tr("نقر", "Tap")
    "type_text" -> tr("كتابة", "Type")
    "scroll" -> tr("تمرير", "Scroll")
    "open_app" -> tr("فتح تطبيق", "Open app")
    "press_back" -> tr("زر الرجوع", "Back")
    "press_home" -> tr("زر الرئيسية", "Home")
    "toggle_setting" -> tr("إعداد", "Setting")
    "ai" -> tr("ذكاء اصطناعي", "AI")
    "vision" -> tr("رؤية", "Vision")
    "safety" -> tr("أمان", "Safety")
    "guard" -> tr("حماية", "Guard")
    "user" -> tr("طلبك", "Request")
    "wake" -> tr("كلمة التنبيه", "Wake word")
    else -> kind
}

private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

private fun formatTime(time: Long): String = timeFormat.format(Date(time))
