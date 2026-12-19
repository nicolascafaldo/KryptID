package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.view.OrientationEventListener
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import java.util.concurrent.TimeUnit
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.graphics.scale
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.theme.LightInk
import com.example.ui.theme.MarathonCobalt
import com.example.ui.theme.MarathonVolt
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * Full-screen in-app CameraX card photo capture stage for Step 1 (FRONT) and Step 2 (BACK).
 * Supports seamless portrait & landscape rotation without losing camera state, updates
 * ImageCapture targetRotation live via OrientationEventListener, frames an ISO/IEC 7810 ID-1
 * card reticle, and provides Photo Picker, Skip Back, .pkpass import, and manual entry fallbacks.
 */
@Composable
fun CardCaptureCameraStage(
    isCapturingBack: Boolean,
    onCapturedBitmap: (Bitmap) -> Unit,
    onSkipBack: () -> Unit,
    onRetakeFront: () -> Unit,
    onManualEntry: () -> Unit,
    onImportFile: () -> Unit,
    onCancel: () -> Unit,
    onCapturedFrames: ((List<Bitmap>) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequestedOnce by remember { mutableStateOf(false) }
    var isTakingPhoto by remember { mutableStateOf(false) }
    var antiGlareBurstEnabled by remember { mutableStateOf(false) }
    var burstFrameProgress by remember { mutableIntStateOf(0) }
    var captureError by remember { mutableStateOf<String?>(null) }
    var previewBounds by remember { mutableStateOf<ComposeRect?>(null) }
    var reticleBounds by remember { mutableStateOf<ComposeRect?>(null) }

    fun deliverCapturedFrames(frames: List<Bitmap>) {
        if (frames.isEmpty()) return
        if (onCapturedFrames != null) {
            onCapturedFrames(frames)
        } else {
            onCapturedBitmap(frames.first())
            frames.drop(1).forEach { runCatching { if (!it.isRecycled) it.recycle() } }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionRequestedOnce = true
    }

    // Automatically request camera permission the moment OPTIONS -> ADD CARD opens
    LaunchedEffect(Unit) {
        if (!hasCameraPermission && !permissionRequestedOnce) {
            permissionRequestedOnce = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            isTakingPhoto = true
            captureError = null
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { decodeScaledSoftwareBitmap(context, uri) }
                isTakingPhoto = false
                if (bmp != null) {
                    deliverCapturedFrames(listOf(bmp))
                } else {
                    captureError = "Could not load selected photo. Try again."
                }
            }
        }
    }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .build()
    }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    val captureExecutor = remember { Executors.newSingleThreadExecutor() }

    // Keep ImageCapture targetRotation synced dynamically with device orientation so landscape & portrait photos stay upright
    DisposableEffect(context, imageCapture) {
        val orientationListener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                imageCapture.targetRotation = when (orientation) {
                    in 45..134 -> Surface.ROTATION_270
                    in 135..224 -> Surface.ROTATION_180
                    in 225..314 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
            }
        }
        if (orientationListener.canDetectOrientation()) {
            orientationListener.enable()
        }
        onDispose {
            orientationListener.disable()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { captureExecutor.shutdown() }
        }
    }

    suspend fun captureSingleFrame(
        snapPreview: ComposeRect?,
        snapReticle: ComposeRect?
    ): Pair<Bitmap?, String?> = suspendCancellableCoroutine { cont ->
        imageCapture.takePicture(
            captureExecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val decodedResult = decodeImageProxyToScaledBitmap(image)
                    image.close()
                    val croppedBmp = decodedResult?.let { (rawBmp, usedViewPortCrop) ->
                        cropBitmapStrictlyToCardReticle(rawBmp, snapPreview, snapReticle, usedViewPortCrop)
                    }
                    if (cont.isActive) {
                        cont.resume(croppedBmp to if (croppedBmp == null) "Could not process photo. Please retake." else null)
                    } else {
                        croppedBmp?.let { runCatching { if (!it.isRecycled) it.recycle() } }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    if (cont.isActive) {
                        cont.resume(null to (exception.message ?: "Photo capture failed."))
                    }
                }
            }
        )
    }

    fun triggerShutter() {
        if (!hasCameraPermission || isTakingPhoto) return
        isTakingPhoto = true
        captureError = null
        val snapPreview = previewBounds
        val snapReticle = reticleBounds
        val targetCount = if (antiGlareBurstEnabled && onCapturedFrames != null) 3 else 1

        scope.launch {
            val captured = mutableListOf<Bitmap>()
            var lastError: String? = null
            try {
                for (i in 1..targetCount) {
                    burstFrameProgress = if (targetCount > 1) i else 0
                    val (bmp, err) = captureSingleFrame(snapPreview, snapReticle)
                    if (bmp != null) {
                        captured += bmp
                    } else if (err != null) {
                        lastError = err
                    }
                    if (i < targetCount) {
                        delay(190L)
                    }
                }
            } finally {
                burstFrameProgress = 0
                isTakingPhoto = false
            }

            if (captured.isNotEmpty()) {
                deliverCapturedFrames(captured)
            } else {
                captureError = lastError ?: "Could not process photo. Please retake."
            }
        }
    }

    fun launchPhotoPicker() {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0D12))
    ) {
        val isLandscape = maxWidth > maxHeight

        // Live CameraX Preview bound via UseCaseGroup + PreviewView.viewPort so ImageCapture FOV matches PreviewView 1:1!
        if (hasCameraPermission) {
            AndroidView(
                factory = { ctx ->
                    val previewView = PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }
                    val providerFuture = ProcessCameraProvider.getInstance(ctx)
                    fun bindCameraWithViewPort(pv: PreviewView) {
                        providerFuture.addListener({
                            runCatching {
                                val cameraProvider = providerFuture.get()
                                val preview = Preview.Builder().build().also {
                                    it.surfaceProvider = pv.surfaceProvider
                                }
                                val groupBuilder = UseCaseGroup.Builder()
                                    .addUseCase(preview)
                                    .addUseCase(imageCapture)
                                pv.viewPort?.let { groupBuilder.setViewPort(it) }
                                cameraProvider.unbindAll()
                                val cam = cameraProvider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    groupBuilder.build()
                                )
                                boundCamera = cam
                                // Immediately focus & meter exposure right on the card reticle center for tack-sharp text!
                                if (pv.width > 0 && pv.height > 0) {
                                    val centerPt = pv.meteringPointFactory.createPoint(pv.width * 0.5f, pv.height * 0.5f)
                                    val focusAction = FocusMeteringAction.Builder(
                                        centerPt,
                                        FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                                    ).setAutoCancelDuration(4, TimeUnit.SECONDS).build()
                                    cam.cameraControl.startFocusAndMetering(focusAction)
                                }
                            }.onFailure { err ->
                                captureError = "Camera unavailable: ${err.localizedMessage ?: "check device camera"}"
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                    }
                    previewView.setOnTouchListener { v, event ->
                        if (event.action == android.view.MotionEvent.ACTION_UP) {
                            val cam = boundCamera
                            if (cam != null && v.width > 0 && v.height > 0) {
                                val pt = previewView.meteringPointFactory.createPoint(event.x, event.y)
                                val action = FocusMeteringAction.Builder(
                                    pt,
                                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                                ).setAutoCancelDuration(4, TimeUnit.SECONDS).build()
                                cam.cameraControl.startFocusAndMetering(action)
                            }
                            v.performClick()
                        }
                        true
                    }
                    previewView.post { bindCameraWithViewPort(previewView) }
                    previewView.addOnLayoutChangeListener { v, l, t, r, b, oldL, oldT, oldR, oldB ->
                        val oldW = oldR - oldL
                        val oldH = oldB - oldT
                        val newW = r - l
                        val newH = b - t
                        // Re-sync ViewPort when screen rotates between portrait and landscape
                        if (oldW > 0 && oldH > 0 && ((oldW > oldH) != (newW > newH))) {
                            v.post { bindCameraWithViewPort(previewView) }
                        }
                    }
                    previewView
                },
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coords -> previewBounds = coords.boundsInRoot() }
            )

            // Dark translucent viewfinder scrim OUTSIDE the card reticle cutout so ONLY the card interior is highlighted!
            val pBounds = previewBounds
            val rBounds = reticleBounds
            if (pBounds != null && rBounds != null && rBounds.width > 10f && rBounds.height > 10f) {
                val accentBorderColor = if (isCapturingBack) MarathonCobalt else MarathonVolt
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                ) {
                    val cutLeft = (rBounds.left - pBounds.left).coerceIn(0f, size.width)
                    val cutTop = (rBounds.top - pBounds.top).coerceIn(0f, size.height)
                    val cutW = rBounds.width.coerceAtMost(size.width - cutLeft)
                    val cutH = rBounds.height.coerceAtMost(size.height - cutTop)
                    val cornerPx = 18.dp.toPx()

                    drawRect(color = Color(0xB30B0D12))
                    drawRoundRect(
                        color = Color.Transparent,
                        topLeft = Offset(cutLeft, cutTop),
                        size = Size(cutW, cutH),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        blendMode = BlendMode.Clear
                    )

                    // Precision corner viewfinder brackets
                    val bLen = minOf(cutW, cutH) * 0.14f
                    val bStroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                    val cutRight = cutLeft + cutW
                    val cutBottom = cutTop + cutH
                    drawLine(accentBorderColor, Offset(cutLeft, cutTop + bLen), Offset(cutLeft, cutTop), strokeWidth = bStroke.width, cap = StrokeCap.Round)
                    drawLine(accentBorderColor, Offset(cutLeft, cutTop), Offset(cutLeft + bLen, cutTop), strokeWidth = bStroke.width, cap = StrokeCap.Round)
                    drawLine(accentBorderColor, Offset(cutRight - bLen, cutTop), Offset(cutRight, cutTop), strokeWidth = bStroke.width, cap = StrokeCap.Round)
                    drawLine(accentBorderColor, Offset(cutRight, cutTop), Offset(cutRight, cutTop + bLen), strokeWidth = bStroke.width, cap = StrokeCap.Round)
                    drawLine(accentBorderColor, Offset(cutLeft, cutBottom - bLen), Offset(cutLeft, cutBottom), strokeWidth = bStroke.width, cap = StrokeCap.Round)
                    drawLine(accentBorderColor, Offset(cutLeft, cutBottom), Offset(cutLeft + bLen, cutBottom), strokeWidth = bStroke.width, cap = StrokeCap.Round)
                    drawLine(accentBorderColor, Offset(cutRight - bLen, cutBottom), Offset(cutRight, cutBottom), strokeWidth = bStroke.width, cap = StrokeCap.Round)
                    drawLine(accentBorderColor, Offset(cutRight, cutBottom - bLen), Offset(cutRight, cutBottom), strokeWidth = bStroke.width, cap = StrokeCap.Round)
                }
            }
        } else {
            // Clean Permission / Fallback View
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 28.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Filled.PhotoCamera,
                    contentDescription = null,
                    tint = MarathonVolt,
                    modifier = Modifier.size(52.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "CAMERA ACCESS NEEDED",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Grant camera access to photograph the front and back of your card, or pick photos from your library.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.78f),
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MarathonVolt,
                        contentColor = LightInk
                    ),
                    modifier = Modifier
                        .widthIn(max = 320.dp)
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("grant_camera_permission_button")
                ) {
                    Text("ALLOW CAMERA", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (isLandscape) {
            // Landscape Adaptive Layout: Full-height ISO reticle on left, clean vertical control dock on right
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .displayCutoutPadding()
            ) {
                // Left/Center Viewfinder Zone
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    StepPillBadge(
                        isCapturingBack = isCapturingBack,
                        modifier = Modifier.align(Alignment.TopStart)
                    )

                    if (hasCameraPermission) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(top = 42.dp, bottom = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .aspectRatio(1.586f)
                                    .onGloballyPositioned { coords -> reticleBounds = coords.boundsInRoot() }
                                    .border(
                                        width = 3.dp,
                                        color = if (isCapturingBack) MarathonCobalt else MarathonVolt,
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                    .background(Color.Black.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                            )
                            Surface(
                                color = Color(0xCC0B0D12),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = when {
                                        burstFrameProgress > 0 -> "ANTI-GLARE FRAME $burstFrameProgress / 3 · TILT SLIGHTLY"
                                        antiGlareBurstEnabled -> "Hold steady & tilt slightly on shutter (3-frame anti-glare)"
                                        isCapturingBack -> "Align BACK of card inside frame"
                                        else -> "Align FRONT of card inside frame"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (burstFrameProgress > 0) MarathonVolt else Color.White,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                // Right-Hand Controls Rail
                Column(
                    modifier = Modifier
                        .width(230.dp)
                        .fillMaxHeight()
                        .background(Color(0xE00B0D12))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        CaptureCancelCircleButton(onCancel = onCancel)
                    }

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (captureError != null) {
                            Text(
                                text = captureError.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFFF6B4A),
                                textAlign = TextAlign.Center
                            )
                        }

                        if (onCapturedFrames != null) {
                            AntiGlareToggleChip(
                                enabled = antiGlareBurstEnabled,
                                onToggle = { antiGlareBurstEnabled = !antiGlareBurstEnabled },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        CaptureShutterButton(
                            isCapturingBack = isCapturingBack,
                            hasCameraPermission = hasCameraPermission,
                            isTakingPhoto = isTakingPhoto,
                            burstLabel = if (burstFrameProgress > 0) "FRAME $burstFrameProgress/3" else null,
                            antiGlareEnabled = antiGlareBurstEnabled && onCapturedFrames != null,
                            onClick = ::triggerShutter,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                        )

                        OutlinedButton(
                            onClick = ::launchPhotoPicker,
                            enabled = !isTakingPhoto,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("capture_pick_photo_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PhotoLibrary,
                                contentDescription = "Pick Card Photo from Library",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("LIBRARY PHOTO", style = MaterialTheme.typography.labelSmall, color = Color.White)
                        }

                        if (isCapturingBack) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onRetakeFront,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.35f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("capture_retake_front_button")
                                ) {
                                    Text("RETAKE", style = MaterialTheme.typography.labelSmall, color = Color.White)
                                }
                                OutlinedButton(
                                    onClick = onSkipBack,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.2.dp, MarathonVolt),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("capture_skip_back_button")
                                ) {
                                    Text("SKIP", style = MaterialTheme.typography.labelSmall, color = MarathonVolt)
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onImportFile,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.35f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("capture_import_file_button")
                                ) {
                                    Text("IMPORT", style = MaterialTheme.typography.labelSmall, color = Color.White)
                                }
                                OutlinedButton(
                                    onClick = onManualEntry,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.35f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("capture_manual_entry_button")
                                ) {
                                    Text("MANUAL", style = MaterialTheme.typography.labelSmall, color = Color.White)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Portrait Layout
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .displayCutoutPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StepPillBadge(isCapturingBack = isCapturingBack)
                CaptureCancelCircleButton(onCancel = onCancel)
            }

            if (hasCameraPermission) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.586f)
                            .onGloballyPositioned { coords -> reticleBounds = coords.boundsInRoot() }
                            .border(
                                width = 3.dp,
                                color = if (isCapturingBack) MarathonCobalt else MarathonVolt,
                                shape = RoundedCornerShape(18.dp)
                            )
                            .background(Color.Black.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
                    )
                    Surface(
                        color = Color(0xCC0B0D12),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = when {
                                burstFrameProgress > 0 -> "ANTI-GLARE FRAME $burstFrameProgress / 3 · TILT SLIGHTLY"
                                antiGlareBurstEnabled -> "Hold steady & tilt slightly on shutter (3-frame anti-glare)"
                                isCapturingBack -> "Flip card over and align the BACK inside the frame"
                                else -> "Align the FRONT of your card inside the frame"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (burstFrameProgress > 0) MarathonVolt else Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            // Bottom Controls Dock
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(Color(0xE00B0D12))
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (captureError != null) {
                    Text(
                        text = captureError.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFFF6B4A),
                        textAlign = TextAlign.Center
                    )
                }

                if (onCapturedFrames != null) {
                    AntiGlareToggleChip(
                        enabled = antiGlareBurstEnabled,
                        onToggle = { antiGlareBurstEnabled = !antiGlareBurstEnabled },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = ::launchPhotoPicker,
                        enabled = !isTakingPhoto,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .height(54.dp)
                            .testTag("capture_pick_photo_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PhotoLibrary,
                            contentDescription = "Pick Card Photo from Library",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("PHOTO", style = MaterialTheme.typography.labelMedium, color = Color.White)
                    }

                    CaptureShutterButton(
                        isCapturingBack = isCapturingBack,
                        hasCameraPermission = hasCameraPermission,
                        isTakingPhoto = isTakingPhoto,
                        burstLabel = if (burstFrameProgress > 0) "FRAME $burstFrameProgress/3" else null,
                        antiGlareEnabled = antiGlareBurstEnabled && onCapturedFrames != null,
                        onClick = ::triggerShutter,
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isCapturingBack) {
                        OutlinedButton(
                            onClick = onRetakeFront,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("capture_retake_front_button")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("RETAKE FRONT", style = MaterialTheme.typography.labelSmall, color = Color.White)
                        }
                        OutlinedButton(
                            onClick = onSkipBack,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.2.dp, MarathonVolt),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("capture_skip_back_button")
                        ) {
                            Icon(Icons.Filled.SkipNext, contentDescription = null, tint = MarathonVolt, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("SKIP BACK", style = MaterialTheme.typography.labelSmall, color = MarathonVolt)
                        }
                    } else {
                        OutlinedButton(
                            onClick = onImportFile,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("capture_import_file_button")
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("IMPORT .PKPASS", style = MaterialTheme.typography.labelSmall, color = Color.White)
                        }
                        OutlinedButton(
                            onClick = onManualEntry,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("capture_manual_entry_button")
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("MANUAL ENTRY", style = MaterialTheme.typography.labelSmall, color = Color.White)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepPillBadge(isCapturingBack: Boolean, modifier: Modifier = Modifier) {
    Surface(
        color = if (isCapturingBack) MarathonCobalt else MarathonVolt,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(2.dp, LightInk),
        modifier = modifier
    ) {
        Text(
            text = if (isCapturingBack) "STEP 2 / 2 · BACK OF CARD" else "STEP 1 / 2 · FRONT OF CARD",
            style = MaterialTheme.typography.labelMedium,
            color = if (isCapturingBack) Color.White else LightInk,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun CaptureCancelCircleButton(onCancel: () -> Unit) {
    Surface(
        color = Color(0xCC0B0D12),
        shape = CircleShape,
        border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.4f))
    ) {
        IconButton(
            onClick = onCancel,
            modifier = Modifier.testTag("capture_cancel_button")
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "Cancel Adding Card",
                tint = Color.White
            )
        }
    }
}

@Composable
private fun AntiGlareToggleChip(
    enabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(10.dp),
        color = if (enabled) MarathonVolt.copy(alpha = 0.18f) else Color(0x99121620),
        border = BorderStroke(
            width = if (enabled) 1.6.dp else 1.dp,
            color = if (enabled) MarathonVolt else Color.White.copy(alpha = 0.28f)
        ),
        modifier = modifier
            .height(48.dp)
            .testTag("capture_antiglare_toggle")
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Filled.AutoFixHigh,
                contentDescription = "Toggle 3-Frame Anti-Glare Fusion",
                tint = if (enabled) MarathonVolt else Color.White.copy(alpha = 0.8f),
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (enabled) "ANTI-GLARE 3× BURST · ON" else "ANTI-GLARE 3× BURST · OFF",
                style = MaterialTheme.typography.labelSmall,
                color = if (enabled) MarathonVolt else Color.White.copy(alpha = 0.88f),
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun CaptureShutterButton(
    isCapturingBack: Boolean,
    hasCameraPermission: Boolean,
    isTakingPhoto: Boolean,
    burstLabel: String? = null,
    antiGlareEnabled: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        enabled = hasCameraPermission && !isTakingPhoto,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isCapturingBack) MarathonCobalt else MarathonVolt,
            contentColor = if (isCapturingBack) Color.White else LightInk
        ),
        modifier = modifier.testTag(if (isCapturingBack) "capture_back_shutter_button" else "capture_front_shutter_button")
    ) {
        if (isTakingPhoto) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.5.dp,
                color = if (isCapturingBack) Color.White else LightInk
            )
            if (burstLabel != null) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = burstLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        } else {
            Icon(
                imageVector = Icons.Filled.PhotoCamera,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = when {
                    antiGlareEnabled && isCapturingBack -> "BURST BACK (3×)"
                    antiGlareEnabled -> "BURST FRONT (3×)"
                    isCapturingBack -> "CAPTURE BACK"
                    else -> "CAPTURE FRONT"
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

/**
 * Decodes the captured ImageProxy JPEG, applies CameraX's ViewPort `image.cropRect` in raw sensor
 * coordinates BEFORE rotating so the output bitmap matches PreviewView 1:1 pixel-for-pixel.
 * Returns Pair(bitmap, didApplyViewPortCrop).
 */
private fun decodeImageProxyToScaledBitmap(image: ImageProxy): Pair<Bitmap, Boolean>? {
    return runCatching {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        var sampleSize = 1
        while (maxDim / sampleSize > 2600) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null

        // Apply CameraX ViewPort cropRect (in raw unrotated sensor coordinates) BEFORE rotation!
        val cr = image.cropRect
        val srcW = image.width.coerceAtLeast(1)
        val srcH = image.height.coerceAtLeast(1)
        val isSubCrop = cr.width() in 32 until srcW || cr.height() in 32 until srcH
        var working = decoded
        var appliedCropRect = false
        if (isSubCrop && cr.width() > 32 && cr.height() > 32) {
            val sx = decoded.width.toFloat() / srcW.toFloat()
            val sy = decoded.height.toFloat() / srcH.toFloat()
            val cl = (cr.left * sx).toInt().coerceIn(0, decoded.width - 16)
            val ct = (cr.top * sy).toInt().coerceIn(0, decoded.height - 16)
            val cw = (cr.width() * sx).toInt().coerceIn(16, decoded.width - cl)
            val ch = (cr.height() * sy).toInt().coerceIn(16, decoded.height - ct)
            if (cw >= 16 && ch >= 16) {
                val vpCropped = Bitmap.createBitmap(decoded, cl, ct, cw, ch)
                if (vpCropped !== decoded) decoded.recycle()
                working = vpCropped
                appliedCropRect = true
            }
        }

        val rotation = image.imageInfo.rotationDegrees
        val finalBmp = if (rotation != 0) {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            val rotated = Bitmap.createBitmap(working, 0, 0, working.width, working.height, matrix, true)
            if (rotated !== working) working.recycle()
            rotated
        } else {
            working
        }
        Pair(finalBmp, appliedCropRect)
    }.getOrNull()
}

/**
 * Strictly crops the captured camera frame to the EXACT interior of the visible card alignment border
 * reticle + a 4.5% inner safety inset so ZERO pixels, words, or colors outside the card frame can
 * ever enter color extraction, symbol detection, or OCR!
 */
private fun cropBitmapStrictlyToCardReticle(
    source: Bitmap,
    previewBounds: ComposeRect?,
    reticleBounds: ComposeRect?,
    usedViewPortCrop: Boolean
): Bitmap {
    return runCatching {
        val bw = source.width.toFloat()
        val bh = source.height.toFloat()
        if (bw < 24f || bh < 24f) return source

        val cropLeftPx: Int
        val cropTopPx: Int
        val cropWidthPx: Int
        val cropHeightPx: Int

        if (previewBounds != null && reticleBounds != null &&
            previewBounds.width > 10f && previewBounds.height > 10f &&
            reticleBounds.width > 10f && reticleBounds.height > 10f
        ) {
            val relLeft = (reticleBounds.left - previewBounds.left).coerceIn(0f, previewBounds.width)
            val relTop = (reticleBounds.top - previewBounds.top).coerceIn(0f, previewBounds.height)
            val relRight = (reticleBounds.right - previewBounds.left).coerceIn(relLeft + 4f, previewBounds.width)
            val relBottom = (reticleBounds.bottom - previewBounds.top).coerceIn(relTop + 4f, previewBounds.height)

            val previewAspect = previewBounds.width / previewBounds.height
            val bmpAspect = bw / bh

            var bmpLeft: Float
            var bmpTop: Float
            var bmpRight: Float
            var bmpBottom: Float

            if (usedViewPortCrop && abs(bmpAspect - previewAspect) < 0.08f) {
                // Exact 1:1 WYSIWYG normalized mapping — source already matches PreviewView viewport!
                bmpLeft = (relLeft / previewBounds.width) * bw
                bmpTop = (relTop / previewBounds.height) * bh
                bmpRight = (relRight / previewBounds.width) * bw
                bmpBottom = (relBottom / previewBounds.height) * bh
            } else {
                // Fallback PreviewView.ScaleType.FILL_CENTER mapping
                val scale = maxOf(previewBounds.width / bw, previewBounds.height / bh)
                val displayedW = bw * scale
                val displayedH = bh * scale
                val offsetX = (displayedW - previewBounds.width) * 0.5f
                val offsetY = (displayedH - previewBounds.height) * 0.5f

                bmpLeft = (relLeft + offsetX) / scale
                bmpTop = (relTop + offsetY) / scale
                bmpRight = (relRight + offsetX) / scale
                bmpBottom = (relBottom + offsetY) / scale
            }

            // Apply a clean 2.5% inner safety inset so outside desk/border never leaks in while preserving edge card text
            val insetX = (bmpRight - bmpLeft) * 0.025f
            val insetY = (bmpBottom - bmpTop) * 0.025f
            bmpLeft = (bmpLeft + insetX).coerceIn(0f, bw - 16f)
            bmpTop = (bmpTop + insetY).coerceIn(0f, bh - 16f)
            bmpRight = (bmpRight - insetX).coerceIn(bmpLeft + 16f, bw)
            bmpBottom = (bmpBottom - insetY).coerceIn(bmpTop + 16f, bh)

            cropLeftPx = bmpLeft.toInt()
            cropTopPx = bmpTop.toInt()
            cropWidthPx = (bmpRight - bmpLeft).toInt().coerceAtLeast(16)
            cropHeightPx = (bmpBottom - bmpTop).toInt().coerceAtLeast(16)
        } else {
            // Fallback centered ISO/IEC 7810 ID-1 crop (1.586:1 aspect) strictly inside center of frame
            val targetAspect = 1.586f
            val cw: Float
            val ch: Float
            if (bw / bh > targetAspect) {
                ch = bh * 0.64f
                cw = ch * targetAspect
            } else {
                cw = bw * 0.80f
                ch = cw / targetAspect
            }
            cropLeftPx = ((bw - cw) * 0.5f).toInt().coerceIn(0, source.width - 16)
            cropTopPx = ((bh - ch) * 0.5f).toInt().coerceIn(0, source.height - 16)
            cropWidthPx = cw.toInt().coerceIn(16, source.width - cropLeftPx)
            cropHeightPx = ch.toInt().coerceIn(16, source.height - cropTopPx)
        }

        val cropped = Bitmap.createBitmap(source, cropLeftPx, cropTopPx, cropWidthPx, cropHeightPx)
        if (cropped !== source) source.recycle()
        cropped
    }.getOrElse { source }
}

private fun decodeScaledSoftwareBitmap(context: Context, uri: Uri): Bitmap? {
    return runCatching {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(resolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val maxDim = maxOf(info.size.width, info.size.height)
                if (maxDim > 2200) {
                    val scale = 2200f / maxDim
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1)
                    )
                }
            }
        } else {
            @Suppress("DEPRECATION")
            val raw = MediaStore.Images.Media.getBitmap(resolver, uri)
            val maxDim = maxOf(raw.width, raw.height)
            if (maxDim > 2200) {
                val scale = 2200f / maxDim
                val scaled = raw.scale(
                    (raw.width * scale).toInt().coerceAtLeast(1),
                    (raw.height * scale).toInt().coerceAtLeast(1)
                )
                if (scaled !== raw) raw.recycle()
                scaled
            } else raw
        }
    }.getOrNull()
}
