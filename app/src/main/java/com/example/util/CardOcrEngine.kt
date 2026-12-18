package com.example.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import com.example.data.model.BarcodeType
import com.example.data.model.PassCategory
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A single OCR token (word/number group) with normalized card coordinates (0f..1f)
 * and ML Kit recognition confidence.
 */
data class OcrTokenBox(
    val text: String,
    val normLeft: Float,
    val normTop: Float,
    val normRight: Float,
    val normBottom: Float,
    val confidence: Float
) {
    val normCenterY: Float get() = (normTop + normBottom) * 0.5f
    val normHeight: Float get() = (normBottom - normTop).coerceAtLeast(0.004f)
    val normWidth: Float get() = (normRight - normLeft).coerceAtLeast(0.004f)
    val approxCharWidth: Float get() = normWidth / text.length.coerceAtLeast(1)
}

/**
 * A visually reconstructed horizontal text segment on the card face
 * (left-to-right within its true visual row, never scrambled by ML Kit textBlocks).
 */
data class VisualOcrLine(
    val text: String,
    val normLeft: Float,
    val normTop: Float,
    val normRight: Float,
    val normBottom: Float,
    val confidence: Float,
    val passAgreementCount: Int = 1
) {
    val normCenterX: Float get() = (normLeft + normRight) * 0.5f
    val normCenterY: Float get() = (normTop + normBottom) * 0.5f
    val normHeight: Float get() = (normBottom - normTop).coerceAtLeast(0.005f)
    val normWidth: Float get() = (normRight - normLeft).coerceAtLeast(0.005f)
}

data class ParsedCardOcr(
    val title: String,
    val issuer: String,
    val subtitle: String,
    val detectedNumber: String,
    val fields: Map<String, String>,
    val category: PassCategory,
    val cleanFrontNotes: List<String>,
    val cleanBackNotes: List<String>
)

/**
 * 100% Offline High-Accuracy Card OCR Preprocessing, Row Reconstruction,
 * Multi-Pass Consensus Voting, Character Disambiguation & Semantic Card Parsing Engine.
 */
object CardOcrEngine {

    // ======================== IMAGE PREPROCESSING FOR MULTI-PASS OCR ========================

    /**
     * Ensures cropped card bitmap has enough resolution (~1440px wide) so small embossed/printed
     * characters have crisp pixel height for ML Kit Latin text recognition.
     */
    fun prepareOcrBaseBitmap(source: Bitmap): Bitmap {
        val targetMinWidth = 1440
        val targetMaxWidth = 2000
        return when {
            source.width < targetMinWidth -> {
                val scale = targetMinWidth.toFloat() / source.width.coerceAtLeast(1)
                source.scale(
                    (source.width * scale).roundToInt().coerceAtLeast(1),
                    (source.height * scale).roundToInt().coerceAtLeast(1),
                    filter = true
                )
            }
            source.width > targetMaxWidth -> {
                val scale = targetMaxWidth.toFloat() / source.width
                source.scale(
                    (source.width * scale).roundToInt().coerceAtLeast(1),
                    (source.height * scale).roundToInt().coerceAtLeast(1),
                    filter = true
                )
            }
            else -> source
        }
    }

    /**
     * Measures average card luminance (0..1) so we know whether to trigger an inverted contrast pass
     * (crucial for white/silver/gold text on dark/black/navy cards).
     */
    fun estimateAverageLuminance(bitmap: Bitmap): Float {
        val sw = 64
        val sh = 40
        val thumb = bitmap.scale(sw, sh, filter = true)
        val px = IntArray(sw * sh)
        thumb.getPixels(px, 0, sw, 0, 0, sw, sh)
        thumb.recycle()
        var sum = 0.0
        for (c in px) {
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            sum += (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
        }
        return (sum / px.size.coerceAtLeast(1)).toFloat()
    }

    /**
     * Pass 2: Grayscale + Percentile Histogram Stretch + 3x3 Unsharp Mask sharpening.
     * Dramatic accuracy boost on embossed metallic digits, glossy reflections, and low-contrast prints.
     */
    fun createSharpenedContrastBitmap(source: Bitmap, invert: Boolean = false): Bitmap {
        val w = source.width
        val h = source.height
        val src = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)

        val luma = IntArray(w * h)
        val hist = IntArray(256)
        for (i in src.indices) {
            val c = src[i]
            val y = ((77 * Color.red(c) + 150 * Color.green(c) + 29 * Color.blue(c)) shr 8).coerceIn(0, 255)
            luma[i] = y
            hist[y]++
        }

        // Compute 3rd and 97th percentile for robust glare-resistant contrast stretch
        val total = src.size.coerceAtLeast(1)
        val lowTarget = (total * 0.03f).toInt()
        val highTarget = (total * 0.97f).toInt()
        var acc = 0
        var lowVal = 0
        var highVal = 255
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= lowTarget) {
                lowVal = v
                break
            }
        }
        acc = 0
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= highTarget) {
                highVal = v
                break
            }
        }
        val span = (highVal - lowVal).coerceAtLeast(24).toFloat()

        // Normalize luma with percentile stretch (+ optional inversion for dark cards)
        val stretched = IntArray(w * h)
        for (i in luma.indices) {
            var norm = (((luma[i] - lowVal) / span) * 255f).toInt().coerceIn(0, 255)
            if (invert) norm = 255 - norm
            stretched[i] = norm
        }

        // Fast 3x3 Unsharp Mask (sharp = center * 2.1 - boxAvg * 1.1) to crisp up embossed digit edges
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val yUp = if (y > 0) (y - 1) * w else 0
            val yMid = y * w
            val yDn = if (y < h - 1) (y + 1) * w else (h - 1) * w
            for (x in 0 until w) {
                val xL = if (x > 0) x - 1 else 0
                val xR = if (x < w - 1) x + 1 else w - 1
                val center = stretched[yMid + x]
                val avg = (
                    stretched[yUp + xL] + stretched[yUp + x] + stretched[yUp + xR] +
                        stretched[yMid + xL] + center + stretched[yMid + xR] +
                        stretched[yDn + xL] + stretched[yDn + x] + stretched[yDn + xR]
                    ) / 9
                val sharp = (center + ((center - avg) * 1.15f).toInt()).coerceIn(0, 255)
                out[yMid + x] = (0xFF shl 24) or (sharp shl 16) or (sharp shl 8) or sharp
            }
        }

        return createBitmap(w, h).apply {
            setPixels(out, 0, w, 0, 0, w, h)
        }
    }

    /**
     * Fast high-contrast grayscale bitmap for multi-pass barcode scanning.
     */
    fun createHighContrastBarcodeBitmap(source: Bitmap): Bitmap? = runCatching {
        val targetW = (source.width * 1.35f).toInt().coerceIn(900, 1800)
        val targetH = (source.height * 1.35f).toInt().coerceIn(560, 1200)
        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val cm = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.65f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        cm.postConcat(
            ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(source, null, Rect(0, 0, targetW, targetH), paint)
        out
    }.getOrNull()

    // ======================== VISUAL ROW RECONSTRUCTION (ZERO JUMBLING!) ========================

    /**
     * Reconstructs true visual reading lines from raw OCR element bounding boxes:
     * 1. Ignores ML Kit's arbitrary textBlock order (which scrambles columns & splits card numbers!)
     * 2. Clusters elements onto true horizontal visual rows by Y-center & vertical overlap
     * 3. Sorts each row strictly left-to-right
     * 4. Merges horizontally contiguous tokens (including 4-digit card-number groups with wider gaps)
     * 5. Splits wide multi-column gaps into separate clean segments so left/right labels stay distinct
     */
    fun reconstructVisualLines(tokens: List<OcrTokenBox>): List<VisualOcrLine> {
        val valid = tokens.filter { tok ->
            val cleaned = tok.text.trim()
            cleaned.isNotEmpty() &&
                tok.normHeight >= 0.011f &&
                tok.normWidth >= 0.005f &&
                tok.confidence >= 0.22f
        }
        if (valid.isEmpty()) return emptyList()

        // Sort top-to-bottom by center Y, then left-to-right
        val sortedByY = valid.sortedWith(compareBy<OcrTokenBox> { it.normCenterY }.thenBy { it.normLeft })

        // Cluster tokens into true horizontal visual rows
        val rows = mutableListOf<MutableList<OcrTokenBox>>()
        for (tok in sortedByY) {
            var bestRowIdx = -1
            var bestScore = Float.MAX_VALUE
            for (rIdx in rows.indices) {
                val row = rows[rIdx]
                val rowCenterY = row.map { it.normCenterY }.average().toFloat()
                val rowMedH = row.map { it.normHeight }.sorted()[row.size / 2]
                val yDiff = abs(tok.normCenterY - rowCenterY)
                val maxH = max(tok.normHeight, rowMedH)
                val minH = min(tok.normHeight, rowMedH)
                val vertOverlap = (min(tok.normBottom, row.maxOf { it.normBottom }) -
                    max(tok.normTop, row.minOf { it.normTop })) / minH.coerceAtLeast(0.005f)

                val heightRatio = maxH / minH.coerceAtLeast(0.005f)
                val sameRow = (yDiff <= maxH * 0.52f || vertOverlap >= 0.45f) && heightRatio <= 2.35f
                if (sameRow && yDiff < bestScore) {
                    bestScore = yDiff
                    bestRowIdx = rIdx
                }
            }
            if (bestRowIdx >= 0) {
                rows[bestRowIdx].add(tok)
            } else {
                rows.add(mutableListOf(tok))
            }
        }

        // Order rows strictly top-to-bottom
        rows.sortBy { r -> r.map { it.normCenterY }.average() }

        val result = mutableListOf<VisualOcrLine>()
        for (row in rows) {
            row.sortBy { it.normLeft }
            val segments = mutableListOf<MutableList<OcrTokenBox>>()
            for (tok in row) {
                val currentSeg = segments.lastOrNull()
                if (currentSeg == null) {
                    segments.add(mutableListOf(tok))
                    continue
                }
                val prev = currentSeg.last()
                val gap = tok.normLeft - prev.normRight
                val refCharW = ((prev.approxCharWidth + tok.approxCharWidth) * 0.5f)
                    .coerceIn(0.008f, 0.055f)
                val bothNumericLike = isMostlyNumericToken(prev.text) && isMostlyNumericToken(tok.text)
                val sameDigitHeight = (max(prev.normHeight, tok.normHeight) / min(prev.normHeight, tok.normHeight).coerceAtLeast(0.005f)) <= 1.42f
                val isDateAndYear = prev.text.contains("/") && tok.text.matches(Regex("""\d{4}"""))
                // Allow wider gaps between card-number / club-code blocks (e.g. "620 080   8307281 007"
                // or "4532  8910  2345  6789") and MM/DD  YYYY dates, while keeping side-by-side text
                // column headers (MEMBER SINCE   VALID THRU) cleanly separated!
                val maxMergeGap = when {
                    bothNumericLike && sameDigitHeight -> max(refCharW * 6.2f, 0.165f)
                    bothNumericLike || isDateAndYear -> max(refCharW * 4.2f, 0.115f)
                    else -> max(refCharW * 2.15f, 0.028f)
                }

                if (gap <= maxMergeGap) {
                    currentSeg.add(tok)
                } else {
                    segments.add(mutableListOf(tok))
                }
            }

            for (seg in segments) {
                val mergedText = seg.joinToString(" ") { it.text.trim() }.replace(Regex("\\s+"), " ").trim()
                if (mergedText.isEmpty()) continue
                val avgConf = seg.map { it.confidence }.average().toFloat()
                result.add(
                    VisualOcrLine(
                        text = mergedText,
                        normLeft = seg.minOf { it.normLeft },
                        normTop = seg.minOf { it.normTop },
                        normRight = seg.maxOf { it.normRight },
                        normBottom = seg.maxOf { it.normBottom },
                        confidence = avgConf,
                        passAgreementCount = 1
                    )
                )
            }
        }
        return result
    }

    // ======================== MULTI-PASS SPATIAL CONSENSUS FUSION ========================

    /**
     * Fuses visual lines from multiple OCR passes (Pass 1 Raw, Pass 2 Sharpened, Pass 3 Inverted)
     * by matching overlapping bounding boxes and performing confidence-weighted voting + character
     * disambiguation so misread digits & letters are corrected instead of mumbled.
     */
    fun fuseMultiPassLines(passLineLists: List<List<VisualOcrLine>>): List<VisualOcrLine> {
        val nonEmptyPasses = passLineLists.filter { it.isNotEmpty() }
        if (nonEmptyPasses.isEmpty()) return emptyList()
        if (nonEmptyPasses.size == 1) {
            return nonEmptyPasses.first()
                .map { cleanAndDisambiguateLine(it) }
                .filter { !isOcrNoiseLine(it) }
        }

        // Cluster matching line boxes across passes
        data class PassCandidate(val passIdx: Int, val line: VisualOcrLine)
        val clusters = mutableListOf<MutableList<PassCandidate>>()

        nonEmptyPasses.forEachIndexed { passIdx, lines ->
            for (line in lines) {
                var bestClusterIdx = -1
                var bestOverlap = 0f
                for (cIdx in clusters.indices) {
                    val cluster = clusters[cIdx]
                    if (cluster.any { it.passIdx == passIdx }) continue // max 1 per pass in a cluster
                    val rep = cluster.first().line
                    val ov = boxMatchScore(rep, line)
                    if (ov > 0.34f && ov > bestOverlap) {
                        bestOverlap = ov
                        bestClusterIdx = cIdx
                    }
                }
                if (bestClusterIdx >= 0) {
                    clusters[bestClusterIdx].add(PassCandidate(passIdx, line))
                } else {
                    clusters.add(mutableListOf(PassCandidate(passIdx, line)))
                }
            }
        }

        val fused = mutableListOf<VisualOcrLine>()
        for (cluster in clusters) {
            val candidates = cluster.map { it.line }
            val agreementCount = candidates.size
            // Reject weak single-pass glare/pattern hallucinations when multiple OCR passes ran!
            if (agreementCount == 1 && nonEmptyPasses.size >= 2) {
                val solo = candidates.first()
                val alnum = solo.text.count { it.isLetterOrDigit() }
                val isUsefulSolo = (DATE_REGEX.containsMatchIn(solo.text) || PHONE_REGEX.containsMatchIn(solo.text) ||
                    solo.text.trim().matches(Regex("""\d{4}""")))
                if (!isUsefulSolo && (solo.confidence < 0.68f || alnum < 3 || isLikelyGibberishText(solo.text))) continue
            } else if (agreementCount == 1) {
                val solo = candidates.first()
                if (solo.confidence < 0.48f) continue
            }

            val chosenText = voteBestLineText(candidates)
            val bestBox = candidates.maxByOrNull { it.confidence } ?: candidates.first()
            val maxConf = candidates.maxOf { it.confidence }
            val avgConf = candidates.map { it.confidence }.average().toFloat()
            val fusedConf = (avgConf * 0.55f + maxConf * 0.45f + if (agreementCount >= 2) 0.08f else 0f)
                .coerceAtMost(1f)

            val candidateLine = VisualOcrLine(
                text = chosenText,
                normLeft = bestBox.normLeft,
                normTop = bestBox.normTop,
                normRight = bestBox.normRight,
                normBottom = bestBox.normBottom,
                confidence = fusedConf,
                passAgreementCount = agreementCount
            )
            val cleaned = cleanAndDisambiguateLine(candidateLine)
            if (!isOcrNoiseLine(cleaned)) {
                fused.add(cleaned)
            }
        }

        // Deduplicate near-identical lines in overlapping bands, keeping top-to-bottom left-to-right order
        val ordered = fused.sortedWith(compareBy<VisualOcrLine> { (it.normCenterY * 22f).toInt() }.thenBy { it.normLeft })
        val deduped = mutableListOf<VisualOcrLine>()
        for (line in ordered) {
            val duplicate = deduped.any { existing ->
                val sameNorm = existing.text.equals(line.text, ignoreCase = true)
                val closeY = abs(existing.normCenterY - line.normCenterY) < 0.07f
                sameNorm && closeY
            }
            if (!duplicate) deduped.add(line)
        }
        return deduped
    }

    private fun boxMatchScore(a: VisualOcrLine, b: VisualOcrLine): Float {
        val interL = max(a.normLeft, b.normLeft)
        val interT = max(a.normTop, b.normTop)
        val interR = min(a.normRight, b.normRight)
        val interB = min(a.normBottom, b.normBottom)
        if (interR <= interL || interB <= interT) return 0f

        val interH = interB - interT
        val minH = min(a.normHeight, b.normHeight).coerceAtLeast(0.005f)
        val vertOverlap = interH / minH
        if (vertOverlap < 0.45f) return 0f

        val interW = interR - interL
        val minW = min(a.normWidth, b.normWidth).coerceAtLeast(0.005f)
        val horizOverlap = interW / minW
        if (horizOverlap < 0.40f) return 0f

        val interArea = interW * interH
        val unionArea = (a.normWidth * a.normHeight + b.normWidth * b.normHeight - interArea).coerceAtLeast(1e-5f)
        val iou = interArea / unionArea
        return max(iou, min(vertOverlap, horizOverlap) * 0.78f)
    }

    private fun voteBestLineText(candidates: List<VisualOcrLine>): String {
        if (candidates.size == 1) return candidates.first().text

        // First, check exact (case-insensitive) agreement across passes
        val grouped = candidates.groupBy { it.text.uppercase() }
        val exactWinner = grouped.maxByOrNull { (_, list) ->
            list.size * 1.4f + list.map { it.confidence }.sum()
        }
        if (exactWinner != null && exactWinner.value.size >= 2) {
            return exactWinner.value.maxByOrNull { it.confidence }?.text ?: exactWinner.key
        }

        // Next, check if candidates have the exact same normalized character length -> character-level majority vote!
        val normalizedList = candidates.map { c -> c to c.text.trim().replace(Regex("\\s+"), " ") }
        val byLen = normalizedList.groupBy { it.second.length }
        val dominantLenGroup = byLen.maxByOrNull { (len, grp) ->
            grp.size * 1.5f + grp.sumOf { it.first.confidence.toDouble() }.toFloat() + (len.coerceAtMost(24) * 0.02f)
        }
        if (dominantLenGroup != null && dominantLenGroup.value.size >= 2) {
            val grp = dominantLenGroup.value
            val len = dominantLenGroup.key
            val isNumericRegion = grp.any { (_, s) ->
                val alnum = s.count { it.isLetterOrDigit() }.coerceAtLeast(1)
                s.count { it.isDigit() }.toFloat() / alnum >= 0.55f
            }
            val sb = StringBuilder(len)
            for (i in 0 until len) {
                val charWeights = HashMap<Char, Float>()
                for ((line, str) in grp) {
                    val ch = str[i]
                    var w = line.confidence.coerceAtLeast(0.30f)
                    if (isNumericRegion && ch.isDigit()) w += 0.22f
                    if (!isNumericRegion && ch.isLetter()) w += 0.12f
                    charWeights[ch] = (charWeights[ch] ?: 0f) + w
                }
                val bestChar = charWeights.maxByOrNull { it.value }?.key ?: grp.first().second[i]
                sb.append(bestChar)
            }
            return sb.toString()
        }

        // Otherwise pick candidate with highest composite quality score (confidence + valid card-number / Luhn + clean alnum)
        return candidates.maxByOrNull { c ->
            val s = c.text.trim()
            val cleanAlnum = s.count { it.isLetterOrDigit() }
            val digitsOnly = fixNumericToken(s).filter { it.isDigit() }
            val luhnBonus = if (digitsOnly.length in 15..16 && passesLuhn(digitsOnly)) 0.85f else 0f
            val cardLenBonus = if (digitsOnly.length in 12..19) 0.25f else 0f
            val garbagePenalty = s.count { !it.isLetterOrDigit() && it !in " -/#.:,&'()" } * 0.14f
            c.confidence * 1.45f + (cleanAlnum.coerceAtMost(22) * 0.015f) + luhnBonus + cardLenBonus - garbagePenalty
        }?.text ?: candidates.first().text
    }

    // ======================== CONTEXT-AWARE DIGIT & LETTER DISAMBIGUATION ========================

    fun cleanAndDisambiguateLine(line: VisualOcrLine): VisualOcrLine {
        val raw = line.text
            .replace('\u2013', '-')
            .replace('\u2014', '-')
            .replace('\u2018', '\'')
            .replace('\u2019', '\'')
            .replace(Regex("\\s+"), " ")
            .trim()
        if (raw.isEmpty()) return line.copy(text = "")

        val tokens = raw.split(" ")
        val numericGroupCount = tokens.count { tok ->
            val clean = tok.filter { it.isLetterOrDigit() }
            clean.length in 3..6 && isMostlyNumericToken(clean)
        }
        val lineIsCardNumberSequence = numericGroupCount >= 3 ||
            (tokens.size == 1 && raw.length in 10..20 && isMostlyNumericToken(raw))

        val correctedTokens = tokens.mapIndexed { idx, tok ->
            val prevNum = idx > 0 && isMostlyNumericToken(tokens[idx - 1])
            val nextNum = idx < tokens.lastIndex && isMostlyNumericToken(tokens[idx + 1])
            when {
                // Full numeric line OR numeric token adjacent to digit groups (e.g. 4532 891O 2345 67B9)
                lineIsCardNumberSequence || (isMostlyNumericToken(tok) && (prevNum || nextNum || tok.count { it.isDigit() } >= 4)) ->
                    fixNumericToken(tok)

                // Date pattern like 08/29 or O8/29 or 12/2028
                tok.contains("/") && tok.length in 4..10 && tok.count { it.isDigit() || it in "OoIl|SBZGQ" } >= tok.length - 1 ->
                    fixNumericToken(tok)

                // Pure alphabetic word with a single stray OCR digit in the middle (e.g., C0STCO -> COSTCO, PA5S -> PASS)
                else -> fixAlphabeticWordToken(tok)
            }
        }

        val strippedTokens = correctedTokens.toMutableList()
        // Strip stray detached leading/trailing 1-char OCR graphic noise (e.g. "| Plus", "l Emergency", "Hudson /", "Plus ·")
        while (strippedTokens.size >= 2 && isStrayEdgeArtifactToken(strippedTokens.first(), strippedTokens.getOrNull(1), isLeading = true)) {
            strippedTokens.removeAt(0)
        }
        while (strippedTokens.size >= 2 && isStrayEdgeArtifactToken(strippedTokens.last(), strippedTokens.getOrNull(strippedTokens.lastIndex - 1), isLeading = false)) {
            strippedTokens.removeAt(strippedTokens.lastIndex)
        }

        val cleaned = strippedTokens.joinToString(" ")
            .trimStart('|', '/', '\\', '~', '_', '=', '·', '•', '.', ',', ';', ':')
            .trimEnd('|', '/', '\\', '~', '_', '=', '·', '•', ';', ':')
            .replace(Regex("\\s+"), " ")
            .trim()
        return line.copy(text = cleaned)
    }

    private fun isStrayEdgeArtifactToken(token: String, adjacent: String?, isLeading: Boolean): Boolean {
        val t = token.trim()
        if (t.isEmpty()) return true
        // Pure punctuation / line-art edge noise
        if (t.none { it.isLetterOrDigit() }) return true
        if (t.length == 1) {
            val ch = t[0]
            if (!ch.isLetterOrDigit()) return true
            val adjUp = adjacent?.uppercase().orEmpty()
            // Preserve legitimate leading numbers like "1 Year Member", "24 Hour", "5 Star"
            if (isLeading && ch.isDigit() && (adjUp.startsWith("YEAR") || adjUp.startsWith("YR") ||
                    adjUp.startsWith("DAY") || adjUp.startsWith("MONTH") || adjUp.startsWith("STAR") ||
                    adjUp.startsWith("HOUR") || adjUp.startsWith("ST") || adjUp.startsWith("ND") || adjUp.startsWith("RD"))
            ) {
                return false
            }
            // Preserve valid single-letter trailing tier/class/gate values like "CLASS D", "ZONE A", "PLAN B"
            if (!isLeading && ch.isUpperCase() && (adjUp in setOf("CLASS", "ZONE", "PLAN", "TIER", "GATE", "GROUP", "LEVEL", "GRADE", "SECTION", "ROW"))) {
                return false
            }
            // Common vertical/curve graphic-edge misreads ("l", "I", "i", "r", "v", "c", "o", "0", "1")
            if (ch in "lIirvco01|/") return true
            if (ch.isLowerCase()) return true
        }
        // 2-char edge noise made solely of pipe/slash/l/I glare
        if (t.length == 2 && t.all { it in "|/\\lI1._-~·•" }) return true
        return false
    }

    fun isMostlyNumericToken(token: String): Boolean {
        val clean = token.filter { it.isLetterOrDigit() }
        if (clean.isEmpty()) return false
        val digits = clean.count { it.isDigit() }
        val digitOrLookalike = clean.count { it.isDigit() || it in "OoQDIlSBZG" }
        return digits >= 2 && (digits.toFloat() / clean.length >= 0.50f) &&
            (digitOrLookalike.toFloat() / clean.length >= 0.85f)
    }

    /**
     * Fixes classic OCR letter-to-digit confusions ONLY inside numeric contexts (card numbers, IDs, dates).
     */
    fun fixNumericToken(token: String): String {
        val sb = StringBuilder(token.length)
        for (ch in token) {
            val mapped = when (ch) {
                'O', 'o', 'Q', 'D' -> '0'
                'I', 'l', '|' -> '1'
                'Z', 'z' -> '2'
                'S', 's' -> '5'
                'G' -> '6'
                'B' -> '8'
                else -> ch
            }
            sb.append(mapped)
        }
        return sb.toString()
    }

    private val GRAPHIC_HOOK_PREFIX_REGEX = Regex("""^[LI|\\/1]([A-Z][a-z]{2,}.*)$""")
    private val PUNCT_HOOK_PREFIX_REGEX = Regex("""^[|/\\~•·_=\[\]{}<>]+([A-Za-z0-9].*)$""")
    private val PUNCT_HOOK_SUFFIX_REGEX = Regex("""^(.+?[A-Za-z0-9])[|/\\~•·_=\[\]{}<>]+$""")

    /**
     * Fixes stray single OCR digit-for-letter slips INSIDE alphabetic words (e.g. "W0RLD" -> "WORLD",
     * "M1KE" -> "MIKE", "REWARD5" -> "REWARDS") and strips stray leading/trailing graphic-swoosh hooks
     * (e.g. "LHudson" -> "Hudson", "|Plus" -> "Plus") while NEVER touching real numbers or ALL-CAPS acronyms.
     */
    fun fixAlphabeticWordToken(token: String): String {
        var dehooked = token
        PUNCT_HOOK_PREFIX_REGEX.matchEntire(dehooked)?.let { dehooked = it.groupValues[1] }
        PUNCT_HOOK_SUFFIX_REGEX.matchEntire(dehooked)?.let { dehooked = it.groupValues[1] }
        GRAPHIC_HOOK_PREFIX_REGEX.matchEntire(dehooked)?.let { dehooked = it.groupValues[1] }

        val clean = dehooked.filter { it.isLetterOrDigit() }
        if (clean.length < 4) return dehooked
        val letters = clean.count { it.isLetter() }
        val digits = clean.count { it.isDigit() }
        // Only fix if clearly an English/name word (>= 75% letters and at most 1 stray lookalike digit)
        if (digits != 1 || letters.toFloat() / clean.length < 0.75f) return dehooked

        val chars = dehooked.toCharArray()
        for (i in chars.indices) {
            val c = chars[i]
            if (!c.isDigit()) continue
            val prevIsLetter = i > 0 && chars[i - 1].isLetter()
            val nextIsLetter = i < chars.lastIndex && chars[i + 1].isLetter()
            val isUpperWord = dehooked.count { it.isUpperCase() } >= dehooked.count { it.isLowerCase() }
            if (prevIsLetter || nextIsLetter) {
                chars[i] = when (c) {
                    '0' -> if (isUpperWord) 'O' else 'o'
                    '1' -> if (isUpperWord) 'I' else 'l'
                    '5' -> if (isUpperWord) 'S' else 's'
                    '8' -> if (isUpperWord) 'B' else 'b'
                    else -> c
                }
            }
        }
        return String(chars)
    }

    private val VALID_SHORT_UPPER_ACRONYMS = setOf(
        "AAA", "CAA", "AA", "VIP", "PRO", "USA", "NYC", "CVS", "REI", "AMC", "BMW",
        "IBM", "UPS", "DHL", "NFL", "NBA", "MLB", "NHL", "HMO", "PPO", "EPO", "RX",
        "ID", "DL", "RV", "EV", "UK", "EU", "NY", "CA", "TX", "FL", "IL", "PA", "OH",
        "GA", "NC", "MI", "NJ", "VA", "WA", "AZ", "MA", "TN", "IN", "MO", "MD", "WI",
        "CO", "MN", "SC", "AL", "LA", "KY", "OR", "OK", "CT", "UT", "NV", "AR", "MS",
        "KS", "NM", "NE", "WV", "ID", "HI", "NH", "ME", "MT", "RI", "DE", "SD", "ND",
        "AK", "VT", "WY", "DC", "ON", "QC", "BC", "AB"
    )

    private fun isOcrNoiseLine(line: VisualOcrLine): Boolean {
        val t = line.text.trim()
        if (t.isEmpty()) return true
        val alnum = t.count { it.isLetterOrDigit() }
        if (alnum <= 1) return true
        val up = t.uppercase()

        // 2-character lines: ONLY keep known uppercase 2-char codes/states with strong confidence (never "ll", "ii", "rn", "0o", "a.")
        if (t.length == 2) {
            val isKnown2 = up in VALID_SHORT_UPPER_ACRONYMS && t == up && line.confidence >= 0.78f
            if (!isKnown2) return true
        }

        // Reject lines dominated by non-alphanumeric symbol garbage (except formatted phones/dates/URLs)
        val nonSpaceLen = t.count { !it.isWhitespace() }.coerceAtLeast(1)
        if (!PHONE_REGEX.containsMatchIn(t) && !DATE_REGEX.containsMatchIn(t) && !URL_REGEX.containsMatchIn(t)) {
            if (alnum.toFloat() / nonSpaceLen < 0.62f && t.length >= 3) return true
        }

        if (isLikelyGibberishText(t)) return true
        return false
    }

    /**
     * Detects random OCR glare/swoosh/background-pattern gibberish (e.g. "IIll", "raae", "aBc",
     * "tnr", "o0o", "r/e", "vvv") while NEVER rejecting real words, names, dates, URLs, phones,
     * card numbers, or genuine acronyms like "AAA" / "CDP#80".
     */
    internal fun isLikelyGibberishText(raw: String): Boolean {
        val t = raw.trim()
        if (t.isEmpty()) return true
        val up = t.uppercase()
        if (up in VALID_SHORT_UPPER_ACRONYMS) return false
        if (DATE_REGEX.containsMatchIn(t) || PHONE_REGEX.containsMatchIn(t) || URL_REGEX.containsMatchIn(t)) return false
        val alnumOnly = t.filter { it.isLetterOrDigit() }
        if (alnumOnly.length <= 1) return true

        // Pure numeric strings of 4+ digits (years, zip/member numbers) are NOT gibberish
        if (alnumOnly.all { it.isDigit() }) {
            // Reject tiny 2-3 digit stray glare unless it looks like a year (4 digits) or 5+ digit code
            return alnumOnly.length < 4
        }

        // Reject repeated single character artifacts ("llll", "IIII", "rrrr", "eeee", "vvvv") — note "AAA" already returned false above!
        if (alnumOnly.length >= 2 && alnumOnly.lowercase().toSet().size == 1) return true

        // Reject short 2-4 char tokens made purely of l/I/1/0/O/r/i/v/c/n glare
        if (alnumOnly.length <= 4 && alnumOnly.all { it in "lI1|!i" }) return true

        // Single-word checks (no spaces)
        if (!t.contains(' ') && alnumOnly.length in 2..6) {
            val letters = alnumOnly.filter { it.isLetter() }
            val digits = alnumOnly.count { it.isDigit() }
            val isAllUpper = letters.isNotEmpty() && letters.all { it.isUpperCase() }
            // Random mixed-case inside a short token (e.g. "aBc", "lHu", "eRg", "TnE")
            if (letters.length >= 3 && !isAllUpper) {
                val hasInternalUpper = letters.drop(1).any { it.isUpperCase() }
                if (hasInternalUpper) return true
            }
            // Random short lowercase consonant-only fragments (e.g. "tnr", "rld", "clb", "vrv")
            if (letters.length in 2..5 && digits == 0 && !isAllUpper) {
                val hasVowel = letters.lowercase().any { it in "aeiouy" }
                if (!hasVowel) return true
            }
            // Short 3-char lowercase gibberish with strange letter/digit mashup (e.g. "a1e", "1r0", "e5a")
            if (alnumOnly.length <= 4 && letters.isNotEmpty() && digits > 0 && !isAllUpper) {
                return true
            }
        }
        return false
    }

    fun passesLuhn(digits: String): Boolean {
        if (digits.length !in 13..19 || !digits.all { it.isDigit() }) return false
        var sum = 0
        var doubleIt = false
        for (i in digits.length - 1 downTo 0) {
            var d = digits[i] - '0'
            if (doubleIt) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
            doubleIt = !doubleIt
        }
        return sum % 10 == 0
    }

    // ======================== GEOMETRY + SEMANTIC CARD PARSER (ZERO JUMBLING!) ========================

    private val BOILERPLATE_PATTERNS = listOf(
        "VALID THRU", "GOOD THRU", "EXPIRES", "EXP DATE", "EXP.", "MEMBER SINCE",
        "CLUB CODE", "MEMBERSHIP NUMBER", "MEMBER NUMBER", "CARD NUMBER", "ACCOUNT NUMBER",
        "POLICY NUMBER", "GROUP NUMBER", "AUTHORIZED SIGNATURE", "NOT VALID UNLESS",
        "PROPERTY OF", "IF FOUND", "RETURN TO", "CUSTOMER SERVICE", "LOST OR STOLEN",
        "ELECTRONIC USE ONLY", "FOR ELECTRONIC USE", "SEE REVERSE", "TERMS AND CONDITIONS",
        "CARDHOLDER", "NON-TRANSFERABLE", "NON TRANSFERABLE", "VOID IF", "CALL COLLECT",
        "TOLL FREE", "24 HOURS", "24/7", "FDIC", "MEMBER FDIC", "EQUAL HOUSING"
    )

    private val COLUMN_HEADER_BOILERPLATE_REGEX = Regex(
        """(?i)\b(?:CLUB|MEMBER(?:SHIP)?|CARD|ACCOUNT|POLICY|GROUP)\s*(?:CODE|NO\.?|NUM(?:BER)?|#)\b"""
    )

    private val INVALID_FIELD_VALUES = setOf(
        "VALID", "THRU", "THROUGH", "GOOD", "SINCE", "DATE", "EXP", "EXPIRES",
        "NUMBER", "NO", "CODE", "MEMBER", "MEMBERSHIP", "CLUB", "CARD", "ONLY", "FROM"
    )

    private val PHONE_CONTEXT_WORDS = listOf(
        "CALL", "TEL", "PHONE", "FAX", "TTY", "TDD", "SUPPORT", "HELP",
        "CUSTOMER", "SERVICE", "LOST", "STOLEN", "QUESTIONS", "COLLECT", "OUTSIDE", "INQUIRIES"
    )

    private val NETWORK_OR_TIER_WORDS = setOf(
        "DEBIT", "CREDIT", "PLATINUM", "GOLD", "SILVER", "SIGNATURE", "INFINITE",
        "WORLD", "WORLD ELITE", "PREPAID", "BUSINESS", "CORPORATE", "REWARDS",
        "CASH BACK", "CASHBACK", "PREFERRED", "SELECT", "PREMIER", "CLASSIC",
        "TITANIUM", "BLACK", "VIP", "PLUS", "PRO", "ELITE", "MEMBER", "MEMBERSHIP",
        "ACCESS", "VISITOR", "STAFF", "EMPLOYEE", "STUDENT", "FACULTY", "GUEST",
        "GIFT CARD", "GIFT"
    )

    private val KNOWN_FIELD_LABELS = listOf(
        "VALID THRU", "GOOD THRU", "MEMBER SINCE", "EXP DATE", "EXPIRES", "EXP",
        "MEMBER ID", "MEMBER NO", "MEMBER #", "MEMBER", "ACCOUNT #", "ACCOUNT NO", "ACCOUNT",
        "CARD NO", "CARD #", "ID NO", "ID #", "ID", "BADGE #", "BADGE",
        "POLICY #", "POLICY", "GROUP #", "GROUP", "GRP", "PLAN", "RXBIN", "BIN", "PCN",
        "DL", "LIC", "LICENSE", "CLASS", "DOB", "ISS", "ISSUED", "SEX", "HGT", "EYES",
        "GATE", "SEAT", "ROW", "SEC", "SECTION", "ZONE", "TIER", "LEVEL", "FLIGHT", "BOARDING", "CODE"
    )

    // Matches full MM/DD YYYY (e.g. 12/31 2026), MM/DD/YYYY, MM/YY, YYYY-MM-DD, and Month DD, YYYY
    private val DATE_REGEX = Regex(
        """\b(?:(?:0[1-9]|1[0-2])\s*/\s*(?:0[1-9]|[12]\d|3[01])[\s/]+(?:\d{4}|\d{2})|(?:0[1-9]|1[0-2])\s*/\s*(?:\d{4}|\d{2})|\d{4}-\d{2}-\d{2}|(?:JAN|FEB|MAR|APR|MAY|JUN|JUL|AUG|SEP|OCT|NOV|DEC)\s+\d{1,2}(?:,?\s+\d{2,4})?)\b""",
        RegexOption.IGNORE_CASE
    )

    // Catches standard phone numbers AND OCR-clipped leading parenthesis like "518) 426-1000" or "518-426-1000"
    private val PHONE_REGEX = Regex(
        """(?:\+?1[\s.\-]?)?(?:\(?\d{3}\)|\b\d{3}[\s.\-])[\s.\-]?\d{3}[\s.\-]\d{4}\b"""
    )

    private val URL_REGEX = Regex("""(?i)\b(?:https?://|www\.|[a-z0-9\-]+\.(?:com|org|net|gov|edu|io|co))\b""")

    /**
     * Parses spatially ordered visual OCR lines from Front & Back into clean, non-jumbled,
     * faithful card fields using both geometric layout (position + font height) and card semantics.
     */
    fun parseCardFromVisualLines(
        frontLines: List<VisualOcrLine>,
        backLines: List<VisualOcrLine>,
        frontBarcode: DecodedBarcode?,
        backBarcode: DecodedBarcode?
    ): ParsedCardOcr {
        val allLines = frontLines + backLines
        val fullTextUpper = allLines.joinToString(" ") { it.text }.uppercase()
        val anyBarcode = frontBarcode ?: backBarcode

        // 1. Extract primary Card / Member / Account / ID Number (strictly excluding phone numbers & URLs!)
        val numberMatch = findBestCardNumber(frontLines, backLines, anyBarcode)
        val detectedNumber = numberMatch?.formatted.orEmpty()
        val numberSourceLine = numberMatch?.sourceLine

        // 2. Extract structured Key-Value fields (BOTH same-line AND vertical label-above-value!)
        val extractedFields = linkedMapOf<String, String>()
        val consumedLines = HashSet<VisualOcrLine>()
        if (numberSourceLine != null) consumedLines.add(numberSourceLine)

        if (detectedNumber.isNotBlank()) {
            extractedFields["CARD / ID #"] = detectedNumber
        }

        extractKeyValueFields(frontLines, extractedFields, consumedLines, detectedNumber)
        extractKeyValueFields(backLines, extractedFields, consumedLines, detectedNumber)

        // Fallback standalone expiry/date detection if not already paired with a label
        if (extractedFields.keys.none { it.contains("EXP") || it.contains("VALID") || it.contains("DATE") || it.contains("ISS") }) {
            val dateLine = (frontLines + backLines).firstOrNull { ln ->
                DATE_REGEX.containsMatchIn(ln.text) && !isPhoneLine(ln.text)
            }
            val dateVal = dateLine?.let {
                DATE_REGEX.find(it.text)?.value
                    ?.replace(Regex("\\s*/\\s*"), "/")
                    ?.replace(Regex("\\s+"), " ")
                    ?.trim()
                    ?.uppercase()
            }
            if (!dateVal.isNullOrBlank()) {
                extractedFields["VALID THRU"] = dateVal
                if (dateLine.text.trim().length <= dateVal.length + 14) {
                    consumedLines.add(dateLine)
                }
            }
        }

        // Optional front-card contact phone field (normalized cleanly, never steals card number or subtitle!)
        if (extractedFields.size < 4) {
            val frontPhoneLine = frontLines.firstOrNull { ln ->
                ln !in consumedLines && PHONE_REGEX.containsMatchIn(ln.text)
            }
            val rawPhone = frontPhoneLine?.let { PHONE_REGEX.find(it.text)?.value }
            val phoneDigits = rawPhone?.filter { it.isDigit() }?.let { if (it.length == 11 && it.startsWith("1")) it.drop(1) else it }
            if (phoneDigits != null && phoneDigits.length == 10 && !extractedFields.containsKey("PHONE")) {
                extractedFields["PHONE"] = "(${phoneDigits.substring(0, 3)}) ${phoneDigits.substring(3, 6)}-${phoneDigits.substring(6)}"
                consumedLines.add(frontPhoneLine)
            }
        }

        // 3. Identify Issuer / Brand Name (from top zone of front, preferring largest display text)
        val primaryFaceLines = if (frontLines.isNotEmpty()) frontLines else backLines
        val identityCandidates = primaryFaceLines.filter { ln ->
            ln !in consumedLines &&
                isEligibleIdentityLine(ln.text, detectedNumber)
        }

        val issuerLine = selectIssuerLine(identityCandidates)
        val issuer = issuerLine?.text?.trim()?.take(30).orEmpty()
        if (issuerLine != null) consumedLines.add(issuerLine)

        // 4. Identify Card Title / Cardholder Name (preferring lower-band person name or largest remaining headline)
        val remainingIdentity = identityCandidates.filter { ln ->
            ln != issuerLine && !ln.text.equals(issuer, ignoreCase = true)
        }
        val titleLine = selectTitleOrHolderLine(remainingIdentity)
        val title = titleLine?.text?.trim()?.take(36)
            ?: issuer.take(36)
        if (titleLine != null) consumedLines.add(titleLine)

        // 5. Identify clean Subtitle / Tier / Role (e.g. PLATINUM, REWARDS, DEBIT, VIP, STAFF)
        val afterTitle = remainingIdentity.filter { ln ->
            ln != titleLine &&
                !ln.text.equals(title, ignoreCase = true) &&
                !ln.text.equals(issuer, ignoreCase = true)
        }
        val subtitleLine = afterTitle.firstOrNull { ln ->
            val up = ln.text.uppercase()
            NETWORK_OR_TIER_WORDS.any { up == it || up.contains(it) }
        } ?: afterTitle.firstOrNull { ln ->
            ln.text.length in 3..34 && !isBoilerplateLine(ln.text) && !isPhoneLine(ln.text) && !URL_REGEX.containsMatchIn(ln.text)
        }
        val subtitle = subtitleLine?.text?.trim()?.take(42).orEmpty()
        if (subtitleLine != null) consumedLines.add(subtitleLine)

        // 6. Clean, strictly deduplicated readable front & back notes (zero stray letters, boilerplate headers, or duplicate fragments!)
        val usedFullStrings = buildList {
            if (issuer.isNotBlank()) add(issuer.uppercase())
            if (title.isNotBlank()) add(title.uppercase())
            if (subtitle.isNotBlank()) add(subtitle.uppercase())
            if (detectedNumber.isNotBlank()) add(detectedNumber.uppercase())
            extractedFields.values.forEach { if (it.isNotBlank()) add(it.uppercase()) }
        }
        val usedCompactStrings = usedFullStrings.map { it.filter { ch -> ch.isLetterOrDigit() } }.filter { it.length >= 3 }

        fun isAlreadyCoveredByCardFields(rawLine: String): Boolean {
            val up = rawLine.trim().uppercase()
            val compact = up.filter { it.isLetterOrDigit() }
            if (compact.length < 2) return true
            if (usedFullStrings.any { it == up }) return true
            // Catch split substrings of issuer, title, card number, phone, or dates (e.g. "620 080", "8307281", "5184261000")
            if (compact.length >= 4 && usedCompactStrings.any { it == compact || it.contains(compact) }) return true
            return false
        }

        val cleanFrontNotes = frontLines
            .filter { ln ->
                val txt = ln.text.trim()
                val up = txt.uppercase()
                val alnum = txt.filter { it.isLetterOrDigit() }
                val isShortPrintBatchCode = alnum.all { it.isDigit() } && alnum.length <= 5
                txt.isNotBlank() &&
                    ln !in consumedLines &&
                    !isAlreadyCoveredByCardFields(txt) &&
                    !isBoilerplateLine(up) &&
                    up !in INVALID_FIELD_VALUES &&
                    !isShortPrintBatchCode &&
                    !isLikelyGibberishText(txt) &&
                    (alnum.length >= 3)
            }
            .map { it.text.trim() }
            .distinct()
            .take(8)

        val cleanBackNotes = backLines
            .filter { ln ->
                val txt = ln.text.trim()
                val up = txt.uppercase()
                val alnum = txt.filter { it.isLetterOrDigit() }
                txt.isNotBlank() &&
                    !isAlreadyCoveredByCardFields(txt) &&
                    !up.equals("AUTHORIZED SIGNATURE", ignoreCase = true) &&
                    up !in INVALID_FIELD_VALUES &&
                    !isLikelyGibberishText(txt) &&
                    (alnum.length >= 3)
            }
            .map { it.text.trim() }
            .distinct()
            .take(10)

        // 7. Classify Pass Category accurately from real content
        val category = when {
            anyBarcode?.type == BarcodeType.PDF_417 ||
                fullTextUpper.contains("BOARDING") ||
                fullTextUpper.contains("FLIGHT") ||
                fullTextUpper.contains("GATE ") -> PassCategory.BOARDING_PASS

            fullTextUpper.contains("TICKET") ||
                fullTextUpper.contains("ADMIT") ||
                fullTextUpper.contains("SECTION ") ||
                fullTextUpper.contains("CONCERT") ||
                fullTextUpper.contains("STADIUM") -> PassCategory.EVENT_TICKET

            fullTextUpper.contains("TRANSIT") ||
                fullTextUpper.contains("METRO") ||
                fullTextUpper.contains("SUBWAY") ||
                fullTextUpper.contains("RAIL") ||
                fullTextUpper.contains("ACCESS") ||
                fullTextUpper.contains("KEYCARD") -> PassCategory.TRANSIT_ACCESS

            fullTextUpper.contains("DRIVER") ||
                fullTextUpper.contains("LICENSE") ||
                fullTextUpper.contains("IDENTIFICATION") ||
                fullTextUpper.contains("INSURANCE") ||
                fullTextUpper.contains("RXBIN") ||
                fullTextUpper.contains("EMPLOYEE") ||
                fullTextUpper.contains("STUDENT") -> PassCategory.PERSONAL_INFO

            fullTextUpper.contains("MEMBER") ||
                fullTextUpper.contains("REWARDS") ||
                fullTextUpper.contains("LOYALTY") ||
                fullTextUpper.contains("CLUB") ||
                fullTextUpper.contains("GYM") ||
                fullTextUpper.contains("GIFT") ||
                anyBarcode != null -> PassCategory.LOYALTY_GIFT

            else -> PassCategory.PERSONAL_INFO
        }

        return ParsedCardOcr(
            title = title,
            issuer = issuer,
            subtitle = subtitle,
            detectedNumber = detectedNumber,
            fields = extractedFields,
            category = category,
            cleanFrontNotes = cleanFrontNotes,
            cleanBackNotes = cleanBackNotes
        )
    }

    private data class NumberCandidate(
        val formatted: String,
        val digitsOnly: String,
        val score: Float,
        val sourceLine: VisualOcrLine?
    )

    private fun findBestCardNumber(
        frontLines: List<VisualOcrLine>,
        backLines: List<VisualOcrLine>,
        anyBarcode: DecodedBarcode?
    ): NumberCandidate? {
        val candidates = mutableListOf<NumberCandidate>()

        fun scanLines(lines: List<VisualOcrLine>, isFront: Boolean) {
            val numberPattern = Regex("""(?:[A-Z]{1,3}[-\s]?)?\d[\d\s\-]{4,24}\d""")
            for (idx in lines.indices) {
                val line = lines[idx]
                val txt = line.text.trim()
                if (isPhoneLine(txt) || URL_REGEX.containsMatchIn(txt)) continue
                // Skip pure date lines (e.g. 08/29 or 2024-05-12)
                if (DATE_REGEX.matches(txt)) continue

                // Check if previous line right above this one is an explicit ID/Card/Member label
                val prevAbove = lines.getOrNull(idx - 1)
                val hasIdLabelAbove = prevAbove != null &&
                    isExplicitIdLabel(prevAbove.text) &&
                    abs(prevAbove.normLeft - line.normLeft) < 0.25f &&
                    (line.normTop - prevAbove.normBottom) in -0.02f..0.14f

                val hasIdLabelInline = isExplicitIdLabel(txt)

                for (m in numberPattern.findAll(txt)) {
                    val rawVal = m.value.trim()
                    // Reject substrings that are actually dates or phone numbers
                    if (PHONE_REGEX.containsMatchIn(rawVal) || DATE_REGEX.matches(rawVal)) continue
                    val digits = rawVal.filter { it.isDigit() }
                    if (digits.length < 5 || digits.length > 20) continue

                    // Format cleanly: preserve exact printed spacing on membership/club numbers (e.g. "620 080 8307281 007"),
                    // and only apply 4x4 / 4-6-5 grouping for unspaced or Luhn-valid payment cards!
                    val normalizedRaw = rawVal.replace(Regex("\\s+"), " ")
                    val hasExplicitGroups = normalizedRaw.contains(" ") || normalizedRaw.contains("-")
                    val formatted = when {
                        hasExplicitGroups -> normalizedRaw
                        digits.length == 16 && rawVal.none { it.isLetter() } -> digits.chunked(4).joinToString(" ")
                        digits.length == 15 && rawVal.none { it.isLetter() } ->
                            "${digits.substring(0, 4)} ${digits.substring(4, 10)} ${digits.substring(10)}"
                        else -> normalizedRaw
                    }

                    var score = 0f
                    if (isFront) score += 2.5f else score += 0.6f
                    score += line.confidence * 2.0f
                    score += line.passAgreementCount * 0.7f
                    if (digits.length == 16) score += 3.5f
                    else if (digits.length == 15) score += 3.0f
                    else if (digits.length in 10..19) score += 2.2f
                    else if (digits.length in 6..9) score += 1.4f
                    if (passesLuhn(digits)) score += 3.2f
                    if (hasIdLabelAbove || hasIdLabelInline) score += 2.6f
                    // Credit/member numbers usually sit in middle-to-lower region with noticeable font height
                    if (isFront && line.normCenterY in 0.36f..0.82f) score += 1.1f
                    score += (line.normHeight * 14f).coerceAtMost(2.2f)
                    // Penalize 10-digit back-face numbers that look like US phone numbers (3-3-4)
                    if (!isFront && digits.length == 10 && Regex("""\d{3}[\s.\-]\d{3}[\s.\-]\d{4}""").containsMatchIn(rawVal)) {
                        score -= 4.5f
                    }
                    // Penalize tiny back-of-card fine print numbers (like stock serial codes at very bottom corner)
                    if (!isFront && line.normHeight < 0.032f && !hasIdLabelAbove && !hasIdLabelInline) {
                        score -= 1.8f
                    }

                    candidates.add(NumberCandidate(formatted, digits, score, line))
                }
            }
        }

        scanLines(frontLines, isFront = true)
        scanLines(backLines, isFront = false)

        // Also consider non-URL barcode value if it's a clean ID/card number — NEVER truncate a longer printed card number!
        val bcVal = anyBarcode?.rawValue?.trim().orEmpty()
        if (bcVal.length in 5..24 && !bcVal.startsWith("http", ignoreCase = true) && !URL_REGEX.containsMatchIn(bcVal)) {
            val bcDigits = bcVal.filter { it.isDigit() }
            if (bcDigits.length >= 5) {
                val existingSimilar = candidates
                    .filter { c ->
                        c.digitsOnly == bcDigits || c.digitsOnly.contains(bcDigits) || bcDigits.contains(c.digitsOnly)
                    }
                    .maxByOrNull { it.digitsOnly.length * 10f + it.score }

                if (existingSimilar != null) {
                    if (existingSimilar.digitsOnly.length > bcDigits.length) {
                        // Printed number has full prefix/club code (e.g. "620 080 8307281 007" vs barcode "8307281007"):
                        // Keep the COMPLETE printed card number and boost its confidence!
                        return existingSimilar.copy(score = existingSimilar.score + 5.0f)
                    }
                    // Barcode has equal or more digits: preserve exact spacing if OCR already had exact grouping
                    val formatted = when {
                        existingSimilar.digitsOnly == bcDigits && existingSimilar.formatted.contains(" ") -> existingSimilar.formatted
                        bcDigits.length == 16 && bcVal.all { it.isDigit() } -> bcDigits.chunked(4).joinToString(" ")
                        else -> bcVal
                    }
                    return NumberCandidate(
                        formatted = formatted,
                        digitsOnly = bcDigits,
                        score = existingSimilar.score + 5.0f,
                        sourceLine = existingSimilar.sourceLine
                    )
                }
                candidates.add(NumberCandidate(bcVal, bcDigits, score = 4.2f, sourceLine = null))
            }
        }

        return candidates.filter { it.score > 1.0f }.maxByOrNull { it.score }
    }

    private fun extractKeyValueFields(
        lines: List<VisualOcrLine>,
        outFields: LinkedHashMap<String, String>,
        consumed: MutableSet<VisualOcrLine>,
        detectedNumber: String
    ) {
        val compactNum = detectedNumber.replace(" ", "").uppercase()

        for (i in lines.indices) {
            if (outFields.size >= 5) break
            val line = lines[i]
            if (line in consumed) continue
            val txt = line.text.trim()
            val upper = txt.uppercase()
            if (isPhoneLine(txt) || URL_REGEX.containsMatchIn(txt)) continue

            // Handle stacked 2-line headers (e.g. "VALID" directly above "THRU", or "MEMBER" directly above "SINCE")
            if (upper == "VALID" || upper == "GOOD" || upper == "MEMBER") {
                val secondWord = if (upper == "MEMBER") "SINCE" else "THRU"
                val stackedBelow = lines.firstOrNull { cand ->
                    cand != line &&
                        cand !in consumed &&
                        cand.text.trim().uppercase().startsWith(secondWord) &&
                        (cand.normTop - line.normBottom) in -0.015f..0.09f &&
                        abs(cand.normCenterX - line.normCenterX) < 0.14f
                }
                if (stackedBelow != null) {
                    val combinedKey = if (upper == "MEMBER") "MEMBER SINCE" else "VALID THRU"
                    val inlineRem = stackedBelow.text.trim().substring(secondWord.length).trim().trimStart(':', '-', ' ')
                    if (inlineRem.isNotBlank() && isValidFieldValue(inlineRem, compactNum)) {
                        if (!outFields.containsKey(combinedKey)) {
                            outFields[combinedKey] = inlineRem.take(26)
                        }
                        consumed.add(line)
                        consumed.add(stackedBelow)
                        continue
                    }
                    // Look directly below or immediately to the right of the stacked 2-line label
                    val valueCand = lines
                        .filter { cand ->
                            cand != line && cand != stackedBelow && cand !in consumed &&
                                !isPhoneLine(cand.text) &&
                                isValidFieldValue(cand.text, compactNum)
                        }
                        .filter { cand ->
                            val directlyBelow = (cand.normTop - stackedBelow.normBottom) in -0.015f..0.14f &&
                                (abs(cand.normLeft - stackedBelow.normLeft) < 0.16f || abs(cand.normCenterX - stackedBelow.normCenterX) < 0.16f)
                            val directlyRight = abs(cand.normCenterY - ((line.normCenterY + stackedBelow.normCenterY) * 0.5f)) < 0.06f &&
                                (cand.normLeft - max(line.normRight, stackedBelow.normRight)) in -0.01f..0.16f
                            directlyBelow || directlyRight
                        }
                        .minByOrNull { cand -> abs(cand.normCenterX - stackedBelow.normCenterX) + abs(cand.normTop - stackedBelow.normBottom) }
                    if (valueCand != null) {
                        if (!outFields.containsKey(combinedKey)) {
                            outFields[combinedKey] = valueCand.text.trim().take(26)
                        }
                        consumed.add(line)
                        consumed.add(stackedBelow)
                        consumed.add(valueCand)
                        continue
                    }
                    // Even if value not found, consume stacked label pieces so "VALID" / "THRU" never pollute fields/title!
                    consumed.add(line)
                    consumed.add(stackedBelow)
                    continue
                }
            }

            // Case A: Same-line "LABEL: VALUE" or "VALID THRU 12/31 2026" or "GATE B12"
            val matchedLabel = KNOWN_FIELD_LABELS.firstOrNull { lbl ->
                upper.startsWith("$lbl:") || upper.startsWith("$lbl ") || upper == lbl
            }
            if (matchedLabel != null) {
                val remainder = txt.substring(matchedLabel.length).trim().trimStart(':', '#', '-', ' ')
                // Check if remainder is actually a SECOND column label merged onto the same line (e.g. "MEMBER SINCE VALID THRU")
                val secondMergedLabel = KNOWN_FIELD_LABELS.firstOrNull { lbl2 ->
                    lbl2 != matchedLabel && remainder.uppercase().startsWith(lbl2)
                }
                if (secondMergedLabel != null) {
                    val splitX = line.normLeft + line.normWidth * (matchedLabel.length.toFloat() / txt.length.coerceAtLeast(1))
                    pairVerticalColumnValue(
                        labelKey = normalizeFieldKey(matchedLabel),
                        anchorLeft = line.normLeft,
                        anchorCenterX = (line.normLeft + splitX) * 0.5f,
                        anchorBottom = line.normBottom,
                        sourceLine = line,
                        lines = lines,
                        outFields = outFields,
                        consumed = consumed,
                        compactNum = compactNum
                    )
                    pairVerticalColumnValue(
                        labelKey = normalizeFieldKey(secondMergedLabel),
                        anchorLeft = splitX,
                        anchorCenterX = (splitX + line.normRight) * 0.5f,
                        anchorBottom = line.normBottom,
                        sourceLine = line,
                        lines = lines,
                        outFields = outFields,
                        consumed = consumed,
                        compactNum = compactNum
                    )
                    consumed.add(line)
                    continue
                }

                if (remainder.isNotBlank() && isValidFieldValue(remainder, compactNum)) {
                    val cleanKey = normalizeFieldKey(matchedLabel)
                    if (!outFields.containsKey(cleanKey)) {
                        outFields[cleanKey] = remainder.take(26)
                        consumed.add(line)
                    }
                    continue
                }

                // Case B: Vertical Label-Above-Value! (e.g. "MEMBER SINCE" above "2024", "VALID THRU" above "12/31 2026")
                if (pairVerticalColumnValue(
                        labelKey = normalizeFieldKey(matchedLabel),
                        anchorLeft = line.normLeft,
                        anchorCenterX = line.normCenterX,
                        anchorBottom = line.normBottom,
                        sourceLine = line,
                        lines = lines,
                        outFields = outFields,
                        consumed = consumed,
                        compactNum = compactNum
                    )
                ) {
                    consumed.add(line)
                }
            } else {
                // Case C: Generic "KEY: VALUE" with explicit colon (e.g. "PLAN: GOLD PPO")
                val colonIdx = txt.indexOf(':')
                if (colonIdx in 2..14 && colonIdx < txt.lastIndex - 1) {
                    val k = txt.substring(0, colonIdx).trim().uppercase()
                    val v = txt.substring(colonIdx + 1).trim()
                    if (k.all { it.isLetter() || it in " /#-" } &&
                        isValidFieldValue(v, compactNum) &&
                        !isPhoneLine(v) &&
                        !URL_REGEX.containsMatchIn(v) &&
                        !outFields.containsKey(k)
                    ) {
                        outFields[k] = v.take(26)
                        consumed.add(line)
                    }
                }
            }
        }
    }

    private fun pairVerticalColumnValue(
        labelKey: String,
        anchorLeft: Float,
        anchorCenterX: Float,
        anchorBottom: Float,
        sourceLine: VisualOcrLine,
        lines: List<VisualOcrLine>,
        outFields: LinkedHashMap<String, String>,
        consumed: MutableSet<VisualOcrLine>,
        compactNum: String
    ): Boolean {
        if (outFields.containsKey(labelKey)) return false
        val below = lines
            .filter { cand ->
                cand != sourceLine &&
                    cand !in consumed &&
                    (cand.normTop - anchorBottom) in -0.015f..0.135f &&
                    (abs(cand.normLeft - anchorLeft) < 0.16f || abs(cand.normCenterX - anchorCenterX) < 0.16f) &&
                    !isPhoneLine(cand.text) &&
                    isValidFieldValue(cand.text, compactNum)
            }
            .minByOrNull { cand ->
                val xDist = min(abs(cand.normLeft - anchorLeft), abs(cand.normCenterX - anchorCenterX))
                val yDist = abs(cand.normTop - anchorBottom)
                xDist * 2.2f + yDist
            } ?: return false

        outFields[labelKey] = below.text.trim().take(26)
        consumed.add(below)
        return true
    }

    private fun isValidFieldValue(raw: String, compactNum: String): Boolean {
        val v = raw.trim()
        if (v.isBlank() || v.length > 26) return false
        val up = v.uppercase()
        if (up in INVALID_FIELD_VALUES) return false
        if (up.replace(" ", "") == compactNum && compactNum.isNotBlank()) return false
        if (isBoilerplateLine(up)) return false
        if (KNOWN_FIELD_LABELS.any { it == up }) return false
        return true
    }

    private fun selectIssuerLine(candidates: List<VisualOcrLine>): VisualOcrLine? {
        if (candidates.isEmpty()) return null
        return candidates.maxByOrNull { ln ->
            var score = 0f
            // Strongly prefer top 38% of the card
            if (ln.normCenterY < 0.36f) score += 4.2f
            else if (ln.normCenterY < 0.50f) score += 1.6f
            else score -= 1.2f

            // Prefer larger display logo/brand typography
            score += (ln.normHeight * 32f).coerceAtMost(4.5f)
            score += ln.confidence * 1.8f
            score += ln.passAgreementCount * 0.5f

            val up = ln.text.uppercase()
            // Penalize generic tier/network tags so actual bank/brand wins over "DEBIT" or "PLATINUM"
            if (up in NETWORK_OR_TIER_WORDS) score -= 2.6f
            if (isBoilerplateLine(up)) score -= 5.0f
            if (isPhoneLine(up) || URL_REGEX.containsMatchIn(up)) score -= 6.0f
            if (ln.text.count { it.isLetter() } < 2) score -= 4.0f
            score
        }
    }

    private fun selectTitleOrHolderLine(candidates: List<VisualOcrLine>): VisualOcrLine? {
        if (candidates.isEmpty()) return null
        return candidates.maxByOrNull { ln ->
            val txt = ln.text.trim()
            val up = txt.uppercase()
            var score = 0f
            val words = txt.split(" ").filter { it.isNotBlank() }
            val allAlphaWords = words.size in 2..3 && words.all { w -> w.all { it.isLetter() || it in ".-'" } }
            val hasServiceKeyword = up.contains("SERVICE") || up.contains("EMERGENCY") || up.contains("ROAD") ||
                up.contains("SUPPORT") || up.contains("CUSTOMER")

            // Cardholder names typically sit in lower 35% of card (y >= 0.62) as 2-3 clean alphabetic words
            if (allAlphaWords && ln.normCenterY >= 0.62f && up !in NETWORK_OR_TIER_WORDS && !hasServiceKeyword) {
                score += 5.4f
            }
            if (hasServiceKeyword) score -= 2.2f
            // Prominent card product title (e.g. "SAPPHIRE RESERVE", "ALL ACCESS PASS", "GOLD REWARDS")
            score += (ln.normHeight * 26f).coerceAtMost(3.8f)
            score += ln.confidence * 1.6f
            if (ln.normCenterY in 0.16f..0.88f) score += 1.0f
            if (isBoilerplateLine(up)) score -= 5.5f
            if (isPhoneLine(up) || URL_REGEX.containsMatchIn(up)) score -= 6.0f
            if (txt.length > 34) score -= 1.8f
            score
        }
    }

    private fun isEligibleIdentityLine(text: String, detectedNumber: String): Boolean {
        val t = text.trim()
        if (t.length < 2) return false
        if (t.count { it.isLetter() } < 2) return false
        if (detectedNumber.isNotBlank() && t.replace(" ", "").equals(detectedNumber.replace(" ", ""), ignoreCase = true)) {
            return false
        }
        if (DATE_REGEX.matches(t)) return false
        if (isPhoneLine(t) || URL_REGEX.containsMatchIn(t)) return false
        if (isBoilerplateLine(t)) return false
        return true
    }

    private fun isBoilerplateLine(text: String): Boolean {
        val up = text.trim().uppercase()
        return BOILERPLATE_PATTERNS.any { up.contains(it) } || COLUMN_HEADER_BOILERPLATE_REGEX.containsMatchIn(up)
    }

    private fun isPhoneLine(text: String): Boolean {
        val up = text.trim().uppercase()
        if (PHONE_REGEX.containsMatchIn(up)) return true
        val hasPhoneWord = PHONE_CONTEXT_WORDS.any { up.contains(it) }
        val digitCount = up.count { it.isDigit() }
        return hasPhoneWord && digitCount >= 7
    }

    private fun isExplicitIdLabel(text: String): Boolean {
        val up = text.trim().uppercase()
        return up.contains("MEMBER") || up.contains("ID") || up.contains("CARD NO") ||
            up.contains("CARD #") || up.contains("ACCOUNT") || up.contains("ACCT") ||
            up.contains("POLICY") || up.contains("BADGE") || up.contains("LIC") ||
            up.contains("PASS #") || up.contains("NO.") || up.endsWith("#")
    }

    private fun normalizeFieldKey(rawLabel: String): String = when (rawLabel.uppercase()) {
        "VALID THRU", "GOOD THRU", "EXP DATE", "EXPIRES", "EXP" -> "VALID THRU"
        "MEMBER SINCE" -> "MEMBER SINCE"
        "MEMBER ID", "MEMBER NO", "MEMBER #", "MEMBER" -> "MEMBER"
        "ACCOUNT #", "ACCOUNT NO", "ACCOUNT" -> "ACCOUNT"
        "GROUP #", "GROUP", "GRP" -> "GROUP"
        "POLICY #", "POLICY" -> "POLICY"
        "SEC", "SECTION" -> "SECTION"
        "ISS", "ISSUED" -> "ISSUED"
        "DL", "LIC", "LICENSE" -> "LICENSE"
        else -> rawLabel.uppercase().trimEnd('#', ':').trim()
    }
}
