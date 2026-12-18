package com.example.util

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.util.Base64
import androidx.core.graphics.scale
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class ExtractedCustomSymbol(
    val glyphData: String,
    val label: String,
    val normX: Float = 0.80f,
    val normY: Float = 0.24f,
    val normScale: Float = 0.20f
)

data class DecodedSymbolGlyph(
    val size: Int,
    val pixels: ByteArray, // V1/V2/preset: 0=empty, 1=ink, 2=accent. V3 (isTriColor): 0=empty, 1=secondary, 2=accent, 3=ink
    val isTriColor: Boolean = false
)

/**
 * 100% On-Device Offline Custom Card Symbol / Emblem Extractor.
 *
 * Uses ML Kit OCR text bounding boxes + barcode boxes + detected chip box as exclusion masks
 * so real text/numbers/QR codes are ignored, then locates the strongest cohesive graphic symbol
 * or logo on the card front, preserves its exact normalized (x, y, scale) position on the card,
 * cleans noise with morphological filtering, and quantizes it into a high-resolution 64x64
 * 3-color palette-mapped flat emblem rendered flush as part of the base card surface.
 */
object CardSymbolExtractor {

    private const val MAP_W = 192
    private const val MAP_H = 122
    private const val GLYPH_SIZE_V1 = 28
    private const val GLYPH_SIZE_V2 = 48
    private const val GLYPH_SIZE_V3 = 64
    private const val GLYPH_SIZE = 96
    private const val VERSION_BYTE_V1: Byte = 1
    private const val VERSION_BYTE_V2: Byte = 2
    private const val VERSION_BYTE_V3: Byte = 3
    private const val VERSION_BYTE: Byte = 4

    fun extractCustomSymbol(
        frontBitmap: Bitmap,
        excludedRects: List<Rect>,
        secondaryHex: Long? = null,
        accentHex: Long? = null
    ): ExtractedCustomSymbol? {
        return runCatching {
            val srcW = frontBitmap.width.coerceAtLeast(1)
            val srcH = frontBitmap.height.coerceAtLeast(1)

            val mapBmp = frontBitmap.scale(MAP_W, MAP_H)
            val mapPixels = IntArray(MAP_W * MAP_H)
            mapBmp.getPixels(mapPixels, 0, MAP_W, 0, 0, MAP_W, MAP_H)
            mapBmp.recycle()

            // 1. Build exclusion mask for component-level rejection (NEVER slice through the middle of a symbol!)
            val excluded = BooleanArray(MAP_W * MAP_H)
            val marginX = (MAP_W * 0.025f).toInt()
            val marginY = (MAP_H * 0.030f).toInt()

            val scaleX = MAP_W.toFloat() / srcW
            val scaleY = MAP_H.toFloat() / srcH
            for (rect in excludedRects) {
                val left = ((rect.left * scaleX).toInt() - 2).coerceIn(0, MAP_W - 1)
                val top = ((rect.top * scaleY).toInt() - 2).coerceIn(0, MAP_H - 1)
                val right = ((rect.right * scaleX).toInt() + 2).coerceIn(0, MAP_W - 1)
                val bottom = ((rect.bottom * scaleY).toInt() + 2).coerceIn(0, MAP_H - 1)
                for (y in top..bottom) {
                    val row = y * MAP_W
                    for (x in left..right) {
                        excluded[row + x] = true
                    }
                }
            }

            // 2. Estimate local cell background color across a 6x4 grid (handles multi-color cards cleanly!)
            val gridCols = 6
            val gridRows = 4
            val cellBgR = FloatArray(gridCols * gridRows)
            val cellBgG = FloatArray(gridCols * gridRows)
            val cellBgB = FloatArray(gridCols * gridRows)

            for (gy in 0 until gridRows) {
                val y0 = gy * MAP_H / gridRows
                val y1 = (gy + 1) * MAP_H / gridRows
                for (gx in 0 until gridCols) {
                    val x0 = gx * MAP_W / gridCols
                    val x1 = (gx + 1) * MAP_W / gridCols
                    val bins = HashMap<Int, Int>()
                    var bestBin = 0
                    var bestCount = -1
                    for (y in y0 until y1) {
                        val row = y * MAP_W
                        for (x in x0 until x1) {
                            val px = mapPixels[row + x]
                            val bin = ((Color.red(px) shr 4) shl 8) or
                                ((Color.green(px) shr 4) shl 4) or
                                (Color.blue(px) shr 4)
                            val c = (bins[bin] ?: 0) + 1
                            bins[bin] = c
                            if (c > bestCount) {
                                bestCount = c
                                bestBin = bin
                            }
                        }
                    }
                    val idx = gy * gridCols + gx
                    cellBgR[idx] = (((bestBin shr 8) and 0xF) * 16 + 8).toFloat()
                    cellBgG[idx] = (((bestBin shr 4) and 0xF) * 16 + 8).toFloat()
                    cellBgB[idx] = ((bestBin and 0xF) * 16 + 8).toFloat()
                }
            }

            // 3. Compute foreground contrast + local edge saliency mask
            val fgMask = BooleanArray(MAP_W * MAP_H)
            val edgeMap = FloatArray(MAP_W * MAP_H)
            val luma = FloatArray(MAP_W * MAP_H) { i ->
                val p = mapPixels[i]
                0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)
            }

            for (y in marginY until MAP_H - marginY) {
                val gy = (y * gridRows / MAP_H).coerceIn(0, gridRows - 1)
                for (x in marginX until MAP_W - marginX) {
                    val idx = y * MAP_W + x
                    val gx = (x * gridCols / MAP_W).coerceIn(0, gridCols - 1)
                    val cIdx = gy * gridCols + gx

                    val p = mapPixels[idx]
                    val dist = colorDist(
                        Color.red(p).toFloat(), Color.green(p).toFloat(), Color.blue(p).toFloat(),
                        cellBgR[cIdx], cellBgG[cIdx], cellBgB[cIdx]
                    )
                    val dxL = abs(luma[idx + 1] - luma[idx - 1])
                    val dyL = abs(luma[idx + MAP_W] - luma[idx - MAP_W])
                    val edge = dxL + dyL
                    edgeMap[idx] = edge

                    if (dist > 52f || (dist > 34f && edge > 34f)) {
                        fgMask[idx] = true
                    }
                }
            }

            // 4. Bridge small 1px gaps so multi-part symbols stay grouped into one complete, un-cut emblem
            val bridged = BooleanArray(MAP_W * MAP_H)
            for (y in marginY until MAP_H - marginY) {
                for (x in marginX until MAP_W - marginX) {
                    val idx = y * MAP_W + x
                    if (fgMask[idx]) {
                        bridged[idx] = true
                    } else {
                        var neighbors = 0
                        if (fgMask[idx - 1]) neighbors++
                        if (fgMask[idx + 1]) neighbors++
                        if (fgMask[idx - MAP_W]) neighbors++
                        if (fgMask[idx + MAP_W]) neighbors++
                        if (neighbors >= 2) bridged[idx] = true
                    }
                }
            }

            // 5. Connected-component search for the strongest compact custom symbol/emblem
            val visited = BooleanArray(MAP_W * MAP_H)
            val queue = ArrayDeque<Int>()
            var bestScore = -1f
            var bestRect: Rect? = null
            var bestLabel = "Custom Symbol"

            for (y in 1 until MAP_H - 1) {
                for (x in 1 until MAP_W - 1) {
                    val startIdx = y * MAP_W + x
                    if (!bridged[startIdx] || visited[startIdx]) continue

                    visited[startIdx] = true
                    queue.clear()
                    queue.add(startIdx)

                    var minX = x
                    var maxX = x
                    var minY = y
                    var maxY = y
                    var area = 0
                    var fgCoreCount = 0
                    var excludedOverlap = 0
                    var edgeSum = 0f

                    while (queue.isNotEmpty()) {
                        val cur = queue.removeFirst()
                        val cx = cur % MAP_W
                        val cy = cur / MAP_W
                        area++
                        if (fgMask[cur]) {
                            fgCoreCount++
                            if (excluded[cur]) excludedOverlap++
                        }
                        edgeSum += edgeMap[cur]

                        if (cx < minX) minX = cx
                        if (cx > maxX) maxX = cx
                        if (cy < minY) minY = cy
                        if (cy > maxY) maxY = cy

                        for (ny in max(marginY, cy - 2)..min(MAP_H - marginY - 1, cy + 2)) {
                            val row = ny * MAP_W
                            for (nx in max(marginX, cx - 2)..min(MAP_W - marginX - 1, cx + 2)) {
                                val nIdx = row + nx
                                if (bridged[nIdx] && !visited[nIdx]) {
                                    visited[nIdx] = true
                                    queue.add(nIdx)
                                }
                            }
                        }
                    }

                    // Reject components that belong to OCR text/barcode/chip (never slice them in half!)
                    val overlapRatio = excludedOverlap.toFloat() / fgCoreCount.coerceAtLeast(1)
                    if (overlapRatio > 0.18f) continue

                    // Reject decorative stripes/ribbons bleeding off the card edges so we never extract cut-off ribbon pieces!
                    val touchesOuterBorder = minX <= marginX + 1 || maxX >= MAP_W - marginX - 2 ||
                        minY <= marginY + 1 || maxY >= MAP_H - marginY - 2
                    if (touchesOuterBorder) continue

                    val bw = maxX - minX + 1
                    val bh = maxY - minY + 1
                    // Filter out tiny specks, long horizontal text strips, AND huge background blocks
                    if (bw < 10 || bh < 10) continue
                    if (bw > (MAP_W * 0.42f).toInt() || bh > (MAP_H * 0.56f).toInt()) continue
                    val aspect = bw.toFloat() / bh.toFloat()
                    if (aspect < 0.42f || aspect > 2.25f) continue

                    val fillRatio = fgCoreCount.toFloat() / (bw * bh).coerceAtLeast(1)
                    if (fillRatio < 0.12f || fillRatio > 0.86f) continue

                    val meanEdge = edgeSum / area.coerceAtLeast(1)
                    if (meanEdge < 11f) continue

                    // Measure chromatic richness inside the candidate bounding box so vivid logos beat dull shadows
                    var satSum = 0f
                    var satCount = 0
                    val hsv = FloatArray(3)
                    for (sy in minY..maxY) {
                        val sRow = sy * MAP_W
                        for (sx in minX..maxX) {
                            val sIdx = sRow + sx
                            if (fgMask[sIdx]) {
                                val sp = mapPixels[sIdx]
                                Color.RGBToHSV(Color.red(sp), Color.green(sp), Color.blue(sp), hsv)
                                satSum += hsv[1]
                                satCount++
                            }
                        }
                    }
                    val meanSat = if (satCount > 0) satSum / satCount else 0f
                    val chromaBonus = 1.0f + meanSat * 0.85f

                    val centerX = (minX + maxX) * 0.5f / MAP_W
                    val centerY = (minY + maxY) * 0.5f / MAP_H
                    val aspectBonus = 1.32f - abs(1.0f - aspect).coerceAtMost(0.75f) * 0.52f
                    val sizeBonus = sqrt(fgCoreCount.toFloat()).coerceAtMost(36f)
                    // Strongly prefer true corner brand emblems (top-left, top-right, bottom corners) and penalize center clutter
                    val inTopLeft = centerX < 0.36f && centerY < 0.40f
                    val inTopRight = centerX > 0.64f && centerY < 0.40f
                    val inBottomCorner = (centerX < 0.34f || centerX > 0.66f) && centerY > 0.62f
                    val inCenterClutter = centerX in 0.34f..0.66f && centerY in 0.32f..0.70f
                    val cornerBonus = when {
                        inTopLeft -> 1.55f
                        inTopRight -> 1.42f
                        inBottomCorner -> 1.26f
                        inCenterClutter -> 0.62f
                        else -> 1.02f
                    }
                    val score = sizeBonus * aspectBonus * cornerBonus * chromaBonus * (meanEdge / 26f).coerceIn(0.65f, 2.25f)

                    if (score > bestScore) {
                        bestScore = score
                        bestRect = Rect(minX, minY, maxX + 1, maxY + 1)
                        bestLabel = when {
                            centerX > 0.62f && centerY < 0.42f -> "Top-Right Emblem"
                            centerX < 0.38f && centerY < 0.42f -> "Top-Left Emblem"
                            centerX > 0.62f && centerY > 0.58f -> "Bottom-Right Emblem"
                            centerX < 0.38f && centerY > 0.58f -> "Bottom-Left Emblem"
                            centerX > 0.62f -> "Right Emblem"
                            centerX < 0.38f -> "Left Emblem"
                            else -> "Center Emblem"
                        }
                    }
                }
            }

            val winMapRect = bestRect ?: return null
            if (bestScore < 8.5f) return null

            // 6. Preserve exact true corner/edge normalized coordinates (NEVER pull corner logos inward toward center!)
            val detectedNormX = (((winMapRect.left + winMapRect.right) * 0.5f) / MAP_W).coerceIn(0.08f, 0.92f)
            val detectedNormY = (((winMapRect.top + winMapRect.bottom) * 0.5f) / MAP_H).coerceIn(0.09f, 0.89f)
            val relW = winMapRect.width().toFloat() / MAP_W
            val relH = winMapRect.height().toFloat() / MAP_H
            val detectedNormScale = max(relW * 0.92f, relH * 0.68f).coerceIn(0.14f, 0.32f)

            // 7. Crop winning emblem with generous padding so outer curves/strokes are NEVER cut off!
            val padMap = 6
            val srcLeft = (((winMapRect.left - padMap).coerceAtLeast(0)) / scaleX).toInt().coerceIn(0, srcW - 2)
            val srcTop = (((winMapRect.top - padMap).coerceAtLeast(0)) / scaleY).toInt().coerceIn(0, srcH - 2)
            val srcRight = (((winMapRect.right + padMap).coerceAtMost(MAP_W)) / scaleX).toInt().coerceIn(srcLeft + 2, srcW)
            val srcBottom = (((winMapRect.bottom + padMap).coerceAtMost(MAP_H)) / scaleY).toInt().coerceIn(srcTop + 2, srcH)

            val cropW = (srcRight - srcLeft).coerceAtLeast(2)
            val cropH = (srcBottom - srcTop).coerceAtLeast(2)
            val emblemCrop = Bitmap.createBitmap(frontBitmap, srcLeft, srcTop, cropW, cropH)

            val glyphBytes = vectorizeToFlatGlyph(emblemCrop, secondaryHex, accentHex)
            emblemCrop.recycle()

            val encoded = glyphBytes?.let { encodeGlyph(it) } ?: return null
            ExtractedCustomSymbol(
                glyphData = encoded,
                label = bestLabel,
                normX = detectedNormX,
                normY = detectedNormY,
                normScale = detectedNormScale
            )
        }.getOrNull()
    }

    /**
     * Converts a cropped card emblem into a crisp 96x96 3-color palette-mapped flat glyph with
     * generous 6px safe inner margin so NO outer curve or stroke is ever clipped:
     * 0 = transparent background, 1 = card secondary color, 2 = card accent color, 3 = card ink color.
     */
    private fun vectorizeToFlatGlyph(
        crop: Bitmap,
        secondaryHex: Long?,
        accentHex: Long?
    ): ByteArray? {
        val maxDim = max(crop.width, crop.height).coerceAtLeast(1)
        val innerMax = GLYPH_SIZE - 12
        val targetW = ((crop.width.toFloat() / maxDim) * innerMax).toInt().coerceIn(14, innerMax)
        val targetH = ((crop.height.toFloat() / maxDim) * innerMax).toInt().coerceIn(14, innerMax)

        val scaled = crop.scale(targetW, targetH)
        val px = IntArray(targetW * targetH)
        scaled.getPixels(px, 0, targetW, 0, 0, targetW, targetH)
        scaled.recycle()

        // Estimate background color via dominant color bin (histogram mode) of the 2px outer perimeter ring
        // so stray edge shadows or nearby tints NEVER pollute the background color and eat into the logo!
        val perimBins = HashMap<Int, Int>()
        val perimR = HashMap<Int, Long>()
        val perimG = HashMap<Int, Long>()
        val perimB = HashMap<Int, Long>()
        var bestBin = 0
        var bestBinCount = -1
        for (y in 0 until targetH) {
            for (x in 0 until targetW) {
                if (x <= 1 || y <= 1 || x >= targetW - 2 || y >= targetH - 2) {
                    val p = px[y * targetW + x]
                    val r = Color.red(p)
                    val g = Color.green(p)
                    val b = Color.blue(p)
                    val bin = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
                    val c = (perimBins[bin] ?: 0) + 1
                    perimBins[bin] = c
                    perimR[bin] = (perimR[bin] ?: 0L) + r
                    perimG[bin] = (perimG[bin] ?: 0L) + g
                    perimB[bin] = (perimB[bin] ?: 0L) + b
                    if (c > bestBinCount) {
                        bestBinCount = c
                        bestBin = bin
                    }
                }
            }
        }
        val bgR = if (bestBinCount > 0) (perimR[bestBin] ?: 0L).toFloat() / bestBinCount else 255f
        val bgG = if (bestBinCount > 0) (perimG[bestBin] ?: 0L).toFloat() / bestBinCount else 255f
        val bgB = if (bestBinCount > 0) (perimB[bestBin] ?: 0L).toFloat() / bestBinCount else 255f

        // Compute color distance of every pixel from perimeter background + adaptive threshold
        val dists = FloatArray(targetW * targetH)
        var maxDist = 1f
        for (i in px.indices) {
            val p = px[i]
            val d = colorDist(Color.red(p).toFloat(), Color.green(p).toFloat(), Color.blue(p).toFloat(), bgR, bgG, bgB)
            dists[i] = d
            if (d > maxDist) maxDist = d
        }
        if (maxDist < 48f) return null

        val threshold = (maxDist * 0.30f).coerceIn(30f, 96f)
        val rawFg = BooleanArray(targetW * targetH) { i -> dists[i] >= threshold }

        // Morphological 3x3 clean-up: removes stray 1px camera dust & yields smooth crisp emblem contours
        val cleanFg = BooleanArray(targetW * targetH)
        for (y in 0 until targetH) {
            for (x in 0 until targetW) {
                var count = 0
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny !in 0 until targetH) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx !in 0 until targetW) continue
                        if (rawFg[ny * targetW + nx]) count++
                    }
                }
                val idx = y * targetW + x
                cleanFg[idx] = if (rawFg[idx]) count >= 3 else count >= 6
            }
        }

        var fgR = 0f
        var fgG = 0f
        var fgB = 0f
        var fgCount = 0
        for (i in px.indices) {
            if (cleanFg[i]) {
                val p = px[i]
                fgR += Color.red(p)
                fgG += Color.green(p)
                fgB += Color.blue(p)
                fgCount++
            }
        }
        val fillRatio = fgCount.toFloat() / (targetW * targetH).coerceAtLeast(1)
        if (fillRatio < 0.08f || fillRatio > 0.84f) return null

        fgR /= fgCount.coerceAtLeast(1)
        fgG /= fgCount.coerceAtLeast(1)
        fgB /= fgCount.coerceAtLeast(1)

        val secInt = secondaryHex?.toInt()
        val accInt = accentHex?.toInt()
        val bgLuma = (0.299f * bgR + 0.587f * bgG + 0.114f * bgB) / 255f
        val inkR = if (bgLuma > 0.42f) 16f else 244f
        val inkG = if (bgLuma > 0.42f) 20f else 246f
        val inkB = if (bgLuma > 0.42f) 28f else 250f

        val grid = ByteArray(GLYPH_SIZE * GLYPH_SIZE)
        val offsetX = (GLYPH_SIZE - targetW) / 2
        val offsetY = (GLYPH_SIZE - targetH) / 2

        for (y in 0 until targetH) {
            for (x in 0 until targetW) {
                val srcIdx = y * targetW + x
                if (!cleanFg[srcIdx]) continue
                val p = px[srcIdx]
                val pr = Color.red(p).toFloat()
                val pg = Color.green(p).toFloat()
                val pb = Color.blue(p).toFloat()

                val level: Byte = if (secInt != null && accInt != null) {
                    val dSec = colorDist(pr, pg, pb, Color.red(secInt).toFloat(), Color.green(secInt).toFloat(), Color.blue(secInt).toFloat())
                    val dAcc = colorDist(pr, pg, pb, Color.red(accInt).toFloat(), Color.green(accInt).toFloat(), Color.blue(accInt).toFloat())
                    val dInk = colorDist(pr, pg, pb, inkR, inkG, inkB) + 28f // slight preference for brand secondary/accent when close
                    when {
                        dAcc <= dSec && dAcc <= dInk -> 2 // Accent brand color
                        dSec <= dInk -> 1 // Secondary brand color
                        else -> 3 // Crisp contrast ink
                    }
                } else {
                    val distFromMainFg = colorDist(pr, pg, pb, fgR, fgG, fgB)
                    if (distFromMainFg > 82f) 2 else 1
                }
                grid[(offsetY + y) * GLYPH_SIZE + (offsetX + x)] = level
            }
        }
        return grid
    }

    private fun encodeGlyph(grid: ByteArray): String {
        val packedSize = 1 + (grid.size + 3) / 4
        val bytes = ByteArray(packedSize)
        bytes[0] = VERSION_BYTE
        var outIdx = 1
        var i = 0
        while (i < grid.size) {
            val p0 = (grid[i].toInt() and 0x03)
            val p1 = if (i + 1 < grid.size) (grid[i + 1].toInt() and 0x03) else 0
            val p2 = if (i + 2 < grid.size) (grid[i + 2].toInt() and 0x03) else 0
            val p3 = if (i + 3 < grid.size) (grid[i + 3].toInt() and 0x03) else 0
            bytes[outIdx++] = ((p0 shl 6) or (p1 shl 4) or (p2 shl 2) or p3).toByte()
            i += 4
        }
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun decodeGlyph(data: String): DecodedSymbolGlyph? {
        if (data.isBlank()) return null
        return runCatching {
            val bytes = Base64.decode(data, Base64.NO_WRAP)
            if (bytes.size < 2) return null
            val (glyphDim, isTriColor) = when (bytes[0]) {
                VERSION_BYTE -> Pair(GLYPH_SIZE, true)
                VERSION_BYTE_V3 -> Pair(GLYPH_SIZE_V3, true)
                VERSION_BYTE_V2 -> Pair(GLYPH_SIZE_V2, false)
                VERSION_BYTE_V1 -> Pair(GLYPH_SIZE_V1, false)
                else -> return null
            }
            val total = glyphDim * glyphDim
            val pixels = ByteArray(total)
            var outIdx = 0
            for (bIdx in 1 until bytes.size) {
                val v = bytes[bIdx].toInt() and 0xFF
                if (outIdx < total) pixels[outIdx++] = ((v shr 6) and 0x03).toByte()
                if (outIdx < total) pixels[outIdx++] = ((v shr 4) and 0x03).toByte()
                if (outIdx < total) pixels[outIdx++] = ((v shr 2) and 0x03).toByte()
                if (outIdx < total) pixels[outIdx++] = (v and 0x03).toByte()
            }
            DecodedSymbolGlyph(size = glyphDim, pixels = pixels, isTriColor = isTriColor)
        }.getOrNull()
    }

    private fun colorDist(r1: Float, g1: Float, b1: Float, r2: Float, g2: Float, b2: Float): Float {
        val rMean = (r1 + r2) * 0.5f
        val dr = r1 - r2
        val dg = g1 - g2
        val db = b1 - b2
        return sqrt((2f + rMean / 256f) * dr * dr + 4f * dg * dg + (2f + (255f - rMean) / 256f) * db * db)
    }
}
