package com.example.util

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.example.data.model.AnchorKind
import com.example.data.model.BarcodeType
import com.example.data.model.CardAnchorBox
import com.example.data.model.CardTextPlacement
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class BinLookupResult(
    val network: String,       // VISA, MASTERCARD, AMEX, DISCOVER, JCB, UNIONPAY, DINERS, or ""
    val issuerHint: String = "",
    val tierHint: String = ""
)

/**
 * Step 2 + Quick Win #2:
 * - BIN / IIN network & issuer identification (first 6-8 digits + OCR network mark confirmation)
 * - Exact normalized anchor feature detection on warped 1024x646 cards:
 *   EMV Chip, Contactless Wave Icon, Network Logo bounding box, and Barcode/QR anchor boxes
 * - Bounding-box OCR layout snapping (baseline alignment, left-margin column snapping,
 *   true ink color & metallic-foil detection) so zero camera jitter reaches the 3D shader!
 */
object CardFeatureAndBinEngine {

    /**
     * Quick Win #2: Identifies card payment network & issuer hints from the first 6-8 digits (BIN/IIN)
     * plus OCR confirmation so blurry photographed network logos are replaced with crisp bundled vectors!
     */
    fun identifyBinAndNetwork(
        detectedNumber: String,
        ocrTexts: List<String>
    ): BinLookupResult {
        val digits = detectedNumber.filter { it.isDigit() }
        val joinedUpper = ocrTexts.joinToString(" ").uppercase()

        // 1. Exact BIN/IIN prefix analysis (only when plausible payment PAN length 14..19)
        var binNetwork = ""
        var issuerHint = ""
        var tierHint = ""

        if (digits.length in 14..19) {
            val d1 = digits.take(1).toIntOrNull() ?: -1
            val d2 = digits.take(2).toIntOrNull() ?: -1
            val d3 = digits.take(3).toIntOrNull() ?: -1
            val d4 = digits.take(4).toIntOrNull() ?: -1
            val d6 = digits.take(6).toIntOrNull() ?: -1

            binNetwork = when {
                d1 == 4 -> "VISA"
                d2 in 51..55 || d4 in 2221..2720 -> "MASTERCARD"
                d2 == 34 || d2 == 37 -> "AMEX"
                d4 == 6011 || d2 == 65 || d3 in 644..649 || d6 in 622126..622925 -> "DISCOVER"
                d4 in 3528..3589 -> "JCB"
                d2 == 62 -> "UNIONPAY"
                d3 in 300..305 || d2 == 36 || d2 == 38 || d2 == 39 -> "DINERS"
                else -> ""
            }

            // High-confidence major BIN prefix hints
            val bin6 = digits.take(6)
            when {
                bin6.startsWith("414720") || bin6.startsWith("426684") || bin6.startsWith("438857") -> {
                    issuerHint = "Chase"; tierHint = "Sapphire"
                }
                bin6.startsWith("424631") || bin6.startsWith("440066") -> issuerHint = "Chase"
                bin6.startsWith("371449") || bin6.startsWith("378282") || bin6.startsWith("3727") -> {
                    issuerHint = "American Express"
                }
                bin6.startsWith("542418") || bin6.startsWith("546616") -> issuerHint = "Citi"
                bin6.startsWith("517805") || bin6.startsWith("520082") -> issuerHint = "Capital One"
                bin6.startsWith("434256") || bin6.startsWith("401171") -> issuerHint = "Bank of America"
                bin6.startsWith("446542") || bin6.startsWith("486796") -> issuerHint = "Wells Fargo"
                bin6.startsWith("601100") || bin6.startsWith("601101") -> issuerHint = "Discover"
            }
        }

        // 2. OCR network keyword confirmation / fallback (works even if card number is on the back!)
        val ocrNetwork = when {
            Regex("""\bVISA\b""").containsMatchIn(joinedUpper) -> "VISA"
            Regex("""\bMASTERCARD\b|\bMASTER\s*CARD\b""").containsMatchIn(joinedUpper) -> "MASTERCARD"
            Regex("""\bAMERICAN\s*EXPRESS\b|\bAMEX\b""").containsMatchIn(joinedUpper) -> "AMEX"
            Regex("""\bDISCOVER\b""").containsMatchIn(joinedUpper) -> "DISCOVER"
            Regex("""\bUNIONPAY\b|\bUNION\s*PAY\b""").containsMatchIn(joinedUpper) -> "UNIONPAY"
            Regex("""\bJCB\b""").containsMatchIn(joinedUpper) -> "JCB"
            Regex("""\bDINERS\s*CLUB\b""").containsMatchIn(joinedUpper) -> "DINERS"
            else -> ""
        }

        val resolvedNetwork = when {
            ocrNetwork.isNotBlank() -> ocrNetwork
            binNetwork.isNotBlank() -> binNetwork
            else -> ""
        }

        return BinLookupResult(
            network = resolvedNetwork,
            issuerHint = issuerHint,
            tierHint = tierHint
        )
    }

    /**
     * Locates physical anchor features on a warped 1024x646 card face:
     * 1. EMV Smart Chip exact bounding box (metallic luster + internal pad-groove density)
     * 2. Contactless RFID Wave icon bounding box (near chip or top-right corner)
     * 3. Payment Network Logo bounding box (from OCR wordmark box or bottom-right corner graphic)
     * 4. Front/Back 2D QR/Data Matrix and 1D Linear Barcode exact anchor boxes
     */
    fun detectAnchorFeatures(
        warpedBitmap: Bitmap,
        visualLines: List<VisualOcrLine>,
        barcode: DecodedBarcode?,
        barcodeExcludedRects: List<Rect>,
        detectedNetwork: String,
        isFront: Boolean,
        mlDetections: List<CardMlModelsEngine.MlDetectionBox> = emptyList()
    ): List<CardAnchorBox> {
        val anchors = mutableListOf<CardAnchorBox>()
        val w = warpedBitmap.width.coerceAtLeast(1)
        val h = warpedBitmap.height.coerceAtLeast(1)

        // 1. Exact Barcode / QR anchor box from detected scanner bounding box
        if (barcode != null && barcode.rawValue.isNotBlank()) {
            val bRect = barcodeExcludedRects.firstOrNull()
            if (bRect != null && bRect.width() > 16 && bRect.height() > 16) {
                val nx = (bRect.left.toFloat() / w).coerceIn(0.04f, 0.88f)
                val ny = (bRect.top.toFloat() / h).coerceIn(0.06f, 0.86f)
                val nw = (bRect.width().toFloat() / w).coerceIn(0.08f, 0.88f)
                val nh = (bRect.height().toFloat() / h).coerceIn(0.10f, 0.48f)
                anchors.add(
                    CardAnchorBox(
                        kind = if (barcode.type.is2DSquare) AnchorKind.BARCODE_2D else AnchorKind.BARCODE_1D,
                        label = barcode.type.name,
                        normX = nx,
                        normY = ny,
                        normW = nw,
                        normH = nh
                    )
                )
            }
        }

        if (!isFront) return anchors

        val excludedNorm = visualLines.map { floatArrayOf(it.normLeft, it.normTop, it.normRight, it.normBottom) } +
            barcodeExcludedRects.map { floatArrayOf(it.left.toFloat() / w, it.top.toFloat() / h, it.right.toFloat() / w, it.bottom.toFloat() / h) }

        // 2. Sliding-window EMV Smart Chip detector refined with EfficientDet-Lite0 neural proposals
        val chipBox = detectEmvChipAnchor(warpedBitmap, excludedNorm)?.let { detected ->
            val mlMatch = mlDetections.firstOrNull { box ->
                box.normX in 0.04f..0.28f && box.normY in 0.24f..0.52f &&
                    box.normW in 0.08f..0.22f && box.normH in 0.12f..0.28f
            }
            if (mlMatch != null) {
                // Blend heuristic metallic groove box with neural bounding box for sub-percent precision
                detected.copy(
                    normX = (detected.normX * 0.65f + mlMatch.normX * 0.35f).coerceIn(0.05f, 0.28f),
                    normY = (detected.normY * 0.65f + mlMatch.normY * 0.35f).coerceIn(0.24f, 0.50f)
                )
            } else {
                detected
            }
        }
        if (chipBox != null) {
            anchors.add(chipBox)
        }

        // 3. Contactless wave icon detector (only checks right of chip or top-right corner)
        val contactlessBox = detectContactlessAnchor(warpedBitmap, chipBox, excludedNorm)
        if (contactlessBox != null) {
            anchors.add(contactlessBox)
        }

        // 4. Network logo anchor (Visa / Mastercard / Amex / Discover / JCB / UnionPay)
        if (detectedNetwork.isNotBlank()) {
            val netBox = detectNetworkLogoAnchor(warpedBitmap, visualLines, detectedNetwork, anchors)?.let { detected ->
                val mlCornerLogo = mlDetections.firstOrNull { box ->
                    val cx = box.normX + box.normW * 0.5f
                    val cy = box.normY + box.normH * 0.5f
                    cx > 0.64f && (cy > 0.64f || cy < 0.34f) &&
                        box.normW in 0.08f..0.30f && box.normH in 0.07f..0.26f
                }
                if (mlCornerLogo != null && abs(mlCornerLogo.normY - detected.normY) < 0.16f) {
                    detected.copy(
                        normX = (detected.normX * 0.6f + mlCornerLogo.normX * 0.4f).coerceIn(0.62f, 0.86f),
                        normY = (detected.normY * 0.6f + mlCornerLogo.normY * 0.4f).coerceIn(0.05f, 0.84f)
                    )
                } else {
                    detected
                }
            }
            if (netBox != null) {
                anchors.add(netBox)
            }
        }

        return anchors
    }

    private fun detectEmvChipAnchor(
        bmp: Bitmap,
        excludedNorm: List<FloatArray>
    ): CardAnchorBox? {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)

        val chipW = (w * 0.145f).toInt().coerceAtLeast(32)
        val chipH = (h * 0.185f).toInt().coerceAtLeast(24)

        var bestScore = 0f
        var bestX = 0
        var bestY = 0
        val hsv = FloatArray(3)

        // Scan realistic physical EMV chip zones on ID-1 cards (left-mid band)
        val minX = (w * 0.065f).toInt()
        val maxX = (w * 0.25f).toInt()
        val minY = (h * 0.27f).toInt()
        val maxY = (h * 0.46f).toInt()

        for (y0 in minY..maxY step 12) {
            if (y0 + chipH >= h - 10) continue
            for (x0 in minX..maxX step 12) {
                if (x0 + chipW >= w - 10) continue

                val nx0 = x0.toFloat() / w
                val ny0 = y0.toFloat() / h
                val nx1 = (x0 + chipW).toFloat() / w
                val ny1 = (y0 + chipH).toFloat() / h

                // Skip if heavily overlapping OCR text or a barcode
                val overlapsText = excludedNorm.any { ex ->
                    val ix = min(nx1, ex[2]) - max(nx0, ex[0])
                    val iy = min(ny1, ex[3]) - max(ny0, ex[1])
                    ix > 0.02f && iy > 0.02f && (ix * iy) / ((nx1 - nx0) * (ny1 - ny0)) > 0.25f
                }
                if (overlapsText) continue

                // Measure surrounding border color vs interior metallic contact pads + internal dark grooves
                var goldOrSilverPx = 0
                var grooveEdgePx = 0
                var sampleCount = 0
                var inR = 0f; var inG = 0f; var inB = 0f
                for (yy in (y0 + 6) until (y0 + chipH - 6) step 4) {
                    val row = yy * w
                    for (xx in (x0 + 6) until (x0 + chipW - 6) step 4) {
                        val c = px[row + xx]
                        val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
                        inR += r; inG += g; inB += b
                        Color.RGBToHSV(r, g, b, hsv)
                        val isGold = hsv[0] in 24f..58f && hsv[1] in 0.14f..0.72f && hsv[2] in 0.45f..0.96f
                        val isSilver = hsv[1] < 0.16f && hsv[2] in 0.56f..0.92f
                        if (isGold || isSilver) goldOrSilverPx++

                        // Internal dark contact-pad groove transitions
                        val cRight = px[row + xx + 3]
                        val cDown = px[(yy + 3) * w + xx]
                        val l0 = (r * 3 + g * 6 + b) / 10
                        val lr = (Color.red(cRight) * 3 + Color.green(cRight) * 6 + Color.blue(cRight)) / 10
                        val ld = (Color.red(cDown) * 3 + Color.green(cDown) * 6 + Color.blue(cDown)) / 10
                        if (abs(l0 - lr) > 28 || abs(l0 - ld) > 28) grooveEdgePx++
                        sampleCount++
                    }
                }
                if (sampleCount == 0) continue
                val metalRatio = goldOrSilverPx.toFloat() / sampleCount
                val grooveRatio = grooveEdgePx.toFloat() / sampleCount

                // Compare interior average to 10px outer ring to ensure a real distinct chip rectangle!
                var ringR = 0f; var ringG = 0f; var ringB = 0f; var ringN = 0
                val ringYTop = (y0 - 8).coerceAtLeast(2)
                val ringYBot = (y0 + chipH + 8).coerceAtMost(h - 3)
                for (xx in x0..(x0 + chipW) step 8) {
                    for (yy in listOf(ringYTop, ringYBot)) {
                        val c = px[yy * w + xx]
                        ringR += Color.red(c); ringG += Color.green(c); ringB += Color.blue(c); ringN++
                    }
                }
                inR /= sampleCount; inG /= sampleCount; inB /= sampleCount
                ringR /= ringN.coerceAtLeast(1); ringG /= ringN.coerceAtLeast(1); ringB /= ringN.coerceAtLeast(1)
                val borderContrast = sqrt(
                    (inR - ringR) * (inR - ringR) +
                        (inG - ringG) * (inG - ringG) +
                        (inB - ringB) * (inB - ringB)
                )

                // A genuine physical EMV chip has high metallic surface (>= 0.44), crisp contact grooves (0.09..0.46),
                // and distinct contrast against the card background (>= 36).
                if (metalRatio >= 0.44f && grooveRatio in 0.09f..0.48f && borderContrast >= 36f) {
                    val score = metalRatio * 1.4f + min(grooveRatio, 0.30f) * 2.5f + (borderContrast / 120f).coerceAtMost(1.2f)
                    if (score > bestScore) {
                        bestScore = score
                        bestX = x0
                        bestY = y0
                    }
                }
            }
        }

        if (bestScore < 1.38f) return null
        return CardAnchorBox(
            kind = AnchorKind.EMV_CHIP,
            label = "EMV_CHIP",
            normX = bestX.toFloat() / w,
            normY = bestY.toFloat() / h,
            normW = chipW.toFloat() / w,
            normH = chipH.toFloat() / h
        )
    }

    private fun detectContactlessAnchor(
        bmp: Bitmap,
        chipBox: CardAnchorBox?,
        excludedNorm: List<FloatArray>
    ): CardAnchorBox? {
        // Check right beside the EMV chip (standard ISO contactless icon spot) for fine wave arcs
        if (chipBox == null) return null
        val w = bmp.width
        val h = bmp.height
        val x0 = ((chipBox.normX + chipBox.normW + 0.018f) * w).toInt().coerceIn(0, w - 40)
        val y0 = ((chipBox.normY + chipBox.normH * 0.18f) * h).toInt().coerceIn(0, h - 40)
        val boxW = (w * 0.062f).toInt().coerceAtLeast(24)
        val boxH = (h * 0.115f).toInt().coerceAtLeast(24)
        if (x0 + boxW >= w - 8 || y0 + boxH >= h - 8) return null

        val nx0 = x0.toFloat() / w; val ny0 = y0.toFloat() / h
        val nx1 = (x0 + boxW).toFloat() / w; val ny1 = (y0 + boxH).toFloat() / h
        val hitsText = excludedNorm.any { ex ->
            min(nx1, ex[2]) > max(nx0, ex[0]) && min(ny1, ex[3]) > max(ny0, ex[1])
        }
        if (hitsText) return null

        val px = IntArray(boxW * boxH)
        bmp.getPixels(px, 0, boxW, x0, y0, boxW, boxH)
        // Measure horizontal transition count along the horizontal midline (4 wave arcs -> 6..10 crisp transitions!)
        val midY = boxH / 2
        var transitions = 0
        var prevLuma = -1
        var bgLuma = 0
        for (x in 0 until boxW) {
            val c = px[x] // top edge of icon box
            bgLuma += (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10
        }
        bgLuma /= boxW.coerceAtLeast(1)

        var inStroke = false
        for (x in 2 until boxW - 2) {
            val c = px[midY * boxW + x]
            val l = (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10
            val isFg = abs(l - bgLuma) > 34
            if (isFg != inStroke) {
                transitions++
                inStroke = isFg
            }
            prevLuma = l
        }
        if (prevLuma < 0) return null
        if (transitions in 6..12) {
            return CardAnchorBox(
                kind = AnchorKind.CONTACTLESS,
                label = "NFC",
                normX = nx0,
                normY = ny0,
                normW = boxW.toFloat() / w,
                normH = boxH.toFloat() / h
            )
        }
        return null
    }

    private fun detectNetworkLogoAnchor(
        bmp: Bitmap,
        visualLines: List<VisualOcrLine>,
        network: String,
        existingAnchors: List<CardAnchorBox>
    ): CardAnchorBox? {
        // 1. Prefer exact OCR bounding box of the network wordmark if detected (e.g. "VISA", "DISCOVER", "AMEX")
        val ocrBox = visualLines.firstOrNull { ln ->
            val u = ln.text.trim().uppercase()
            when (network) {
                "VISA" -> u == "VISA" || u.startsWith("VISA ")
                "MASTERCARD" -> u.contains("MASTERCARD") || u.contains("MASTER CARD")
                "AMEX" -> u.contains("AMERICAN EXPRESS") || u == "AMEX"
                "DISCOVER" -> u.contains("DISCOVER")
                "UNIONPAY" -> u.contains("UNIONPAY")
                "JCB" -> u == "JCB"
                "DINERS" -> u.contains("DINERS")
                else -> false
            }
        }
        if (ocrBox != null) {
            // Expand slightly vertically for graphic circle/crest above wordmark (e.g. Mastercard circles)
            val extraTop = if (network == "MASTERCARD") 0.085f else 0.015f
            val ny = (ocrBox.normTop - extraTop).coerceIn(0.05f, 0.78f)
            val nh = (ocrBox.normBottom - ny + 0.015f).coerceIn(0.11f, 0.24f)
            val nw = (ocrBox.normWidth + 0.04f).coerceIn(0.14f, 0.28f)
            val nx = (ocrBox.normCenterX - nw * 0.5f).coerceIn(0.04f, 0.96f - nw)
            return CardAnchorBox(AnchorKind.NETWORK_LOGO, network, nx, ny, nw, nh)
        }

        // 2. Otherwise place crisp bundled vector decal at standard bottom-right corner if unobstructed
        val defaultBox = CardAnchorBox(
            kind = AnchorKind.NETWORK_LOGO,
            label = network,
            normX = 0.74f,
            normY = 0.74f,
            normW = 0.20f,
            normH = 0.18f
        )
        val collides = existingAnchors.any { a ->
            min(defaultBox.normX + defaultBox.normW, a.normX + a.normW) > max(defaultBox.normX, a.normX) &&
                min(defaultBox.normY + defaultBox.normH, a.normY + a.normH) > max(defaultBox.normY, a.normY)
        }
        return if (!collides && bmp.width > 0) defaultBox else null
    }

    /**
     * Step 2: Builds snapped, jitter-free `CardTextPlacement` overlays at the EXACT normalized
     * `(x, y, w, h)` coordinates from OCR on the warped 1024x646 card!
     * - Snaps baselines within `0.020` to a shared horizontal row baseline
     * - Snaps left-column edges within `0.026` to a clean vertical margin line
     * - Samples real ink color + detects metallic silver/gold foil printing directly from the card pixels
     * - Excludes network wordmarks that are being replaced by a crisp bundled vector decal!
     */
    fun buildSnappedTextPlacements(
        warpedBitmap: Bitmap?,
        visualLines: List<VisualOcrLine>,
        detectedNumber: String,
        issuer: String,
        title: String,
        subtitle: String,
        replacedNetworkBox: CardAnchorBox?,
        isFront: Boolean
    ): List<CardTextPlacement> {
        if (visualLines.isEmpty()) return emptyList()
        val w = warpedBitmap?.width?.coerceAtLeast(1) ?: 1024
        val h = warpedBitmap?.height?.coerceAtLeast(1) ?: 646
        val px = if (warpedBitmap != null) {
            IntArray(w * h).also { warpedBitmap.getPixels(it, 0, w, 0, 0, w, h) }
        } else {
            null
        }

        val compactNum = detectedNumber.replace(" ", "").uppercase()

        // Filter out noise lines and any wordmark inside a replaced vector network logo box
        val cleanLines = visualLines.filter { ln ->
            val txt = ln.text.trim()
            if (txt.isBlank() || CardOcrEngine.isLikelyGibberishText(txt)) return@filter false
            if (replacedNetworkBox != null) {
                val ix = min(ln.normRight, replacedNetworkBox.normX + replacedNetworkBox.normW) -
                    max(ln.normLeft, replacedNetworkBox.normX)
                val iy = min(ln.normBottom, replacedNetworkBox.normY + replacedNetworkBox.normH) -
                    max(ln.normTop, replacedNetworkBox.normY)
                if (ix > 0.01f && iy > 0.01f) {
                    val ov = (ix * iy) / (ln.normWidth * ln.normHeight).coerceAtLeast(0.0001f)
                    if (ov > 0.45f) return@filter false
                }
            }
            true
        }
        if (cleanLines.isEmpty()) return emptyList()

        // 1. Horizontal baseline snapping: cluster lines with nearly identical Y bottom/center
        val snappedTop = FloatArray(cleanLines.size) { cleanLines[it].normTop }
        val snappedLeft = FloatArray(cleanLines.size) { cleanLines[it].normLeft }
        val snappedW = FloatArray(cleanLines.size) { cleanLines[it].normWidth }
        val snappedH = FloatArray(cleanLines.size) { cleanLines[it].normHeight }

        val rowVisited = BooleanArray(cleanLines.size)
        for (i in cleanLines.indices) {
            if (rowVisited[i]) continue
            val group = mutableListOf(i)
            rowVisited[i] = true
            for (j in i + 1 until cleanLines.size) {
                if (rowVisited[j]) continue
                if (abs(cleanLines[i].normCenterY - cleanLines[j].normCenterY) <= 0.018f &&
                    abs(cleanLines[i].normHeight - cleanLines[j].normHeight) <= 0.020f
                ) {
                    group.add(j)
                    rowVisited[j] = true
                }
            }
            if (group.size >= 2) {
                val avgBottom = group.map { cleanLines[it].normBottom }.average().toFloat()
                val avgH = group.map { cleanLines[it].normHeight }.average().toFloat()
                for (idx in group) {
                    snappedH[idx] = avgH
                    snappedTop[idx] = (avgBottom - avgH).coerceIn(0.03f, 0.94f)
                }
            }
        }

        // 2. Vertical left-margin column snapping (eliminates hand jitter on stacked card rows!)
        val colVisited = BooleanArray(cleanLines.size)
        for (i in cleanLines.indices) {
            if (colVisited[i]) continue
            val group = mutableListOf(i)
            colVisited[i] = true
            for (j in i + 1 until cleanLines.size) {
                if (colVisited[j]) continue
                if (abs(snappedLeft[i] - snappedLeft[j]) <= 0.026f) {
                    group.add(j)
                    colVisited[j] = true
                }
            }
            if (group.size >= 2) {
                val snapX = group.map { snappedLeft[it] }.average().toFloat().coerceIn(0.045f, 0.85f)
                for (idx in group) {
                    snappedLeft[idx] = snapX
                }
            }
        }

        // 3. Assign semantic role + sample real ink color & metallic foil glint per box
        val placements = mutableListOf<CardTextPlacement>()
        for (i in cleanLines.indices) {
            val ln = cleanLines[i]
            val txt = ln.text.trim()
            val up = txt.uppercase()
            val normCompact = up.replace(" ", "")

            val isCardNumber = compactNum.isNotBlank() &&
                (normCompact == compactNum || (normCompact.length >= 8 && compactNum.contains(normCompact)))
            val isIssuer = issuer.isNotBlank() && (up == issuer.uppercase() || issuer.uppercase().contains(up) && up.length >= 4 && ln.normCenterY < 0.34f)
            val isHolder = title.isNotBlank() && up == title.uppercase() && ln.normCenterY >= 0.56f
            val isTier = subtitle.isNotBlank() && up == subtitle.uppercase()
            val isDate = Regex("""\b\d{1,2}/\d{2,4}\b""").containsMatchIn(txt)

            val role = when {
                isCardNumber -> "NUMBER"
                isIssuer -> "ISSUER"
                isHolder -> "HOLDER"
                isTier -> "TIER"
                isDate -> "DATE"
                else -> "INFO"
            }

            val (inkColor, isMetallic) = if (px != null) {
                sampleTextInkAndMetallic(
                    px = px,
                    w = w,
                    h = h,
                    normLeft = snappedLeft[i],
                    normTop = snappedTop[i],
                    normW = snappedW[i],
                    normH = snappedH[i],
                    isCardNumber = isCardNumber
                )
            } else {
                0xFF141820.toInt() to (isFront && isCardNumber)
            }

            val isEmbossed = isFront && (isCardNumber || isHolder || (ln.normHeight >= 0.044f && isIssuer))

            placements.add(
                CardTextPlacement(
                    text = txt,
                    role = role,
                    normX = snappedLeft[i].coerceIn(0.04f, 0.92f),
                    normY = snappedTop[i].coerceIn(0.035f, 0.93f),
                    normW = snappedW[i].coerceIn(0.05f, 0.92f),
                    normH = snappedH[i].coerceIn(0.022f, 0.14f),
                    isEmbossed = isEmbossed,
                    isMetallicInk = isMetallic || (isFront && isCardNumber),
                    colorHex = (inkColor.toLong() and 0xFFFFFFFFL)
                )
            )
        }
        return placements
    }

    /**
     * Samples the foreground ink pixels inside an OCR box against the immediate outer ring
     * background to recover true printed/foil text color and detect silver/gold metallic ink!
     */
    private fun sampleTextInkAndMetallic(
        px: IntArray,
        w: Int,
        h: Int,
        normLeft: Float,
        normTop: Float,
        normW: Float,
        normH: Float,
        isCardNumber: Boolean
    ): Pair<Int, Boolean> {
        val x0 = (normLeft * w).toInt().coerceIn(2, w - 4)
        val y0 = (normTop * h).toInt().coerceIn(2, h - 4)
        val x1 = ((normLeft + normW) * w).toInt().coerceIn(x0 + 2, w - 2)
        val y1 = ((normTop + normH) * h).toInt().coerceIn(y0 + 2, h - 2)

        // Outer ring background estimate
        var bgR = 0f; var bgG = 0f; var bgB = 0f; var bgN = 0
        val rx0 = (x0 - 5).coerceAtLeast(0)
        val rx1 = (x1 + 5).coerceAtMost(w - 1)
        val ry0 = (y0 - 5).coerceAtLeast(0)
        val ry1 = (y1 + 5).coerceAtMost(h - 1)
        for (x in rx0..rx1 step 4) {
            for (y in listOf(ry0, ry1)) {
                val c = px[y * w + x]
                bgR += Color.red(c); bgG += Color.green(c); bgB += Color.blue(c); bgN++
            }
        }
        bgR /= bgN.coerceAtLeast(1); bgG /= bgN.coerceAtLeast(1); bgB /= bgN.coerceAtLeast(1)
        val bgLuma = (0.299f * bgR + 0.587f * bgG + 0.114f * bgB) / 255f

        // Collect the top-contrast foreground pixels inside the text box
        var fgR = 0f; var fgG = 0f; var fgB = 0f; var fgN = 0
        var metallicVotes = 0
        val hsv = FloatArray(3)
        for (y in y0..y1 step 2) {
            val row = y * w
            for (x in x0..x1 step 2) {
                val c = px[row + x]
                val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
                val dist = sqrt((r - bgR) * (r - bgR) + (g - bgG) * (g - bgG) + (b - bgB) * (b - bgB))
                if (dist > 44f) {
                    fgR += r; fgG += g; fgB += b; fgN++
                    Color.RGBToHSV(r, g, b, hsv)
                    val isGoldFoil = hsv[0] in 28f..56f && hsv[1] in 0.18f..0.70f && hsv[2] > 0.58f
                    val isSilverFoil = hsv[1] < 0.14f && hsv[2] in 0.66f..0.95f && bgLuma < 0.50f
                    if (isGoldFoil || isSilverFoil) metallicVotes++
                }
            }
        }

        if (fgN < 6) {
            val fallbackInk = if (bgLuma > 0.44f) Color.rgb(16, 20, 28) else Color.rgb(244, 246, 250)
            return Pair(fallbackInk, isCardNumber && bgLuma < 0.44f)
        }

        val avgR = (fgR / fgN).toInt().coerceIn(0, 255)
        val avgG = (fgG / fgN).toInt().coerceIn(0, 255)
        val avgB = (fgB / fgN).toInt().coerceIn(0, 255)
        val isMetallic = metallicVotes.toFloat() / fgN >= 0.32f

        // Boost crisp legibility if sampled ink is close to black/white while keeping true colored/gold inks!
        val fgLuma = (0.299f * avgR + 0.587f * avgG + 0.114f * avgB) / 255f
        val contrastDiff = abs(fgLuma - bgLuma)
        Color.RGBToHSV(avgR, avgG, avgB, hsv)
        val resolvedColor = when {
            contrastDiff < 0.24f -> if (bgLuma > 0.46f) Color.rgb(14, 18, 26) else Color.rgb(246, 248, 252)
            hsv[1] < 0.18f && fgLuma < 0.34f -> Color.rgb(16, 20, 28)
            hsv[1] < 0.18f && fgLuma > 0.72f -> Color.rgb(244, 246, 250)
            else -> Color.rgb(avgR, avgG, avgB)
        }
        return Pair(resolvedColor, isMetallic)
    }
}
