package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.DMatch
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.core.TermCriteria
import org.opencv.features2d.DescriptorMatcher
import org.opencv.features2d.ORB
import org.opencv.imgproc.Imgproc
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Result of Step 1: Card Quad Detection & Exact ISO/IEC 7810 ID-1 Perspective Unwarping.
 * Output bitmap is ALWAYS flat and normalized to exact 1024 x 646 (1.5851:1 ISO ID-1 aspect ratio)
 * so every pixel (u, v) in [0..1] maps 1:1 to the 3D card mesh UV coordinates!
 */
data class WarpedCardResult(
    val bitmap: Bitmap,
    val quadFound: Boolean,
    val corners: List<PointF>,
    val glareRemovedFrames: Int = 1,
    val usedOpenCv: Boolean = false,
    val usedDeepLabMask: Boolean = false
)

/**
 * Step 1: On-Device Card Detection, Perspective Homography Unwarping & Multi-Frame Glare Removal.
 *
 * Uses embedded **OpenCV 4.10.0** + **MobileNet-DeepLabV3 (`deeplab_v3.tflite`)** via LiteRT:
 * 1. Runs DeepLabV3 segmentation (when context is provided) to build a neural foreground card mask.
 * 2. Runs OpenCV Canny + morphological closing + contour detection + `approxPolyDP` 4-corner quad
 *    extraction + `cornerSubPix` sub-pixel corner refinement + `getPerspectiveTransform` /
 *    `warpPerspective` to exact ISO/IEC 7810 ID-1 (`1024 x 646`, `85.60 x 53.98 mm`).
 * 3. For Multi-Frame Glare Removal, aligns 2-5 slightly tilted frames via OpenCV ORB + RANSAC
 *    homography (`Calib3d.findHomography`) and fuses pixels via glare-aware minimum/median blending.
 * 4. Falls back cleanly to pure-Kotlin Sobel+RANSAC+Matrix homography on JVM unit tests where
 *    native `libopencv_java4.so` is not loaded.
 */
object CardGeometryEngine {

    private const val TAG = "CardGeometryEngine"

    /** Exact ISO/IEC 7810 ID-1 (85.60 x 53.98 mm = 1.58577:1) normalized UV-aligned texture size. */
    const val WARPED_W = 1024
    const val WARPED_H = 646
    const val ISO_ID1_ASPECT = 85.60f / 53.98f

    private const val ANALYSIS_W = 256

    private val openCvReady: Boolean by lazy {
        runCatching { OpenCVLoader.initLocal() }
            .onFailure { Log.w(TAG, "OpenCV native init skipped (JVM/headless): ${it.message}") }
            .getOrDefault(false)
    }

    /**
     * Async ML-assisted entrypoint: runs bundled DeepLabV3 segmentation + OpenCV contour/corner
     * refinement + perspective warp to exact ISO ID-1 `1024 x 646`.
     */
    suspend fun detectAndUnwarpCardWithMl(
        source: Bitmap,
        context: Context? = null,
        allowTightCropBypass: Boolean = true
    ): WarpedCardResult {
        val deepLabMask = if (context != null) {
            CardMlModelsEngine.segmentCardMask(context, source)
        } else null
        return detectAndUnwarpCard(
            source = source,
            allowTightCropBypass = allowTightCropBypass,
            deepLabMask = deepLabMask
        )
    }

    /**
     * Detects card corners (OpenCV Canny+approxPolyDP+cornerSubPix assisted by DeepLabV3 mask,
     * with pure-Kotlin Sobel+RANSAC fallback) and applies perspective homography unwarp to exact
     * 1024 x 646. If the input is already tightly cropped to the reticle with no exterior margin,
     * smoothly normalizes directly to 1024 x 646 without cutting off edge text!
     */
    fun detectAndUnwarpCard(
        source: Bitmap,
        allowTightCropBypass: Boolean = true,
        deepLabMask: Pair<Int, FloatArray>? = null
    ): WarpedCardResult {
        val sw = source.width.coerceAtLeast(1)
        val sh = source.height.coerceAtLeast(1)
        val srcAspect = sw.toFloat() / sh.toFloat()

        // Try OpenCV Canny + approxPolyDP + cornerSubPix + warpPerspective first!
        if (openCvReady) {
            val cvQuad = runCatching { detectCardQuadOpenCv(source, deepLabMask) }.getOrNull()
            if (cvQuad != null) {
                val warped = runCatching { warpPerspectiveOpenCv(source, cvQuad, WARPED_W, WARPED_H) }.getOrNull()
                if (warped != null) {
                    return WarpedCardResult(
                        bitmap = warped,
                        quadFound = true,
                        corners = cvQuad,
                        glareRemovedFrames = 1,
                        usedOpenCv = true,
                        usedDeepLabMask = deepLabMask != null
                    )
                }
            }
        }

        // Pure-Kotlin Sobel + RANSAC fallback (also runs cleanly in Robolectric/JVM tests)
        val detectedQuad = detectCardQuad(source)
        if (detectedQuad != null) {
            val warped = applyPerspectiveHomography(source, detectedQuad, WARPED_W, WARPED_H)
            return WarpedCardResult(
                bitmap = warped,
                quadFound = true,
                corners = detectedQuad,
                glareRemovedFrames = 1,
                usedOpenCv = false,
                usedDeepLabMask = deepLabMask != null
            )
        }

        // Fallback: if input is already close to ISO ID-1 (e.g. reticle crop), normalize cleanly to 1024 x 646
        val normalized = if (allowTightCropBypass && abs(srcAspect - ISO_ID1_ASPECT) <= 0.24f) {
            scaleExactIso(source, WARPED_W, WARPED_H)
        } else {
            val targetW: Int
            val targetH: Int
            if (srcAspect > ISO_ID1_ASPECT) {
                targetH = sh
                targetW = (sh * ISO_ID1_ASPECT).roundToInt().coerceAtMost(sw)
            } else {
                targetW = sw
                targetH = (sw / ISO_ID1_ASPECT).roundToInt().coerceAtMost(sh)
            }
            val left = ((sw - targetW) / 2).coerceAtLeast(0)
            val top = ((sh - targetH) / 2).coerceAtLeast(0)
            val quad = listOf(
                PointF(left.toFloat(), top.toFloat()),
                PointF((left + targetW).toFloat(), top.toFloat()),
                PointF((left + targetW).toFloat(), (top + targetH).toFloat()),
                PointF(left.toFloat(), (top + targetH).toFloat())
            )
            applyPerspectiveHomography(source, quad, WARPED_W, WARPED_H)
        }

        return WarpedCardResult(
            bitmap = normalized,
            quadFound = false,
            corners = listOf(
                PointF(0f, 0f),
                PointF(sw.toFloat(), 0f),
                PointF(sw.toFloat(), sh.toFloat()),
                PointF(0f, sh.toFloat())
            ),
            glareRemovedFrames = 1,
            usedOpenCv = openCvReady,
            usedDeepLabMask = deepLabMask != null
        )
    }

    /**
     * Quick Win #1 (Async ML + OpenCV): Multi-Frame Glare Removal.
     * Unwarps 2-5 slightly tilted frames using DeepLabV3 + OpenCV quad detection, aligns frames
     * with OpenCV ORB + RANSAC homography (falling back to gradient translation alignment), and
     * fuses per-pixel values using glare-aware minimum luminance / trimmed median!
     */
    suspend fun fuseMultiFrameAntiGlareWithMl(
        frames: List<Bitmap>,
        context: Context? = null
    ): WarpedCardResult {
        require(frames.isNotEmpty()) { "At least one frame is required" }
        if (frames.size == 1) {
            return detectAndUnwarpCardWithMl(frames.first(), context)
        }
        val warpedResults = frames.map { detectAndUnwarpCardWithMl(it, context) }
        return fusePreWarpedResults(warpedResults)
    }

    /**
     * Synchronous Quick Win #1 entrypoint (used by JVM unit tests & non-suspend callers).
     */
    fun fuseMultiFrameAntiGlare(frames: List<Bitmap>): WarpedCardResult {
        require(frames.isNotEmpty()) { "At least one frame is required" }
        if (frames.size == 1) {
            return detectAndUnwarpCard(frames.first())
        }
        val warpedResults = frames.map { detectAndUnwarpCard(it) }
        return fusePreWarpedResults(warpedResults)
    }

    private fun fusePreWarpedResults(warpedResults: List<WarpedCardResult>): WarpedCardResult {
        val warpedBitmaps = warpedResults.map { it.bitmap }

        // Choose sharpest frame (highest Sobel edge energy) as alignment anchor
        var bestIdx = 0
        var bestSharpness = -1f
        warpedBitmaps.forEachIndexed { idx, bmp ->
            val s = measureSharpness(bmp)
            if (s > bestSharpness) {
                bestSharpness = s
                bestIdx = idx
            }
        }
        val refBmp = warpedBitmaps[bestIdx]
        val alignedFrames = mutableListOf(refBmp)

        for (i in warpedBitmaps.indices) {
            if (i == bestIdx) continue
            val candidate = warpedBitmaps[i]
            val alignedByOpenCv = if (openCvReady) {
                runCatching { alignFrameOpenCvHomography(refBmp, candidate) }.getOrNull()
            } else null

            if (alignedByOpenCv != null) {
                alignedFrames.add(alignedByOpenCv)
            } else {
                val (dx, dy) = estimateSmallTranslation(refBmp, candidate, maxShiftPx = 14)
                if (abs(dx) <= 12 && abs(dy) <= 12) {
                    alignedFrames.add(shiftBitmap(candidate, dx, dy))
                }
            }
        }

        val fused = if (alignedFrames.size == 1) {
            refBmp.copy(Bitmap.Config.ARGB_8888, true)
        } else {
            fuseAlignedFramesRemoveGlare(alignedFrames)
        }

        alignedFrames.forEach { bmp ->
            if (bmp !== refBmp && bmp !== fused && !bmp.isRecycled) bmp.recycle()
        }
        warpedBitmaps.forEach { bmp ->
            if (bmp !== fused && !bmp.isRecycled) bmp.recycle()
        }

        return WarpedCardResult(
            bitmap = fused,
            quadFound = warpedResults[bestIdx].quadFound,
            corners = warpedResults[bestIdx].corners,
            glareRemovedFrames = alignedFrames.size,
            usedOpenCv = warpedResults[bestIdx].usedOpenCv,
            usedDeepLabMask = warpedResults[bestIdx].usedDeepLabMask
        )
    }

    /**
     * OpenCV 4.10.0 Card Quad Detector + Sub-Pixel Corner Refinement (`cornerSubPix`),
     * scored jointly by area, ISO aspect ratio, convexity, and optional DeepLabV3 foreground overlap!
     */
    private fun detectCardQuadOpenCv(
        source: Bitmap,
        deepLabMask: Pair<Int, FloatArray>?
    ): List<PointF>? {
        val sw = source.width
        val sh = source.height
        if (sw < 96 || sh < 64) return null

        val scale = (640f / max(sw, sh)).coerceAtMost(1f)
        val workW = (sw * scale).roundToInt().coerceAtLeast(64)
        val workH = (sh * scale).roundToInt().coerceAtLeast(48)
        val workBmp = if (scale < 0.99f) source.scale(workW, workH, true) else source

        val rgba = Mat()
        val gray = Mat()
        val blurred = Mat()
        val edges = Mat()
        val closed = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0))
        val hierarchy = Mat()
        val contours = mutableListOf<MatOfPoint>()
        try {
            val softBmp = if (workBmp.config == Bitmap.Config.ARGB_8888) workBmp
            else workBmp.copy(Bitmap.Config.ARGB_8888, false)
            Utils.bitmapToMat(softBmp, rgba)
            if (softBmp !== workBmp) softBmp.recycle()

            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.GaussianBlur(gray, blurred, Size(5.0, 5.0), 0.0)
            Imgproc.Canny(blurred, edges, 45.0, 145.0)
            Imgproc.morphologyEx(edges, closed, Imgproc.MORPH_CLOSE, kernel)

            Imgproc.findContours(
                closed,
                contours,
                hierarchy,
                Imgproc.RETR_EXTERNAL,
                Imgproc.CHAIN_APPROX_SIMPLE
            )

            // Also test DeepLabV3 neural foreground mask contour if available!
            if (deepLabMask != null) {
                val (mSize, mData) = deepLabMask
                val maskMat = Mat(mSize, mSize, CvType.CV_8UC1)
                val maskBytes = ByteArray(mSize * mSize) { i ->
                    if (mData[i] >= 0.45f) 255.toByte() else 0.toByte()
                }
                maskMat.put(0, 0, maskBytes)
                val resizedMask = Mat()
                Imgproc.resize(maskMat, resizedMask, Size(workW.toDouble(), workH.toDouble()))
                val maskContours = mutableListOf<MatOfPoint>()
                val maskHier = Mat()
                Imgproc.findContours(
                    resizedMask,
                    maskContours,
                    maskHier,
                    Imgproc.RETR_EXTERNAL,
                    Imgproc.CHAIN_APPROX_SIMPLE
                )
                contours.addAll(maskContours)
                maskMat.release()
                resizedMask.release()
                maskHier.release()
            }

            val imgArea = workW.toDouble() * workH.toDouble()
            var bestQuad: List<PointF>? = null
            var bestScore = 0.0

            for (cnt in contours) {
                val area = Imgproc.contourArea(cnt)
                val frac = area / imgArea
                if (frac < 0.20 || frac > 0.96) continue

                val cnt2f = MatOfPoint2f(*cnt.toArray())
                val peri = Imgproc.arcLength(cnt2f, true)
                val approx = MatOfPoint2f()
                Imgproc.approxPolyDP(cnt2f, approx, 0.022 * peri, true)
                val pts = approx.toArray()
                cnt2f.release()
                approx.release()

                if (pts.size != 4) continue
                val ordered = orderQuadCorners(pts.map { PointF(it.x.toFloat(), it.y.toFloat()) })
                val topW = hypot(ordered[1].x - ordered[0].x, ordered[1].y - ordered[0].y)
                val botW = hypot(ordered[2].x - ordered[3].x, ordered[2].y - ordered[3].y)
                val leftH = hypot(ordered[3].x - ordered[0].x, ordered[3].y - ordered[0].y)
                val rightH = hypot(ordered[2].x - ordered[1].x, ordered[2].y - ordered[1].y)
                val avgW = (topW + botW) * 0.5f
                val avgH = (leftH + rightH) * 0.5f
                if (avgW < 40f || avgH < 25f) continue

                val ratio = avgW / avgH
                if (ratio !in 1.18f..2.08f) continue
                if (max(topW, botW) / min(topW, botW).coerceAtLeast(1f) > 1.32f) continue
                if (max(leftH, rightH) / min(leftH, rightH).coerceAtLeast(1f) > 1.32f) continue

                // Skip quads flush with image border (already reticle-cropped)
                val flushCount = ordered.count { pt ->
                    pt.x < workW * 0.015f || pt.x > workW * 0.985f ||
                        pt.y < workH * 0.015f || pt.y > workH * 0.985f
                }
                if (flushCount >= 3) continue

                val aspectPenalty = 1.0 - min(0.5, abs(ratio - ISO_ID1_ASPECT).toDouble() * 0.65)
                var score = frac * aspectPenalty
                if (deepLabMask != null) {
                    val fgSupport = measureMaskSupportInsideQuad(ordered, workW, workH, deepLabMask)
                    score *= (0.75 + 0.50 * fgSupport)
                }

                if (score > bestScore) {
                    bestScore = score
                    bestQuad = ordered
                }
            }

            val chosen = bestQuad ?: return null

            // Sub-pixel corner refinement via OpenCV `cornerSubPix`!
            val cornerMat = MatOfPoint2f(
                *chosen.map { Point(it.x.toDouble(), it.y.toDouble()) }.toTypedArray()
            )
            runCatching {
                Imgproc.cornerSubPix(
                    gray,
                    cornerMat,
                    Size(7.0, 7.0),
                    Size(-1.0, -1.0),
                    TermCriteria(TermCriteria.EPS + TermCriteria.MAX_ITER, 20, 0.05)
                )
            }
            val refined = cornerMat.toArray()
            cornerMat.release()

            val invScale = 1f / scale
            return refined.map { p ->
                PointF(
                    (p.x.toFloat() * invScale).coerceIn(0f, sw.toFloat()),
                    (p.y.toFloat() * invScale).coerceIn(0f, sh.toFloat())
                )
            }
        } finally {
            rgba.release(); gray.release(); blurred.release(); edges.release()
            closed.release(); kernel.release(); hierarchy.release()
            contours.forEach { it.release() }
            if (workBmp !== source) workBmp.recycle()
        }
    }

    private fun measureMaskSupportInsideQuad(
        quad: List<PointF>,
        workW: Int,
        workH: Int,
        deepLabMask: Pair<Int, FloatArray>
    ): Double {
        val (mSize, mData) = deepLabMask
        var sum = 0.0
        var cnt = 0
        for (iy in 1..4) {
            val v = iy / 5f
            for (ix in 1..4) {
                val u = ix / 5f
                val px = (1f - u) * (1f - v) * quad[0].x + u * (1f - v) * quad[1].x +
                    u * v * quad[2].x + (1f - u) * v * quad[3].x
                val py = (1f - u) * (1f - v) * quad[0].y + u * (1f - v) * quad[1].y +
                    u * v * quad[2].y + (1f - u) * v * quad[3].y
                val mx = ((px / workW) * mSize).toInt().coerceIn(0, mSize - 1)
                val my = ((py / workH) * mSize).toInt().coerceIn(0, mSize - 1)
                sum += mData[my * mSize + mx]
                cnt++
            }
        }
        return if (cnt > 0) sum / cnt else 0.5
    }

    private fun orderQuadCorners(pts: List<PointF>): List<PointF> {
        val tl = pts.minBy { it.x + it.y }
        val br = pts.maxBy { it.x + it.y }
        val tr = pts.maxBy { it.x - it.y }
        val bl = pts.minBy { it.x - it.y }
        return listOf(tl, tr, br, bl)
    }

    private fun warpPerspectiveOpenCv(
        source: Bitmap,
        quad: List<PointF>,
        dstW: Int,
        dstH: Int
    ): Bitmap {
        val srcMat = Mat()
        val dstMat = Mat()
        val srcPts = MatOfPoint2f(
            Point(quad[0].x.toDouble(), quad[0].y.toDouble()),
            Point(quad[1].x.toDouble(), quad[1].y.toDouble()),
            Point(quad[2].x.toDouble(), quad[2].y.toDouble()),
            Point(quad[3].x.toDouble(), quad[3].y.toDouble())
        )
        val dstPts = MatOfPoint2f(
            Point(0.0, 0.0),
            Point(dstW.toDouble(), 0.0),
            Point(dstW.toDouble(), dstH.toDouble()),
            Point(0.0, dstH.toDouble())
        )
        var transform: Mat? = null
        try {
            val soft = if (source.config == Bitmap.Config.ARGB_8888) source
            else source.copy(Bitmap.Config.ARGB_8888, false)
            Utils.bitmapToMat(soft, srcMat)
            if (soft !== source) soft.recycle()

            transform = Imgproc.getPerspectiveTransform(srcPts, dstPts)
            Imgproc.warpPerspective(
                srcMat,
                dstMat,
                transform,
                Size(dstW.toDouble(), dstH.toDouble()),
                Imgproc.INTER_CUBIC,
                Core.BORDER_REPLICATE
            )
            val outBmp = createBitmap(dstW, dstH)
            Utils.matToBitmap(dstMat, outBmp)
            return outBmp
        } finally {
            srcMat.release(); dstMat.release(); srcPts.release(); dstPts.release()
            transform?.release()
        }
    }

    /**
     * OpenCV ORB + RANSAC Homography frame alignment for Multi-Frame Anti-Glare Fusion.
     * Aligns slightly tilted card frames to sub-pixel precision before removing specular highlights.
     */
    private fun alignFrameOpenCvHomography(refBmp: Bitmap, movingBmp: Bitmap): Bitmap? {
        val refMat = Mat()
        val movMat = Mat()
        val refGray = Mat()
        val movGray = Mat()
        val kp1 = MatOfKeyPoint()
        val kp2 = MatOfKeyPoint()
        val desc1 = Mat()
        val desc2 = Mat()
        val matches = MatOfDMatch()
        var homography: Mat? = null
        val warped = Mat()
        try {
            Utils.bitmapToMat(refBmp, refMat)
            Utils.bitmapToMat(movingBmp, movMat)
            Imgproc.cvtColor(refMat, refGray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.cvtColor(movMat, movGray, Imgproc.COLOR_RGBA2GRAY)

            val orb = ORB.create(420)
            orb.detectAndCompute(refGray, Mat(), kp1, desc1)
            orb.detectAndCompute(movGray, Mat(), kp2, desc2)
            if (desc1.empty() || desc2.empty() || desc1.rows() < 12 || desc2.rows() < 12) return null

            val matcher = DescriptorMatcher.create(DescriptorMatcher.BRUTEFORCE_HAMMING)
            matcher.match(desc2, desc1, matches)
            val good: List<DMatch> = matches.toList()
                .sortedBy { it.distance }
                .take(48)
                .filter { it.distance < 52f }
            if (good.size < 12) return null

            val kp1Arr = kp1.toArray()
            val kp2Arr = kp2.toArray()
            val srcList = good.map { kp2Arr[it.queryIdx].pt }
            val dstList = good.map { kp1Arr[it.trainIdx].pt }

            val srcPts = MatOfPoint2f(*srcList.toTypedArray())
            val dstPts = MatOfPoint2f(*dstList.toTypedArray())
            homography = Calib3d.findHomography(srcPts, dstPts, Calib3d.RANSAC, 3.0)
            srcPts.release()
            dstPts.release()
            if (homography == null || homography.empty()) return null

            // Guard against degenerate projective warps (determinant of upper-left 2x2 must stay near 1)
            val h00 = homography.get(0, 0)[0]
            val h01 = homography.get(0, 1)[0]
            val h10 = homography.get(1, 0)[0]
            val h11 = homography.get(1, 1)[0]
            val det = h00 * h11 - h01 * h10
            if (det !in 0.78..1.28) return null

            Imgproc.warpPerspective(
                movMat,
                warped,
                homography,
                Size(refBmp.width.toDouble(), refBmp.height.toDouble()),
                Imgproc.INTER_LINEAR,
                Core.BORDER_REPLICATE
            )
            val out = createBitmap(refBmp.width, refBmp.height)
            Utils.matToBitmap(warped, out)
            return out
        } finally {
            refMat.release(); movMat.release(); refGray.release(); movGray.release()
            kp1.release(); kp2.release(); desc1.release(); desc2.release()
            matches.release(); homography?.release(); warped.release()
        }
    }

    /**
     * Pure-Kotlin 4-corner card quad detector (fallback when OpenCV native lib is unavailable):
     * 1. Downsamples to 256px wide analysis grid.
     * 2. Computes Sobel gradient magnitude + orientation.
     * 3. Scans inward from all 4 outer margins for strong card-boundary edge transitions
     *    (border-to-card luminance/color jump) to collect top, bottom, left, right edge points.
     * 4. Fits 4 robust lines via RANSAC + weighted least squares.
     * 5. Intersects lines to find exact 4 corners (TL, TR, BR, BL) and verifies geometry,
     *    convexity, area coverage, and ISO ID-1 aspect plausibility.
     */
    internal fun detectCardQuad(source: Bitmap): List<PointF>? {
        val sw = source.width
        val sh = source.height
        if (sw < 64 || sh < 48) return null

        val aw = ANALYSIS_W
        val ah = (sh.toFloat() * aw / sw).roundToInt().coerceIn(48, 360)
        val small = source.scale(aw, ah, filter = true)
        val px = IntArray(aw * ah)
        small.getPixels(px, 0, aw, 0, 0, aw, ah)
        if (small !== source) small.recycle()

        // Compute luminance & RGB channels
        val luma = FloatArray(aw * ah) { i ->
            val p = px[i]
            0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)
        }

        // Estimate exterior border background color from outer 2px frame
        var bgR = 0f
        var bgG = 0f
        var bgB = 0f
        var bgN = 0
        for (x in 0 until aw) {
            for (y in listOf(0, 1, ah - 2, ah - 1)) {
                val p = px[y * aw + x]
                bgR += Color.red(p); bgG += Color.green(p); bgB += Color.blue(p); bgN++
            }
        }
        for (y in 2 until ah - 2) {
            for (x in listOf(0, 1, aw - 2, aw - 1)) {
                val p = px[y * aw + x]
                bgR += Color.red(p); bgG += Color.green(p); bgB += Color.blue(p); bgN++
            }
        }
        bgR /= bgN.coerceAtLeast(1)
        bgG /= bgN.coerceAtLeast(1)
        bgB /= bgN.coerceAtLeast(1)

        // Sobel gradient magnitudes gx, gy
        val gx = FloatArray(aw * ah)
        val gy = FloatArray(aw * ah)
        for (y in 1 until ah - 1) {
            val rUp = (y - 1) * aw
            val rMid = y * aw
            val rDn = (y + 1) * aw
            for (x in 1 until aw - 1) {
                val tl = luma[rUp + x - 1]; val t = luma[rUp + x]; val tr = luma[rUp + x + 1]
                val l = luma[rMid + x - 1]; val r = luma[rMid + x + 1]
                val bl = luma[rDn + x - 1]; val b = luma[rDn + x]; val br = luma[rDn + x + 1]
                gx[rMid + x] = (tr + 2f * r + br) - (tl + 2f * l + bl)
                gy[rMid + x] = (bl + 2f * b + br) - (tl + 2f * t + tr)
            }
        }

        fun bgDist(x: Int, y: Int): Float {
            val p = px[y * aw + x]
            val dr = Color.red(p) - bgR
            val dg = Color.green(p) - bgG
            val db = Color.blue(p) - bgB
            return hypot(hypot(dr, dg), db)
        }

        // Collect outer card-edge sample points along all 4 sides
        val topPts = mutableListOf<PointF>()
        val botPts = mutableListOf<PointF>()
        val leftPts = mutableListOf<PointF>()
        val rightPts = mutableListOf<PointF>()

        val xStart = (aw * 0.18f).toInt()
        val xEnd = (aw * 0.82f).toInt()
        val ySearchMax = (ah * 0.34f).toInt()
        for (x in xStart..xEnd step 3) {
            // Top edge: scan downward from y=2
            var bestTopY = -1
            var bestTopScore = 44f
            for (y in 2..ySearchMax) {
                val idx = y * aw + x
                val eVert = abs(gy[idx]) - abs(gx[idx]) * 0.35f
                val insideContrast = if (y + 3 < ah) bgDist(x, y + 3) else 0f
                val score = eVert + insideContrast * 0.35f
                if (score > bestTopScore && abs(gy[idx]) > 34f) {
                    bestTopScore = score
                    bestTopY = y
                    if (eVert > 85f && insideContrast > 36f) break // hit crisp outer boundary!
                }
            }
            if (bestTopY >= 3) topPts.add(PointF(x.toFloat(), bestTopY.toFloat()))

            // Bottom edge: scan upward from y=ah-3
            var bestBotY = -1
            var bestBotScore = 44f
            for (y in (ah - 3) downTo (ah - ySearchMax)) {
                val idx = y * aw + x
                val eVert = abs(gy[idx]) - abs(gx[idx]) * 0.35f
                val insideContrast = if (y - 3 >= 0) bgDist(x, y - 3) else 0f
                val score = eVert + insideContrast * 0.35f
                if (score > bestBotScore && abs(gy[idx]) > 34f) {
                    bestBotScore = score
                    bestBotY = y
                    if (eVert > 85f && insideContrast > 36f) break
                }
            }
            if (bestBotY in 0..(ah - 4)) botPts.add(PointF(x.toFloat(), bestBotY.toFloat()))
        }

        val yStart = (ah * 0.20f).toInt()
        val yEnd = (ah * 0.80f).toInt()
        val xSearchMax = (aw * 0.32f).toInt()
        for (y in yStart..yEnd step 3) {
            // Left edge: scan right from x=2
            var bestLeftX = -1
            var bestLeftScore = 44f
            for (x in 2..xSearchMax) {
                val idx = y * aw + x
                val eHoriz = abs(gx[idx]) - abs(gy[idx]) * 0.35f
                val insideContrast = if (x + 3 < aw) bgDist(x + 3, y) else 0f
                val score = eHoriz + insideContrast * 0.35f
                if (score > bestLeftScore && abs(gx[idx]) > 34f) {
                    bestLeftScore = score
                    bestLeftX = x
                    if (eHoriz > 85f && insideContrast > 36f) break
                }
            }
            if (bestLeftX >= 3) leftPts.add(PointF(bestLeftX.toFloat(), y.toFloat()))

            // Right edge: scan left from x=aw-3
            var bestRightX = -1
            var bestRightScore = 44f
            for (x in (aw - 3) downTo (aw - xSearchMax)) {
                val idx = y * aw + x
                val eHoriz = abs(gx[idx]) - abs(gy[idx]) * 0.35f
                val insideContrast = if (x - 3 >= 0) bgDist(x - 3, y) else 0f
                val score = eHoriz + insideContrast * 0.35f
                if (score > bestRightScore && abs(gx[idx]) > 34f) {
                    bestRightScore = score
                    bestRightX = x
                    if (eHoriz > 85f && insideContrast > 36f) break
                }
            }
            if (bestRightX in 0..(aw - 4)) rightPts.add(PointF(bestRightX.toFloat(), y.toFloat()))
        }

        if (topPts.size < 10 || botPts.size < 10 || leftPts.size < 8 || rightPts.size < 8) return null

        val topLine = fitRobustLine(topPts, horizontal = true) ?: return null
        val botLine = fitRobustLine(botPts, horizontal = true) ?: return null
        val leftLine = fitRobustLine(leftPts, horizontal = false) ?: return null
        val rightLine = fitRobustLine(rightPts, horizontal = false) ?: return null

        // Require strong inlier agreement so interior card stripes/text aren't mistaken for card borders!
        if (topLine.inlierRatio < 0.56f || botLine.inlierRatio < 0.56f ||
            leftLine.inlierRatio < 0.54f || rightLine.inlierRatio < 0.54f
        ) return null

        val tl = intersectLines(topLine, leftLine) ?: return null
        val tr = intersectLines(topLine, rightLine) ?: return null
        val br = intersectLines(botLine, rightLine) ?: return null
        val bl = intersectLines(botLine, leftLine) ?: return null

        // Validate corners stay inside image bounds (with tiny 2px tolerance for rounded corners)
        val quadSmall = listOf(tl, tr, br, bl)
        if (quadSmall.any { it.x < -3f || it.x > aw + 3f || it.y < -3f || it.y > ah + 3f }) return null

        val topLen = hypot(tr.x - tl.x, tr.y - tl.y)
        val botLen = hypot(br.x - bl.x, br.y - bl.y)
        val leftLen = hypot(bl.x - tl.x, bl.y - tl.y)
        val rightLen = hypot(br.x - tr.x, br.y - tr.y)

        val avgW = (topLen + botLen) * 0.5f
        val avgH = (leftLen + rightLen) * 0.5f
        if (avgW < aw * 0.42f || avgH < ah * 0.36f) return null

        // Opposite edges must be reasonably balanced (trapezoid perspective limit)
        if (min(topLen, botLen) / max(topLen, botLen).coerceAtLeast(1f) < 0.72f) return null
        if (min(leftLen, rightLen) / max(leftLen, rightLen).coerceAtLeast(1f) < 0.72f) return null

        // Validate ISO/IEC 7810 ID-1 card aspect ratio (or vertical badge ~0.63)
        val quadAspect = avgW / avgH.coerceAtLeast(1f)
        if (quadAspect !in 1.28f..1.92f) return null

        // Verify convexity via cross products
        if (!isConvexQuad(tl, tr, br, bl)) return null

        // Only apply quad crop when it actually trims real exterior margin OR corrects perspective skew!
        val tiltRad = max(
            abs(atan2((tr.y - tl.y).toDouble(), (tr.x - tl.x).toDouble())),
            abs(atan2((br.y - bl.y).toDouble(), (br.x - bl.x).toDouble()))
        )
        val areaFrac = (avgW * avgH) / (aw * ah).toFloat()
        if (areaFrac > 0.96f && tiltRad < 0.025) return null

        // Map refined corners back to full source bitmap coordinates
        val sx = sw.toFloat() / aw
        val sy = sh.toFloat() / ah
        return quadSmall.map { pt ->
            PointF(
                (pt.x * sx).coerceIn(0f, sw.toFloat()),
                (pt.y * sy).coerceIn(0f, sh.toFloat())
            )
        }
    }

    /**
     * Applies an exact 8-DOF perspective homography (`Matrix.setPolyToPoly`) warping the 4 detected
     * card corners `(TL, TR, BR, BL)` to a flat `(dstW x dstH)` bitmap!
     */
    fun applyPerspectiveHomography(
        source: Bitmap,
        corners: List<PointF>,
        dstW: Int = WARPED_W,
        dstH: Int = WARPED_H
    ): Bitmap {
        require(corners.size == 4) { "Expected exactly 4 quad corners" }
        val srcPts = floatArrayOf(
            corners[0].x, corners[0].y,
            corners[1].x, corners[1].y,
            corners[2].x, corners[2].y,
            corners[3].x, corners[3].y
        )
        val dstPts = floatArrayOf(
            0f, 0f,
            dstW.toFloat(), 0f,
            dstW.toFloat(), dstH.toFloat(),
            0f, dstH.toFloat()
        )
        val matrix = Matrix()
        val ok = matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)
        if (!ok) return scaleExactIso(source, dstW, dstH)

        val out = createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        return out
    }

    private fun scaleExactIso(source: Bitmap, dstW: Int, dstH: Int): Bitmap {
        if (source.width == dstW && source.height == dstH && source.config == Bitmap.Config.ARGB_8888) {
            return source.copy(Bitmap.Config.ARGB_8888, true)
        }
        val out = createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val matrix = Matrix().apply {
            setScale(dstW.toFloat() / source.width.coerceAtLeast(1), dstH.toFloat() / source.height.coerceAtLeast(1))
        }
        canvas.drawBitmap(source, matrix, paint)
        return out
    }

    // ======================== ROBUST RANSAC LINE FITTING & GEOMETRY ========================

    /** Line in general form ax + by + c = 0 normalized so a^2 + b^2 = 1. */
    private data class Line2D(val a: Float, val b: Float, val c: Float, val inlierRatio: Float)

    private fun fitRobustLine(pts: List<PointF>, horizontal: Boolean): Line2D? {
        if (pts.size < 4) return null
        val n = pts.size
        var bestInliers = emptyList<PointF>()
        val distThresh = 2.6f

        // Deterministic pair sampling (fast & reproducible — zero randomness!)
        val step = max(1, n / 12)
        for (i in 0 until n step step) {
            val p1 = pts[i]
            for (j in (i + max(2, n / 4)) until n step step) {
                val p2 = pts[j]
                val dx = p2.x - p1.x
                val dy = p2.y - p1.y
                val len = hypot(dx, dy)
                if (len < 12f) continue
                // Enforce expected orientation (within ±18° of horizontal or vertical)
                val angle = abs(atan2(dy.toDouble(), dx.toDouble()))
                val validOrientation = if (horizontal) {
                    angle < Math.toRadians(18.0) || angle > PI - Math.toRadians(18.0)
                } else {
                    abs(angle - PI * 0.5) < Math.toRadians(18.0)
                }
                if (!validOrientation) continue

                val a = -dy / len
                val b = dx / len
                val c = -(a * p1.x + b * p1.y)

                val inliers = ArrayList<PointF>(n)
                for (k in 0 until n) {
                    val p = pts[k]
                    if (abs(a * p.x + b * p.y + c) <= distThresh) {
                        inliers.add(p)
                    }
                }
                if (inliers.size > bestInliers.size) {
                    bestInliers = inliers
                }
            }
        }
        if (bestInliers.size < 4) return null

        // Refine line with exact total least squares (PCA eigenvector) on all inliers!
        var mx = 0f
        var my = 0f
        for (p in bestInliers) { mx += p.x; my += p.y }
        mx /= bestInliers.size
        my /= bestInliers.size

        var sxx = 0f
        var syy = 0f
        var sxy = 0f
        for (p in bestInliers) {
            val dx = p.x - mx
            val dy = p.y - my
            sxx += dx * dx
            syy += dy * dy
            sxy += dx * dy
        }
        val theta = 0.5 * atan2(2.0 * sxy, (sxx - syy).toDouble())
        val vx = cos(theta).toFloat()
        val vy = sin(theta).toFloat()
        val a = -vy
        val b = vx
        val c = -(a * mx + b * my)
        return Line2D(a, b, c, bestInliers.size.toFloat() / n)
    }

    private fun intersectLines(l1: Line2D, l2: Line2D): PointF? {
        val det = l1.a * l2.b - l2.a * l1.b
        if (abs(det) < 1e-4f) return null
        val x = (l1.b * l2.c - l2.b * l1.c) / det
        val y = (l2.a * l1.c - l1.a * l2.c) / det
        return PointF(x, y)
    }

    private fun isConvexQuad(tl: PointF, tr: PointF, br: PointF, bl: PointF): Boolean {
        fun cross(o: PointF, a: PointF, b: PointF): Float =
            (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        val c1 = cross(tl, tr, br)
        val c2 = cross(tr, br, bl)
        val c3 = cross(br, bl, tl)
        val c4 = cross(bl, tl, tr)
        return (c1 > 0 && c2 > 0 && c3 > 0 && c4 > 0) || (c1 < 0 && c2 < 0 && c3 < 0 && c4 < 0)
    }

    // ======================== MULTI-FRAME ALIGNMENT & GLARE REMOVAL ========================

    private fun measureSharpness(bmp: Bitmap): Float {
        val sw = 160
        val sh = 100
        val small = bmp.scale(sw, sh, filter = false)
        val px = IntArray(sw * sh)
        small.getPixels(px, 0, sw, 0, 0, sw, sh)
        if (small !== bmp) small.recycle()
        var energy = 0f
        for (y in 1 until sh - 1) {
            val row = y * sw
            for (x in 1 until sw - 1) {
                val c = Color.green(px[row + x])
                val r = Color.green(px[row + x + 1])
                val d = Color.green(px[row + sw + x])
                energy += abs(c - r) + abs(c - d)
            }
        }
        return energy / (sw * sh)
    }

    /**
     * Coarse-to-fine translation alignment between two homography-warped 1024x646 frames
     * minimizing L1 edge-gradient difference (invariant to moving specular glare!).
     */
    private fun estimateSmallTranslation(ref: Bitmap, cand: Bitmap, maxShiftPx: Int): Pair<Int, Int> {
        val sw = 256
        val sh = 162
        val scale = ref.width.toFloat() / sw
        val maxS = (maxShiftPx / scale).roundToInt().coerceIn(2, 6)

        val rSmall = ref.scale(sw, sh, filter = true)
        val cSmall = cand.scale(sw, sh, filter = true)
        val rPx = IntArray(sw * sh)
        val cPx = IntArray(sw * sh)
        rSmall.getPixels(rPx, 0, sw, 0, 0, sw, sh)
        cSmall.getPixels(cPx, 0, sw, 0, 0, sw, sh)
        if (rSmall !== ref) rSmall.recycle()
        if (cSmall !== cand) cSmall.recycle()

        // Use edge magnitude maps so bright glare blobs don't bias alignment!
        fun gradMap(p: IntArray): IntArray {
            val g = IntArray(sw * sh)
            for (y in 1 until sh - 1) {
                val row = y * sw
                for (x in 1 until sw - 1) {
                    val v = Color.green(p[row + x])
                    g[row + x] = abs(v - Color.green(p[row + x + 1])) + abs(v - Color.green(p[row + sw + x]))
                }
            }
            return g
        }
        val rg = gradMap(rPx)
        val cg = gradMap(cPx)

        var bestDx = 0
        var bestDy = 0
        var bestErr = Long.MAX_VALUE
        for (dy in -maxS..maxS) {
            for (dx in -maxS..maxS) {
                var err = 0L
                for (y in (maxS + 4) until (sh - maxS - 4) step 2) {
                    val rRow = y * sw
                    val cRow = (y - dy) * sw
                    for (x in (maxS + 4) until (sw - maxS - 4) step 2) {
                        err += abs(rg[rRow + x] - cg[cRow + (x - dx)])
                    }
                }
                if (err < bestErr) {
                    bestErr = err
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        return Pair((bestDx * scale).roundToInt(), (bestDy * scale).roundToInt())
    }

    private fun shiftBitmap(src: Bitmap, dx: Int, dy: Int): Bitmap {
        if (dx == 0 && dy == 0) return src
        val out = createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(src, dx.toFloat(), dy.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /**
     * Per-pixel specular glare suppression across aligned frames:
     * Overhead reflections raise luminance sharply while washing out saturation.
     * For every pixel (x, y), we sort the N frames by luminance:
     * - If the brightest frame spikes far above the darkest frame (specular reflection!),
     *   we take the darkest non-shadowed pixel (minimum luminance), completely erasing glare!
     * - Otherwise (no glare at that pixel), we take the clean median to suppress camera sensor noise.
     */
    private fun fuseAlignedFramesRemoveGlare(aligned: List<Bitmap>): Bitmap {
        val w = aligned.first().width
        val h = aligned.first().height
        val n = aligned.size
        val arrays = Array(n) { i ->
            IntArray(w * h).also { aligned[i].getPixels(it, 0, w, 0, 0, w, h) }
        }
        val out = IntArray(w * h)
        val lumas = IntArray(n)
        val order = IntArray(n)

        for (i in 0 until w * h) {
            for (k in 0 until n) {
                val p = arrays[k][i]
                lumas[k] = (Color.red(p) * 77 + Color.green(p) * 150 + Color.blue(p) * 29) shr 8
                order[k] = k
            }
            // Insertion sort small N (2..5) by luminance ascending
            for (a in 1 until n) {
                val keyIdx = order[a]
                val keyL = lumas[keyIdx]
                var b = a - 1
                while (b >= 0 && lumas[order[b]] > keyL) {
                    order[b + 1] = order[b]
                    b--
                }
                order[b + 1] = keyIdx
            }

            val minIdx = order[0]
            val maxIdx = order[n - 1]
            val spread = lumas[maxIdx] - lumas[minIdx]

            out[i] = if (spread >= 24 && lumas[maxIdx] >= 175) {
                // Specular glare detected on at least one frame -> pick cleanest low-glare pixel!
                arrays[minIdx][i]
            } else {
                // Stable lighting -> pick median pixel to cancel noise while preserving razor-sharp edges!
                val medIdx = order[n / 2]
                arrays[medIdx][i]
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}
