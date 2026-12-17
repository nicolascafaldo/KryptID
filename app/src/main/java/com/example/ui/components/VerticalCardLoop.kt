package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.data.model.WalletPass
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Infinite Vertical 3D Circular Loop Carousel ("Outward-Facing Marathon Wheel").
 *
 * Cards revolve around a vertical 3D arc with their faces ALWAYS oriented toward the user.
 * Swiping down rotates the previous chip forward into focus; swiping up rotates the next chip up.
 * Distant / backside cards beyond the immediate adjacent neighbors are completely culled from view
 * so the stage stays razor-clean and distraction-free.
 */
@Composable
fun VerticalCardLoop(
    passes: List<WalletPass>,
    armedPassId: String?,
    onActivePassChanged: (WalletPass) -> Unit,
    onFrontPassClick: (WalletPass) -> Unit,
    modifier: Modifier = Modifier
) {
    if (passes.isEmpty()) return

    val count = passes.size
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    // Continuous unbounded scroll index so modulo wrapping creates a true infinite loop
    val scrollIndex = remember { Animatable(0f) }

    val frontIndex = remember(scrollIndex.value, count) {
        val rounded = scrollIndex.value.roundToInt()
        ((rounded % count) + count) % count
    }

    LaunchedEffect(frontIndex, passes) {
        passes.getOrNull(frontIndex)?.let(onActivePassChanged)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag("vertical_card_loop")
            .pointerInput(count) {
                if (count <= 1) return@pointerInput
                val velocityTracker = VelocityTracker()
                // Weighted mechanical drag step to evoke solid machined hardware mass
                val dragStepPx = (size.height * 0.30f).coerceAtLeast(190f)

                detectVerticalDragGestures(
                    onDragStart = {
                        velocityTracker.resetTracking()
                        scope.launch { scrollIndex.stop() }
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        // Swipe DOWN (positive dragAmount) rotates previous/behind chip forward & down
                        val deltaCards = -dragAmount / dragStepPx
                        scope.launch {
                            scrollIndex.snapTo(scrollIndex.value + deltaCards)
                        }
                    },
                    onDragEnd = {
                        val velocityY = velocityTracker.calculateVelocity().y
                        val flingCards = (-velocityY / (dragStepPx * 5.0f)).coerceIn(-2.0f, 2.0f)
                        val target = (scrollIndex.value + flingCards).roundToInt().toFloat()
                        scope.launch {
                            scrollIndex.animateTo(
                                targetValue = target,
                                // Heavy, crisp mechanical detent spring
                                animationSpec = spring(
                                    dampingRatio = 0.88f,
                                    stiffness = 185f
                                )
                            )
                        }
                    },
                    onDragCancel = {
                        val target = scrollIndex.value.roundToInt().toFloat()
                        scope.launch {
                            scrollIndex.animateTo(
                                targetValue = target,
                                animationSpec = spring(
                                    dampingRatio = 0.88f,
                                    stiffness = 185f
                                )
                            )
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        val radiusPx = with(density) { (maxHeight * 0.34f).toPx() }
        // Pronounced 3D perspective camera so the tilted-back thick slab edge reads unmistakably
        val cameraDist = 11.0f * density.density
        // Strict culling cutoff: only active hero card + immediate adjacent top/bottom neighbors
        val maxVisibleSteps = 1.38f

        passes.forEachIndexed { index, pass ->
            // Signed shortest circular distance in [-count/2, +count/2]
            val rawDiff = ((index - scrollIndex.value) % count + count) % count
            val signedDiff = if (rawDiff > count / 2f) rawDiff - count else rawDiff
            val absDiff = abs(signedDiff)

            // Completely remove the furthest-most cards from view (not composed or drawn at all)
            if (absDiff > maxVisibleSteps) return@forEachIndexed

            // Consistent angular spacing around the front arc regardless of total deck size
            val arcAngle = signedDiff.toDouble() * (PI / 2.55)
            val sinT = sin(arcAngle).toFloat()
            val cosT = cos(arcAngle).toFloat().coerceAtLeast(0f)

            val normDist = (absDiff / maxVisibleSteps).coerceIn(0f, 1f)
            val focus = (1f - normDist).coerceIn(0f, 1f)

            // Push immediate neighbor chips cleanly back and fade them smoothly out to 0 at cutoff
            val yOffset = sinT * radiusPx
            val scale = 0.72f + 0.28f * focus.pow(0.85f)
            val alpha = focus.pow(1.65f).coerceIn(0f, 1f)
            // Resting backward tilt (+15 deg: top leans back, bottom thick machined edge faces user)
            val pitchX = 15f - sinT * 17f
            val isFront = absDiff < 0.35f

            Box(
                modifier = Modifier
                    .zIndex((1f - normDist) * 100f)
                    .widthIn(max = 390.dp)
                    .padding(horizontal = 24.dp)
                    .graphicsLayer {
                        translationY = yOffset
                        scaleX = scale
                        scaleY = scale
                        rotationX = pitchX
                        this.alpha = alpha
                        cameraDistance = cameraDist
                    }
            ) {
                HoloPassCard(
                    pass = pass,
                    isArmed = armedPassId == pass.id,
                    tiltFraction = sinT,
                    elevationDp = (4f + 18f * focus).dp,
                    slabThicknessDp = (11f + 5f * cosT).dp,
                    onClick = {
                        if (isFront) {
                            onFrontPassClick(pass)
                        } else {
                            // Smoothly rotate clicked neighbor chip forward into focus
                            val target = scrollIndex.value + signedDiff
                            scope.launch {
                                scrollIndex.animateTo(
                                    targetValue = target.roundToInt().toFloat(),
                                    animationSpec = spring(
                                        dampingRatio = 0.88f,
                                        stiffness = 185f
                                    )
                                )
                            }
                        }
                    }
                )
            }
        }
    }
}
