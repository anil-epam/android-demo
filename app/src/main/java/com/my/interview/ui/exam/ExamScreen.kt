package com.my.interview.ui.exam

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.my.interview.ExamApp
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.content.IntentCompat
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import com.my.interview.camera.CameraSource
import com.my.interview.camera.UsbCamera
import com.my.interview.camera.UsbDevices
import com.my.interview.data.model.CaptureMode
import com.my.interview.data.settings.ImageSettings
import com.my.interview.input.HeadsetKeys
import com.serenegiant.widget.AspectRatioTextureView
import com.my.interview.camera.PhoneCamera
import com.my.interview.data.model.ModelKey
import com.my.interview.data.model.ModelMode
import com.my.interview.data.settings.AppSettings
import com.my.interview.domain.ParsedAnswer
import com.my.interview.ui.theme.AnswerColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val ButtonSize = 64.dp

@Composable
fun ExamScreen(vm: ExamViewModel) {
    val context = LocalContext.current
    val store = (context.applicationContext as ExamApp).container.settingsStore
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by store.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val autoRunning by vm.autoRunning.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasPermission = it }
    LaunchedEffect(Unit) { if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA) }

    // ---- which camera: the USB webcam when it is plugged in and wanted, otherwise the phone's own
    val phoneCamera = remember { PhoneCamera(context) }
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    val usbDevice by rememberUsbVideoDevice()
    var usbFailedKey by remember { mutableStateOf<String?>(null) }
    val usbKey = usbDevice?.let { UsbDevices.key(it) }
    val currentUsbKey by rememberUpdatedState(usbKey)
    val usbCamera = remember {
        UsbCamera(
            context,
            object : UsbCamera.Listener {
                override fun onOpened(deviceName: String) {
                    Toast.makeText(context, "Using $deviceName", Toast.LENGTH_SHORT).show()
                }

                override fun onFailed(message: String) {
                    usbFailedKey = currentUsbKey
                    Toast.makeText(context, "$message - using the phone camera", Toast.LENGTH_LONG).show()
                }
            },
        )
    }
    val usbFailed = usbKey != null && usbKey == usbFailedKey
    val useUsb = hasPermission && settings.preferExternalCamera && usbDevice != null && !usbFailed
    val activeCamera: CameraSource = if (useUsb) usbCamera else phoneCamera
    val cameraLabel = when {
        useUsb -> usbDevice?.let { "USB: ${UsbDevices.displayName(it)}" } ?: "USB camera"
        !settings.preferExternalCamera -> "Phone camera"
        usbFailed -> "Phone camera (USB camera failed)"
        else -> "Phone camera (no USB camera found)"
    }

    DisposableEffect(hasPermission, owner, useUsb) {
        if (hasPermission && !useUsb) phoneCamera.bind(owner, previewView)
        onDispose { phoneCamera.unbind() }
    }

    // ---- how a photo is started: button or headset (manual mode) or the timer (automatic mode)
    val isAuto = settings.captureMode == CaptureMode.AUTO
    val latestCamera by rememberUpdatedState(activeCamera)
    val takePhoto: suspend (ImageSettings) -> ByteArray? = { image -> latestCamera.capture(image.sizePx, image.jpegQuality) }

    DisposableEffect(Unit) { onDispose { vm.setAuto(false) } }
    LaunchedEffect(isAuto) { if (!isAuto) vm.setAuto(false) }
    LaunchedEffect(autoRunning, isAuto, hasPermission, settings.autoIntervalSec) {
        if (autoRunning && isAuto && hasPermission) {
            while (true) {
                vm.triggerFromTimer(takePhoto)
                delay(settings.autoIntervalSec * 1000L)
            }
        }
    }

    val latestTrigger by rememberUpdatedState({ vm.trigger(takePhoto) })
    DisposableEffect(isAuto, hasPermission) {
        if (!isAuto && hasPermission) {
            val headset = HeadsetKeys(context) { latestTrigger() }
            headset.start()
            onDispose { headset.stop() }
        } else {
            onDispose { }
        }
    }

    var detailTile by remember { mutableStateOf<TileState?>(null) }
    var webPopupKey by remember { mutableStateOf<ModelKey?>(null) }
    var showImageDetail by remember { mutableStateOf(false) }
    val webHost = (context.applicationContext as ExamApp).container.webHost
    val stripHeight = (LocalConfiguration.current.screenHeightDp * 0.27f).dp

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            TopArea(state, onAnswerClick = { showImageDetail = true })
            TilesArea(
                state = state,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                onTileClick = { tile ->
                    if (tile.mode == ModelMode.UI) {
                        if (webHost.webViewFor(tile.key) != null) webPopupKey = tile.key
                        else Toast.makeText(context, "The web page is not loaded yet", Toast.LENGTH_SHORT).show()
                    } else {
                        detailTile = tile
                    }
                },
            )
            CameraStrip(
                modifier = Modifier.fillMaxWidth().height(stripHeight).padding(horizontal = 12.dp, vertical = 8.dp),
                hasPermission = hasPermission,
                onGrant = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onZoom = activeCamera::zoomBy,
                label = cameraLabel,
                preferExternal = settings.preferExternalCamera,
                onToggleExternal = {
                    usbFailedKey = null
                    scope.launch { store.setPreferExternalCamera(!settings.preferExternalCamera) }
                },
                autoMode = isAuto,
                autoRunning = autoRunning,
                onAutoToggle = { vm.setAuto(!autoRunning) },
            ) {
                if (useUsb) {
                    UsbPreview(usbCamera, Modifier.fillMaxSize())
                } else {
                    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                }
            }
        }

        CaptureButton(
            running = state.running,
            enabled = hasPermission && !isAuto,
            startX = settings.floatingX,
            startY = settings.floatingY,
            onMoved = { x, y -> scope.launch { store.setFloatingPosition(x, y) } },
            onTap = { vm.trigger(takePhoto) },
        )
    }

    webPopupKey?.let { key -> WebPopup(webHost, key) { webPopupKey = null } }

    if (showImageDetail) {
        ImageResponseDialog(text = state.imageDetail, onClose = { showImageDetail = false })
    }

    detailTile?.let { tile ->
        AlertDialog(
            onDismissRequest = { detailTile = null },
            title = { Text(tile.key.displayName) },
            text = {
                Text(
                    tile.detail ?: "No reply yet.",
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = { TextButton(onClick = { detailTile = null }) { Text("Close") } },
        )
    }
}

/** The USB webcam that is plugged in right now (null when none). Updates when it is plugged in or pulled out. */
@Composable
private fun rememberUsbVideoDevice(): State<UsbDevice?> {
    val context = LocalContext.current
    val device = remember { mutableStateOf(UsbDevices.findVideoDevice(context)) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val changed = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                val leaving = if (intent.action == UsbManager.ACTION_USB_DEVICE_DETACHED) changed else null
                device.value = UsbDevices.findVideoDevice(c, exclude = leaving)
            }
        }
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return device
}

@Composable
private fun UsbPreview(camera: UsbCamera, modifier: Modifier = Modifier) {
    DisposableEffect(camera) {
        camera.start()
        onDispose { camera.stop() }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            FrameLayout(ctx).apply {
                val textureView = AspectRatioTextureView(ctx)
                addView(textureView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
                camera.attach(textureView)
            }
        },
    )
}

// ---------------------------------------------------------------- top area

@Composable
private fun TopArea(state: ExamUiState, onAnswerClick: () -> Unit) {
    val dark = isSystemInDarkTheme()
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val status = state.questionStatus
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (status != null && !state.imageFailed && state.running) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            }
            Text(
                text = when {
                    status != null -> status
                    state.questionLine.isNotEmpty() -> state.questionLine
                    else -> "Take a photo of a question to start"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = when {
                    state.imageFailed -> MaterialTheme.colorScheme.error
                    status == null && state.questionLine.isEmpty() -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        AnswerBar(state, dark, onAnswerClick)
    }
}

/** Shows exactly what the image-read model replied, so a bad prompt or a cut-off photo can be spotted. */
@Composable
private fun ImageResponseDialog(text: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val shown = text ?: "No response yet. Take a photo first."
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Image read response") },
        text = {
            Text(
                shown,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        dismissButton = {
            if (text != null) {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Image read response", text))
                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy") }
            }
        },
    )
}

@Composable
private fun AnswerBar(state: ExamUiState, dark: Boolean, onClick: () -> Unit) {
    val answer = state.imageAnswer
    val shape = MaterialTheme.shapes.medium
    val base = Modifier.fillMaxWidth().height(56.dp).clip(shape).clickable(onClick = onClick)
    when {
        state.imageFailed -> Box(base.background(AnswerColors.violet(dark)), contentAlignment = Alignment.Center) {
            Text("Image read failed", color = AnswerColors.textOn(AnswerColors.violet(dark)), fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        answer is ParsedAnswer.Letters -> Box(base.background(AnswerColors.brush(answer, dark)), contentAlignment = Alignment.Center) {
            Text(answer.label, color = AnswerColors.textOn(answer, dark), fontWeight = FontWeight.Bold, fontSize = 28.sp)
        }
        answer is ParsedAnswer.LongText -> Box(
            base.background(MaterialTheme.colorScheme.surface).padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(answer.text, color = Color(0xFFD32F2F), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        else -> Box(base.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Text("-", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 24.sp)
        }
    }
}

// ---------------------------------------------------------------- tiles

@Composable
private fun TilesArea(state: ExamUiState, modifier: Modifier, onTileClick: (TileState) -> Unit) {
    val tiles = state.tiles
    val gap = 8.dp
    fun tile(t: TileState, m: Modifier) = @Composable { ModelTile(t, state.imageFailed, { onTileClick(t) }, m) }

    Box(modifier = modifier.padding(horizontal = 12.dp)) {
        when (tiles.size) {
            0 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No models selected - set up in Home > Configurations",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp),
                )
            }
            1 -> tile(tiles[0], Modifier.fillMaxSize())()
            2 -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                tile(tiles[0], Modifier.weight(1f).fillMaxSize())()
                tile(tiles[1], Modifier.weight(1f).fillMaxSize())()
            }
            3 -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                tile(tiles[0], Modifier.weight(1f).fillMaxWidth())()
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    tile(tiles[1], Modifier.weight(1f).fillMaxSize())()
                    tile(tiles[2], Modifier.weight(1f).fillMaxSize())()
                }
            }
            else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                tiles.take(4).chunked(2).forEach { row ->
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEach { tile(it, Modifier.weight(1f).fillMaxSize())() }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelTile(tile: TileState, imageFailed: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val dark = isSystemInDarkTheme()
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large

    // Seconds count up while waiting and stay frozen afterwards.
    val now by produceState(initialValue = System.currentTimeMillis(), tile.status, tile.startedAt) {
        while (tile.status == TileStatus.WAITING) {
            value = System.currentTimeMillis()
            delay(200)
        }
    }
    val seconds = when (tile.status) {
        TileStatus.WAITING -> (now - tile.startedAt).coerceAtLeast(0) / 1000.0
        TileStatus.DONE, TileStatus.FAILED -> (tile.finishedAt - tile.startedAt).coerceAtLeast(0) / 1000.0
        TileStatus.IDLE -> null
    }

    val answer = tile.answer
    val look: TileLook = when {
        imageFailed -> TileLook(SolidColor(AnswerColors.violet(dark)), AnswerColors.textOn(AnswerColors.violet(dark)), "", "Image read failed")
        tile.status == TileStatus.IDLE -> TileLook(SolidColor(colors.surface), colors.onSurface, "", "Ready")
        tile.status == TileStatus.WAITING ->
            TileLook(SolidColor(AnswerColors.waiting(dark)), AnswerColors.textOn(AnswerColors.waiting(dark)), tile.statusText, "")
        tile.status == TileStatus.FAILED ->
            TileLook(SolidColor(AnswerColors.failed(dark)), AnswerColors.textOn(AnswerColors.failed(dark)), "Failed", "")
        answer is ParsedAnswer.Letters -> {
            // 3+ letters: show all of them as text, colour only the first two.
            TileLook(AnswerColors.brush(answer, dark), AnswerColors.textOn(answer, dark), "Done", answer.label)
        }
        answer is ParsedAnswer.LongText ->
            TileLook(SolidColor(AnswerColors.violet(dark)), AnswerColors.textOn(AnswerColors.violet(dark)), "Done", answer.text)
        else -> TileLook(SolidColor(AnswerColors.failed(dark)), AnswerColors.textOn(AnswerColors.failed(dark)), "Failed", "")
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(look.brush)
            .then(if (tile.status == TileStatus.IDLE && !imageFailed) Modifier.border(1.dp, colors.outline, shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        Row(modifier = Modifier.align(Alignment.TopStart), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (tile.mode == ModelMode.UI) Icons.Rounded.Language else Icons.Rounded.Cloud,
                contentDescription = if (tile.mode == ModelMode.UI) "Web mode" else "API mode",
                tint = look.text,
                modifier = Modifier.size(16.dp),
            )
            Text(
                tile.key.displayName,
                color = look.text,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        val statusLine = listOfNotNull(look.status.ifEmpty { null }, seconds?.let { "%.1f s".format(it) }).joinToString(" - ")
        if (statusLine.isNotEmpty()) {
            Text(
                statusLine,
                color = look.text.copy(alpha = 0.85f),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }
        val isLetters = answer is ParsedAnswer.Letters && tile.status == TileStatus.DONE && !imageFailed
        Text(
            look.centre,
            color = look.text,
            fontWeight = FontWeight.Bold,
            fontSize = if (isLetters) 44.sp else 15.sp,
            textAlign = TextAlign.Center,
            maxLines = if (isLetters) 1 else 5,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.Center).padding(top = 12.dp),
        )
    }
}

private data class TileLook(val brush: Brush, val text: Color, val status: String, val centre: String)

// ---------------------------------------------------------------- camera

@Composable
private fun CameraStrip(
    modifier: Modifier,
    hasPermission: Boolean,
    onGrant: () -> Unit,
    onZoom: (Float) -> Unit,
    label: String,
    preferExternal: Boolean,
    onToggleExternal: () -> Unit,
    autoMode: Boolean,
    autoRunning: Boolean,
    onAutoToggle: () -> Unit,
    preview: @Composable () -> Unit,
) {
    Box(modifier = modifier.clip(MaterialTheme.shapes.large).background(Color.Black)) {
        if (hasPermission) {
            preview()
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) onZoom(zoom) }
                },
            )
            StripChip(label, Modifier.align(Alignment.BottomStart).padding(8.dp))
            StripChip(
                if (preferExternal) "USB first" else "Phone only",
                Modifier.align(Alignment.BottomEnd).padding(8.dp),
                onClick = onToggleExternal,
            )
            if (autoMode) {
                StripChip(
                    if (autoRunning) "Stop auto" else "Start auto",
                    Modifier.align(Alignment.TopEnd).padding(8.dp),
                    onClick = onAutoToggle,
                    highlighted = autoRunning,
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Camera permission is required", color = Color.White)
                Button(onClick = onGrant, modifier = Modifier.padding(top = 8.dp)) { Text("Grant") }
            }
        }
    }
}

@Composable
private fun StripChip(text: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, highlighted: Boolean = false) {
    Surface(
        color = if (highlighted) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.6f),
        shape = MaterialTheme.shapes.small,
        modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Text(
            text,
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun CaptureButton(
    running: Boolean,
    enabled: Boolean,
    startX: Float,
    startY: Float,
    onMoved: (Float, Float) -> Unit,
    onTap: () -> Unit,
) {
    var area by remember { mutableStateOf(IntSize.Zero) }
    var fx by remember { mutableFloatStateOf(startX) }
    var fy by remember { mutableFloatStateOf(startY) }
    // The saved position arrives a moment after the screen opens.
    LaunchedEffect(startX, startY) { fx = startX; fy = startY }

    val buttonPx = with(LocalDensity.current) { ButtonSize.toPx() }
    val rangeX = (area.width - buttonPx).coerceAtLeast(1f)
    val rangeY = (area.height - buttonPx).coerceAtLeast(1f)

    Box(modifier = Modifier.fillMaxSize().onSizeChanged { area = it }) {
        Box(
            modifier = Modifier
                .offset { IntOffset((fx * rangeX).roundToInt(), (fy * rangeY).roundToInt()) }
                .size(ButtonSize)
                .shadow(8.dp, CircleShape)
                .clip(CircleShape)
                .background(if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                .pointerInput(rangeX, rangeY) {
                    detectDragGestures(onDragEnd = { onMoved(fx, fy) }) { change, drag ->
                        change.consume()
                        fx = (fx + drag.x / rangeX).coerceIn(0f, 1f)
                        fy = (fy + drag.y / rangeY).coerceIn(0f, 1f)
                    }
                }
                .pointerInput(enabled) {
                    detectTapGestures(onTap = { if (enabled) onTap() })
                },
            contentAlignment = Alignment.Center,
        ) {
            if (running) {
                CircularProgressIndicator(
                    modifier = Modifier.size(ButtonSize - 8.dp),
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f),
                    strokeWidth = 3.dp,
                )
            }
            Icon(
                Icons.Rounded.CameraAlt,
                contentDescription = "Take photo",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}
