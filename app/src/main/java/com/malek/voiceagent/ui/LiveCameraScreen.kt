package com.malek.voiceagent.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.malek.voiceagent.R
import com.malek.voiceagent.agent.AgentEngine
import com.malek.voiceagent.ai.ImagePart
import com.malek.voiceagent.ui.theme.Border
import com.malek.voiceagent.ui.theme.DangerRed
import com.malek.voiceagent.ui.theme.PrimaryDark
import com.malek.voiceagent.ui.theme.PrimaryGreen
import com.malek.voiceagent.ui.theme.SurfaceBg
import com.malek.voiceagent.ui.theme.SurfaceHigh
import com.malek.voiceagent.ui.theme.TextDim
import com.malek.voiceagent.ui.theme.TextMain
import com.malek.voiceagent.util.ImageUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

private const val LIVE_INTERVAL_MS = 3_500L

/**
 * Live camera: shows the camera preview, takes frames (on demand or every few
 * seconds in live mode), sends them to the vision model and speaks the answer.
 */
@Composable
fun LiveCameraScreen(engine: AgentEngine, onClose: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }
    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    val busy by engine.busy.collectAsStateWithLifecycle()
    val engineStatus by engine.status.collectAsStateWithLifecycle()
    val messages by engine.messages.collectAsStateWithLifecycle()
    val lastReply = messages.lastOrNull { !it.fromUser && !it.isError }?.text.orEmpty()
    val lastError = messages.lastOrNull()?.takeIf { it.isError }?.text

    var live by remember { mutableStateOf(false) }
    var question by rememberSaveable { mutableStateOf("") }
    var cameraReady by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var captureStatus by remember { mutableStateOf("") }

    BackHandler(onBack = onClose)

    val previewView = remember { PreviewView(context) }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }

    DisposableEffect(hasPermission, lifecycleOwner) {
        var provider: ProcessCameraProvider? = null
        val future = if (hasPermission) ProcessCameraProvider.getInstance(context) else null
        val listener = Runnable {
            try {
                val p = future?.get() ?: return@Runnable
                provider = p
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                p.unbindAll()
                p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
                cameraReady = true
                cameraError = null
            } catch (e: Exception) {
                cameraError = "تعذر تشغيل الكاميرا: ${e.message ?: "خطأ غير معروف"}"
            }
        }
        future?.addListener(listener, ContextCompat.getMainExecutor(context))
        onDispose {
            live = false
            cameraReady = false
            try {
                provider?.unbindAll()
                if (future != null && future.isDone) future.get().unbindAll()
            } catch (e: Exception) {
                // Ignore release errors.
            }
        }
    }

    val currentQuestion by rememberUpdatedState(question)
    LaunchedEffect(live, cameraReady) {
        if (!live) return@LaunchedEffect
        while (isActive) {
            if (cameraReady && !engine.busy.value) {
                captureStatus = "جارٍ التقاط صورة..."
                val part = captureFrame(context, imageCapture)
                captureStatus = ""
                if (part != null) {
                    engine.analyzeImage(
                        image = part,
                        question = currentQuestion.ifBlank { AgentEngine.DEFAULT_VISION_QUESTION },
                        label = "الكاميرا المباشرة"
                    )
                } else {
                    captureStatus = "تعذر التقاط صورة من الكاميرا."
                }
            }
            delay(LIVE_INTERVAL_MS)
        }
    }

    val scope = rememberCoroutineScope()
    fun captureOnce() {
        if (engine.busy.value) return
        scope.launch {
            captureStatus = "جارٍ التقاط صورة..."
            val part = captureFrame(context, imageCapture)
            captureStatus = ""
            if (part != null) {
                engine.analyzeImage(
                    image = part,
                    question = question.ifBlank { AgentEngine.DEFAULT_VISION_QUESTION },
                    label = "الكاميرا"
                )
            } else {
                captureStatus = "تعذر التقاط صورة من الكاميرا."
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (hasPermission) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(28.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_camera),
                    contentDescription = null,
                    tint = TextDim,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "نحتاج إذن الكاميرا لرؤية ما أمامك ووصفه لك صوتياً.",
                    color = TextMain,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryGreen, contentColor = PrimaryDark)
                ) {
                    Text("منح إذن الكاميرا", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Top bar
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Color(0xB3000000))
                .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "الكاميرا المباشرة",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = if (live) "الرؤية المباشرة مفعّلة — يصف لك ما يراه" else "التقط صورة واسأل، أو فعّل الرؤية المباشرة",
                    color = TextDim,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = Color.White)
            }
        }

        // Bottom panel
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color(0xE60B0F14))
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp)
        ) {
            if (lastReply.isNotBlank()) {
                Text(
                    text = lastReply,
                    color = TextMain,
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = 22.sp,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
            }
            val statusText = when {
                engineStatus.isNotBlank() -> engineStatus
                captureStatus.isNotBlank() -> captureStatus
                cameraError != null -> cameraError.orEmpty()
                lastError != null -> lastError.orEmpty()
                busy -> "جارٍ العمل..."
                else -> ""
            }
            if (statusText.isNotBlank()) {
                Text(
                    text = statusText,
                    color = if (cameraError != null || lastError != null) DangerRed else TextDim,
                    style = MaterialTheme.typography.bodySmall,
                    lineHeight = 18.sp
                )
                Spacer(Modifier.height(6.dp))
            }
            OutlinedTextField(
                value = question,
                onValueChange = { question = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        text = "اسأل عن الصورة... مثال: ما هذا؟ أو اقرأ النص",
                        color = TextDim,
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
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
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { captureOnce() },
                    enabled = hasPermission && cameraReady && !busy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryGreen, contentColor = PrimaryDark)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_camera),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("التقاط وسؤال", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = { live = !live },
                    enabled = hasPermission && cameraReady,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (live) DangerRed else SurfaceHigh,
                        contentColor = Color.White
                    )
                ) {
                    Text(
                        text = if (live) "إيقاف الرؤية المباشرة" else "تشغيل الرؤية المباشرة",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/** Takes one in-memory JPEG frame and turns it into a small vision part. */
private suspend fun captureFrame(context: Context, imageCapture: ImageCapture): ImagePart? =
    suspendCancellableCoroutine { cont ->
        try {
            imageCapture.takePicture(
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val part = try {
                            val buffer = image.planes[0].buffer
                            val bytes = ByteArray(buffer.remaining())
                            buffer.get(bytes)
                            ImageUtils.fromJpegBytes(
                                bytes = bytes,
                                rotationDegrees = image.imageInfo.rotationDegrees,
                                maxDim = 1024,
                                quality = 72
                            )
                        } catch (e: Exception) {
                            null
                        } finally {
                            image.close()
                        }
                        if (cont.isActive) cont.resume(part)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            )
        } catch (e: Exception) {
            if (cont.isActive) cont.resume(null)
        }
    }
