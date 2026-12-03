package de.flown8tive.flowvault.notify.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import de.flown8tive.flowvault.notify.model.PairingTarget
import de.flown8tive.flowvault.notify.model.PairingUriParser
import de.flown8tive.flowvault.notify.ui.theme.FvColors
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal fun normalizePairingUrl(raw: String): String {
    val trimmed = raw.trim().trimEnd('/')
    if (trimmed.isEmpty()) return ""
    return if (trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)) {
        trimmed
    } else {
        "https://$trimmed"
    }
}

/**
 * Einhand-Kopplungsansicht:
 * Klare Wertpunkte oben; QR-Scanner mit Viewfinder, Taschenlampe und robuster Fehlerbehandlung
 * sowie manuelle Eingabe ergonomisch unten in Daumen-Reichweite.
 */
@Composable
fun PairingScreen(
    initialTarget: PairingTarget?,
    busy: Boolean,
    error: String?,
    onPair: (serverUrl: String, code: String, deviceName: String) -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var serverUrl by remember(initialTarget) { mutableStateOf(initialTarget?.serverUrl ?: "") }
    var code by remember(initialTarget) { mutableStateOf(initialTarget?.code ?: "") }
    var deviceName by remember { mutableStateOf(Build.MODEL ?: "Android") }
    var scannerOpen by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var qrFeedback by remember { mutableStateOf<String?>(null) }
    var manualOpen by remember(initialTarget) { mutableStateOf(initialTarget != null) }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCameraPermission = granted
        if (granted) scannerOpen = true
    }

    LaunchedEffect(initialTarget) {
        if (initialTarget != null) {
            onPair(initialTarget.serverUrl, initialTarget.code, deviceName)
        }
    }

    LaunchedEffect(qrFeedback) {
        if (qrFeedback != null) {
            delay(2_200)
            qrFeedback = null
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = FvColors.Bg) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // ─── Oberer Sichtbereich: Klare Vorteile ohne Framework-Jargon ───
            Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(FvColors.Accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.Shield, contentDescription = null, tint = Color.White)
                    }
                    Column {
                        Text("FlowVault Notify", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = FvColors.Text)
                        Text("Echtzeit-Schutz für deine n8n-Instanzen", style = MaterialTheme.typography.bodySmall, color = FvColors.AccentHi)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OnboardingBullet(
                        icon = Icons.Default.NotificationsActive,
                        title = "Sofort-Alarme",
                        detail = "Erhalte Ausfälle und steigende Fehlerquoten in Echtzeit auf dem Handy.",
                    )
                    OnboardingBullet(
                        icon = Icons.Default.Lock,
                        title = "E2E-Ursachenanalyse",
                        detail = "Diff- und KI-Diagnosen werden direkt auf deinem Gerät entschlüsselt.",
                    )
                    OnboardingBullet(
                        icon = Icons.Default.Fingerprint,
                        title = "Biometrisches Rollback",
                        detail = "Spiele fehlerhafte Workflows per Fingerabdruck auf die letzte stabile Version zurück.",
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(FvColors.Panel)
                        .border(1.dp, FvColors.Line, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                ) {
                    Text(
                        "Öffne in FlowVault Web „Einstellungen → Mobile App“ und scanne den dort angezeigten QR-Code.",
                        style = MaterialTheme.typography.bodySmall,
                        color = FvColors.Muted,
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            // ─── Untere Daumen-Zone (Scanner & manuelle Eingabe) ───
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (scannerOpen && hasCameraPermission) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(2.dp, FvColors.AccentHi, RoundedCornerShape(16.dp)),
                    ) {
                        QrCameraPreview(
                            torchEnabled = torchOn,
                            onFlashAvailability = { available -> hasFlash = available },
                            onCodeScanned = { raw ->
                                val parsed = PairingUriParser.parse(raw)
                                if (parsed != null) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    scannerOpen = false
                                    torchOn = false
                                    qrFeedback = null
                                    serverUrl = parsed.serverUrl
                                    code = parsed.code
                                    onPair(parsed.serverUrl, parsed.code, deviceName)
                                    true
                                } else {
                                    qrFeedback = "Kein FlowVault-QR-Code — bitte erneut halten."
                                    false
                                }
                            },
                        )

                        // Viewfinder-Ecken als optische Zielhilfe
                        ViewfinderOverlay(modifier = Modifier.align(Alignment.Center).size(152.dp))

                        if (hasFlash) {
                            Surface(
                                onClick = { torchOn = !torchOn },
                                shape = RoundedCornerShape(50),
                                color = if (torchOn) FvColors.Mod else FvColors.Sidebar.copy(alpha = 0.82f),
                                contentColor = if (torchOn) FvColors.Sidebar else FvColors.Text,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                                        contentDescription = if (torchOn) "Licht aus" else "Licht an",
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        if (torchOn) "Licht an" else "Licht",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }

                        qrFeedback?.let { fb ->
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(10.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(FvColors.Del.copy(alpha = 0.92f))
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            ) {
                                Text(
                                    fb,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            scannerOpen = false
                            torchOn = false
                            qrFeedback = null
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text("Scanner schließen")
                    }
                } else {
                    Button(
                        onClick = {
                            if (hasCameraPermission) scannerOpen = true
                            else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = FvColors.AccentStrong, contentColor = Color.White),
                    ) {
                        if (busy && !manualOpen) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(Modifier.width(10.dp))
                            Text("Kopple Gerät…", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        } else {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                            Spacer(Modifier.size(10.dp))
                            Text("QR-Code scannen", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                if (!error.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(FvColors.Del.copy(alpha = 0.14f))
                            .border(1.dp, FvColors.Del.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                    ) {
                        Text(error, color = Color(0xFFFF9B9E), style = MaterialTheme.typography.bodySmall)
                    }
                }

                TextButton(
                    onClick = { manualOpen = !manualOpen },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (manualOpen) "Manuelle Eingabe ausblenden" else "Oder Server-URL & Code manuell eingeben",
                        color = FvColors.Muted,
                    )
                }

                AnimatedVisibility(visible = manualOpen) {
                    val normalizedUrl = normalizePairingUrl(serverUrl)
                    val canSubmit = !busy && normalizedUrl.length > 8 && code.isNotBlank()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(FvColors.Panel)
                            .border(1.dp, FvColors.Line, RoundedCornerShape(14.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedTextField(
                            value = serverUrl,
                            onValueChange = { serverUrl = it },
                            label = { Text("FlowVault Server-URL") },
                            placeholder = { Text("https://flowvault.example.com") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = it },
                            label = { Text("Einmal-Kopplungscode") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = deviceName,
                            onValueChange = { deviceName = it },
                            label = { Text("Gerätename") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (canSubmit) onPair(normalizedUrl, code, deviceName)
                                },
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = { onPair(normalizedUrl, code, deviceName) },
                            enabled = canSubmit,
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = FvColors.AccentStrong, contentColor = Color.White),
                        ) {
                            if (busy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                            } else {
                                Text("Gerät koppeln", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingBullet(
    icon: ImageVector,
    title: String,
    detail: String,
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(FvColors.Panel)
                .border(1.dp, FvColors.Line, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = FvColors.AccentHi, modifier = Modifier.size(17.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = FvColors.Text)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = FvColors.Muted)
        }
    }
}

@Composable
private fun ViewfinderOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = 3.dp.toPx()
        val len = 24.dp.toPx()
        val color = FvColors.AccentHi
        val w = size.width
        val h = size.height
        // Oben links
        drawLine(color, Offset(0f, 0f), Offset(len, 0f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(0f, 0f), Offset(0f, len), strokeWidth = stroke, cap = StrokeCap.Round)
        // Oben rechts
        drawLine(color, Offset(w, 0f), Offset(w - len, 0f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(w, 0f), Offset(w, len), strokeWidth = stroke, cap = StrokeCap.Round)
        // Unten links
        drawLine(color, Offset(0f, h), Offset(len, h), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(0f, h), Offset(0f, h - len), strokeWidth = stroke, cap = StrokeCap.Round)
        // Unten rechts
        drawLine(color, Offset(w, h), Offset(w - len, h), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(w, h), Offset(w, h - len), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable
private fun QrCameraPreview(
    torchEnabled: Boolean,
    onFlashAvailability: (Boolean) -> Unit,
    onCodeScanned: (String) -> Boolean,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val reader = remember {
        MultiFormatReader().apply {
            setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)))
        }
    }
    val accepted = remember { AtomicBoolean(false) }
    val lastInvalidAt = remember { AtomicLong(0L) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    LaunchedEffect(boundCamera, torchEnabled) {
        val cam = boundCamera ?: return@LaunchedEffect
        if (cam.cameraInfo.hasFlashUnit()) {
            runCatching { cam.cameraControl.enableTorch(torchEnabled) }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            executor.shutdown()
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            val previewView = PreviewView(ctx)
            val providerFuture = ProcessCameraProvider.getInstance(ctx)
            providerFuture.addListener({
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val resolutionSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                    .build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(executor) { proxy: ImageProxy ->
                    if (!accepted.get()) {
                        decodeQr(proxy, reader)?.let { text ->
                            val now = System.currentTimeMillis()
                            if (PairingUriParser.parse(text) != null) {
                                if (accepted.compareAndSet(false, true)) {
                                    previewView.post {
                                        if (!onCodeScanned(text)) {
                                            accepted.set(false)
                                        }
                                    }
                                }
                            } else if (now - lastInvalidAt.get() > 1_800L) {
                                lastInvalidAt.set(now)
                                previewView.post { onCodeScanned(text) }
                            }
                        }
                    }
                    proxy.close()
                }
                runCatching {
                    provider.unbindAll()
                    val cam = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                    boundCamera = cam
                    onFlashAvailability(cam.cameraInfo.hasFlashUnit())
                }
            }, ContextCompat.getMainExecutor(ctx))
            previewView
        },
    )
}

private fun decodeQr(image: ImageProxy, reader: MultiFormatReader): String? {
    val plane = image.planes.firstOrNull() ?: return null
    val buffer = plane.buffer
    val bytes = ByteArray(buffer.remaining())
    buffer.get(bytes)
    val source = PlanarYUVLuminanceSource(
        bytes,
        plane.rowStride,
        image.height,
        0,
        0,
        image.width,
        image.height,
        false,
    )
    val bitmap = BinaryBitmap(HybridBinarizer(source))
    return runCatching { reader.decodeWithState(bitmap).text }.getOrNull().also { reader.reset() }
}
