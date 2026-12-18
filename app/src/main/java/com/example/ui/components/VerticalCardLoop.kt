package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.WalletPass
import com.example.graphics3d.Card3DInstanceState
import com.example.graphics3d.Card3DTextureView
import com.example.graphics3d.Quat3D
import com.example.ui.theme.MarathonVolt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Full OpenGL ES 3D Vertical Card & Key Asset Deck.
 *
 * - Every card/chip/tag/coin always arrives cleanly presenting its front face (Quat3D.IDENTITY).
 * - Drag directly on the centered asset in ANY direction to freely rotate it 360° around any axis.
 * - Tap the front or back of the centered card to auto-focus squarely onto that face, zoom it into a
 *   bigger view, and lock rotation on that surface. Tap again to return to standard view and unlock rotation!
 * - Drag or tap the upper/lower card zones to scroll smoothly through the deck.
 */
@Composable
fun VerticalCardLoop(
    passes: List<WalletPass>,
    armedPassId: String?,
    onActivePassChanged: (WalletPass) -> Unit,
    @Suppress("UNUSED_PARAMETER") onFrontPassClick: (WalletPass) -> Unit,
    modifier: Modifier = Modifier
) {
    if (passes.isEmpty()) return

    val count = passes.size
    val scope = rememberCoroutineScope()

    val scrollIndex = remember { Animatable(0f) }

    var focusedRotation by remember { mutableStateOf(Quat3D.IDENTITY) }
    var isFaceLocked by remember { mutableStateOf(false) }
    val focusZoomAnim = remember { Animatable(1f) }
    var rotJob by remember { mutableStateOf<Job?>(null) }

    fun animateFocusedRotationTo(target: Quat3D) {
        rotJob?.cancel()
        val start = focusedRotation
        if (start == target) return
        rotJob = scope.launch {
            val anim = Animatable(0f)
            anim.animateTo(1f, spring(dampingRatio = 0.84f, stiffness = 240f)) {
                focusedRotation = Quat3D.slerp(start, target, value)
            }
            focusedRotation = target
        }
    }

    fun unlockFocusAndResetToFront() {
        isFaceLocked = false
        scope.launch {
            focusZoomAnim.animateTo(1.0f, spring(dampingRatio = 0.84f, stiffness = 240f))
        }
        animateFocusedRotationTo(Quat3D.IDENTITY)
    }

    fun toggleFaceFocusLock() {
        if (!isFaceLocked) {
            val targetFace = if (focusedRotation.isShowingBack()) Quat3D.BACK_FACE else Quat3D.IDENTITY
            isFaceLocked = true
            animateFocusedRotationTo(targetFace)
            scope.launch {
                focusZoomAnim.animateTo(1.34f, spring(dampingRatio = 0.82f, stiffness = 230f))
            }
        } else {
            isFaceLocked = false
            scope.launch {
                focusZoomAnim.animateTo(1.0f, spring(dampingRatio = 0.84f, stiffness = 240f))
            }
        }
    }

    val frontIndex = remember(scrollIndex.value, count) {
        val rounded = scrollIndex.value.roundToInt()
        ((rounded % count) + count) % count
    }

    LaunchedEffect(frontIndex, passes) {
        passes.getOrNull(frontIndex)?.let(onActivePassChanged)
    }

    val currentFocusZoom = focusZoomAnim.value
    val zoomFraction = ((currentFocusZoom - 1f) / 0.34f).coerceIn(0f, 1f)

    val maxVisibleSteps = 1.38f
    val sceneInstances = buildList {
        passes.forEachIndexed { index, pass ->
            val rawDiff = ((index - scrollIndex.value) % count + count) % count
            val signedDiff = if (rawDiff > count / 2f) rawDiff - count else rawDiff
            val absDiff = abs(signedDiff)
            if (absDiff > maxVisibleSteps) return@forEachIndexed

            val arcAngle = signedDiff.toDouble() * (PI / 2.45)
            val sinT = sin(arcAngle).toFloat()
            val cosT = cos(arcAngle).toFloat().coerceAtLeast(0f)

            val normDist = (absDiff / maxVisibleSteps).coerceIn(0f, 1f)
            val focus = (1f - normDist).coerceIn(0f, 1f)
            val isCentered = absDiff < 0.5f

            // When face-focused & zoomed, smoothly dim & push neighbor cards back while keeping centered card at Z=0 for exact viewport fit
            val neighborDim = if (isCentered) 1f else (1f - zoomFraction * 0.85f)
            val worldY = -sinT * (1.22f + if (isCentered) 0f else zoomFraction * 0.50f)
            val worldZ = -(1f - cosT) * 1.10f + if (isCentered) 0f else -zoomFraction * 0.50f
            val scale = 0.76f + 0.24f * focus.pow(0.85f)
            val alpha = (focus.pow(1.55f) * neighborDim).coerceIn(0f, 1f)

            val cardRotation = if (isCentered) {
                Quat3D.slerp(Quat3D.IDENTITY, focusedRotation, focus)
            } else {
                Quat3D.IDENTITY
            }

            add(
                Card3DInstanceState(
                    pass = pass,
                    isArmed = armedPassId == pass.id,
                    posX = 0f,
                    posY = worldY,
                    posZ = worldZ,
                    rotation = cardRotation,
                    scale = scale,
                    focusZoom = if (isCentered) currentFocusZoom else 1f,
                    alpha = alpha
                )
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("vertical_card_loop")
            .pointerInput(passes, frontIndex, isFaceLocked) {
                detectTapGestures(
                    onDoubleTap = { offset ->
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val relY = offset.y / h
                        if (relY in 0.20f..0.80f || count <= 1) {
                            unlockFocusAndResetToFront()
                        }
                    },
                    onTap = { offset ->
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val relY = offset.y / h
                        when {
                            isFaceLocked -> {
                                // Tapping anywhere while locked returns smoothly to standard view & unlocks rotation
                                toggleFaceFocusLock()
                            }
                            relY in 0.22f..0.78f || count <= 1 -> {
                                // Tapping front or back of centered card auto-focuses, zooms & locks on that face!
                                toggleFaceFocusLock()
                            }
                            relY < 0.22f -> {
                                unlockFocusAndResetToFront()
                                scope.launch {
                                    scrollIndex.animateTo(
                                        (scrollIndex.value - 1f).roundToInt().toFloat(),
                                        spring(dampingRatio = 0.86f, stiffness = 190f)
                                    )
                                }
                            }
                            else -> {
                                unlockFocusAndResetToFront()
                                scope.launch {
                                    scrollIndex.animateTo(
                                        (scrollIndex.value + 1f).roundToInt().toFloat(),
                                        spring(dampingRatio = 0.86f, stiffness = 190f)
                                    )
                                }
                            }
                        }
                    }
                )
            }
            .pointerInput(count, isFaceLocked) {
                val velocityTracker = VelocityTracker()
                var isScrollingDeck = false
                val dragStepPx = (size.height * 0.28f).coerceAtLeast(180f)

                detectDragGestures(
                    onDragStart = { startOffset ->
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val relY = startOffset.y / h
                        isScrollingDeck = !isFaceLocked && count > 1 && (relY < 0.22f || relY > 0.78f)
                        velocityTracker.resetTracking()
                        if (isScrollingDeck) {
                            scope.launch { scrollIndex.stop() }
                        } else if (!isFaceLocked) {
                            rotJob?.cancel()
                        }
                    },
                    onDrag = { change, dragAmount ->
                        if (isFaceLocked) return@detectDragGestures
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        if (isScrollingDeck) {
                            val deltaCards = -dragAmount.y / dragStepPx
                            scope.launch {
                                scrollIndex.snapTo(scrollIndex.value + deltaCards)
                            }
                        } else {
                            focusedRotation = focusedRotation.rotateByScreenDrag(
                                dxPx = dragAmount.x,
                                dyPx = dragAmount.y,
                                degPerPx = 0.44f
                            )
                        }
                    },
                    onDragEnd = {
                        if (isScrollingDeck) {
                            val velocityY = velocityTracker.calculateVelocity().y
                            val flingCards = (-velocityY / (dragStepPx * 5.0f)).coerceIn(-2.0f, 2.0f)
                            val target = (scrollIndex.value + flingCards).roundToInt().toFloat()
                            unlockFocusAndResetToFront()
                            scope.launch {
                                scrollIndex.animateTo(
                                    targetValue = target,
                                    animationSpec = spring(dampingRatio = 0.88f, stiffness = 185f)
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        if (isScrollingDeck) {
                            scope.launch {
                                scrollIndex.animateTo(
                                    scrollIndex.value.roundToInt().toFloat(),
                                    spring(dampingRatio = 0.88f, stiffness = 185f)
                                )
                            }
                        }
                    }
                )
            }
    ) {
        AndroidView(
            factory = { ctx -> Card3DTextureView(ctx) },
            update = { view ->
                view.updateScene(
                    instances = sceneInstances,
                    fitHalfW = 1.14f,
                    fitHalfH = 1.54f
                )
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isFaceLocked) {
            Surface(
                color = Color(0xD90B0D12),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.5.dp, MarathonVolt),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
                    .testTag("face_lock_indicator")
            ) {
                Text(
                    text = if (focusedRotation.isShowingBack()) {
                        "BACK LOCKED · TAP TO ROTATE"
                    } else {
                        "FRONT LOCKED · TAP TO ROTATE"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MarathonVolt,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}
