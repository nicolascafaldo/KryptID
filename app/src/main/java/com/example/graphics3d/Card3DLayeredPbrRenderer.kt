package com.example.graphics3d

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import com.example.data.model.AnchorKind
import com.example.data.model.AssetType
import com.example.data.model.BarcodeType
import com.example.data.model.CardAnchorBox
import com.example.data.model.CardTextPlacement
import com.example.data.model.WalletPass
import com.example.util.BarcodeEngine
import kotlin.math.min

/**
 * Step 4: Procedural Layering & Metallic/Roughness PBR Map Generator for 3D Cards.
 *
 * Composites separate high-resolution shader layers instead of a single baked camera photo:
 *  - Layer 1 (Albedo): Clean MI-GAN inpainted 1024x646 background artwork.
 *  - Layer 2 (Vector Decals): Crisp bundled payment network emblems (VISA, Mastercard, Amex,
 *    Discover, JCB, UnionPay, Diners) & contactless waves placed at exact detected anchor boxes,
 *    written with metallic foil PBR values & bevel height.
 *  - Layer 3 (Crisp Positioned Text): Renders snapped OCR text blocks at exact normalized
 *    `(x, y, w, h)` coordinates onto Albedo, Sobel Height/Normal Map (for embossed lettering),
 *    Metallic/Roughness PBR Map (silver/gold foil glint), and tactile 3D extrusion mask.
 *  - Layer 4 (Scannable Codes): Crisp matte 1D barcodes & 2D QR/Data Matrix quiet-zone pads
 *    aligned 1:1 with the 3D mesh anchor coordinates.
 */
object Card3DLayeredPbrRenderer {

    private const val PBR_POT = 512

    /**
     * Renders one face (front or back) using the clean inpainted artwork + exact-box vector & text
     * layers, populating Albedo, Height (for Normal Map), 3D Extrusion Mask, and Metallic/Roughness PBR Map.
     *
     * PBR encoding: R = Metallic (0..255), G = Roughness (0..255), B = AO (255).
     */
    fun renderInpaintedLayeredFace(
        albedoCanvas: Canvas,
        heightCanvas: Canvas,
        maskCanvas: Canvas,
        pbrBitmap: Bitmap,
        artworkBitmap: Bitmap,
        w: Float,
        h: Float,
        pass: WalletPass,
        isFront: Boolean,
        displayTf: Typeface,
        monoTf: Typeface,
        isArmed: Boolean
    ) {
        val pbrCanvas = Canvas(pbrBitmap).apply {
            scale(pbrBitmap.width / w, pbrBitmap.height / h)
        }

        // Base material: clean satin plastic/metal card finish
        val baseMetallic = when {
            pass.skinStyle.name.contains("METAL", ignoreCase = true) ||
                pass.skinStyle.name.contains("CHROME", ignoreCase = true) ||
                pass.skinStyle.name.contains("TITANIUM", ignoreCase = true) -> 135
            else -> 24
        }
        val baseRoughness = when {
            baseMetallic > 100 -> 86
            else -> 118
        }
        pbrCanvas.drawColor(Color.rgb(baseMetallic, baseRoughness, 255))
        heightCanvas.drawColor(Color.rgb(128, 128, 128))

        // ── LAYER 1: Clean Inpainted Background Artwork (UV 0..1 -> 0..w, 0..h) ──
        val dstRect = RectF(0f, 0f, w, h)
        val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        albedoCanvas.drawBitmap(artworkBitmap, null, dstRect, artPaint)

        // Subtle card-edge rim shading so edges sit naturally inside the 3D chamfered bevel
        val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            color = Color.argb(45, 0, 0, 0)
        }
        albedoCanvas.drawRoundRect(RectF(3f, 3f, w - 3f, h - 3f), 28f, 28f, edgePaint)

        val anchors = if (isFront) pass.frontAnchors else pass.backAnchors
        val textBlocks = if (isFront) pass.frontTextBlocks else pass.backTextBlocks
        val barcodeType = if (isFront) pass.barcodeType else pass.backBarcodeType
        val barcodeValue = if (isFront) pass.barcodeValue else pass.backBarcodeValue

        // ── LAYER 2: Hardware Anchors & Crisp Bundled Vector Network Decals ──
        if (!isFront && pass.hasMagstripe) {
            val magRect = RectF(0f, h * 0.095f, w, h * 0.255f)
            albedoCanvas.drawRect(magRect, Paint().apply { color = Color.rgb(18, 20, 24) })
            heightCanvas.drawRect(magRect, Paint().apply { color = Color.rgb(106, 106, 106) })
            // Glossy magnetic stripe (medium metallic, low roughness)
            pbrCanvas.drawRect(magRect, Paint().apply { color = Color.rgb(142, 42, 255) })
        }

        if (isFront) {
            // EMV Chip recessed socket + high-metallic PBR zone directly under the 3D .obj chip
            val chipAnchor = anchors.firstOrNull { it.kind == AnchorKind.EMV_CHIP }
            if (pass.hasChip && chipAnchor != null) {
                val cr = anchorToRect(chipAnchor, w, h)
                val bevelP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(70, 0, 0, 0)
                    style = Paint.Style.STROKE
                    strokeWidth = 4f
                }
                albedoCanvas.drawRoundRect(cr, 14f, 14f, bevelP)
                heightCanvas.drawRoundRect(cr, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(212, 212, 212)
                })
                // Very high metallic / low roughness for EMV gold/silver contacts
                pbrCanvas.drawRoundRect(cr, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(246, 34, 255)
                })
            }

            // Contactless RFID wave icon
            val rfidAnchor = anchors.firstOrNull { it.kind == AnchorKind.CONTACTLESS }
            if (rfidAnchor != null) {
                val rr = anchorToRect(rfidAnchor, w, h)
                val localDark = isRegionDark(artworkBitmap, rfidAnchor.normX + rfidAnchor.normW * 0.5f, rfidAnchor.normY + rfidAnchor.normH * 0.5f)
                val waveColor = if (localDark) Color.rgb(240, 244, 250) else Color.rgb(28, 32, 40)
                drawContactlessVector(albedoCanvas, heightCanvas, pbrCanvas, rr, waveColor)
            }

            // Quick Win #2: Crisp Bundled Vector Payment Network Emblem (replaces blurry photo logo!)
            val netAnchor = anchors.firstOrNull { it.kind == AnchorKind.NETWORK_LOGO }
            val netName = (netAnchor?.label?.takeIf { it.isNotBlank() } ?: pass.detectedNetwork).uppercase()
            if (netAnchor != null && netName.isNotBlank()) {
                val nr = anchorToRect(netAnchor, w, h)
                val localDark = isRegionDark(artworkBitmap, netAnchor.normX + netAnchor.normW * 0.5f, netAnchor.normY + netAnchor.normH * 0.5f)
                drawNetworkVectorDecal(
                    albedoCanvas = albedoCanvas,
                    heightCanvas = heightCanvas,
                    pbrCanvas = pbrCanvas,
                    rect = nr,
                    network = netName,
                    isDarkBg = localDark,
                    displayTf = displayTf
                )
            }
        }

        // ── LAYER 3: Crisp Positioned OCR Text Overlay + Embossed Normal + Foil Metallic PBR ──
        for (tb in textBlocks) {
            val txt = tb.text.trim()
            if (txt.isEmpty()) continue
            val box = RectF(
                (tb.normX * w).coerceIn(14f, w - 24f),
                (tb.normY * h).coerceIn(12f, h - 22f),
                ((tb.normX + tb.normW) * w).coerceIn(28f, w - 14f),
                ((tb.normY + tb.normH) * h).coerceIn(24f, h - 12f)
            )
            val boxW = (box.width()).coerceAtLeast(24f)
            val boxH = (box.height()).coerceAtLeast(14f)

            val tf = when (tb.role) {
                "CARD_NUMBER", "DATE" -> monoTf
                "ISSUER", "TITLE", "HOLDER" -> displayTf
                else -> monoTf
            }
            val rawInk = tb.colorHex.toInt()
            val localDark = isRegionDark(artworkBitmap, tb.normX + tb.normW * 0.5f, tb.normY + tb.normH * 0.5f)
            val inkLum = (0.299f * Color.red(rawInk) + 0.587f * Color.green(rawInk) + 0.114f * Color.blue(rawInk)) / 255f
            // Guarantee crisp readability against the local inpainted background color!
            val finalInk = when {
                localDark && inkLum < 0.45f -> Color.rgb(242, 246, 252)
                !localDark && inkLum > 0.62f -> Color.rgb(18, 22, 30)
                else -> rawInk
            }

            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = tf
                color = finalInk
                letterSpacing = if (tb.role == "CARD_NUMBER") 0.08f else 0.03f
                textSize = (boxH * 0.88f).coerceIn(13f, 58f)
            }
            // Fit precisely inside the detected normalized width so nothing EVER clips or overflows!
            var measured = paint.measureText(txt)
            if (measured > boxW * 1.04f && measured > 1f) {
                paint.textSize = (paint.textSize * (boxW * 1.02f / measured)).coerceAtLeast(10.5f)
                measured = paint.measureText(txt)
            }

            val fm = paint.fontMetrics
            val baselineY = (box.centerY() - (fm.ascent + fm.descent) * 0.5f)
                .coerceIn(14f - fm.ascent, h - 10f - fm.descent)
            val drawX = box.left.coerceAtMost((w - 14f - measured).coerceAtLeast(14f))

            // Subtle drop shadow for embossed or silver/gold foil lettering
            if (tb.isEmbossed || tb.isMetallicInk) {
                val shadowP = Paint(paint).apply {
                    color = Color.argb(if (localDark) 130 else 65, 0, 0, 0)
                }
                albedoCanvas.drawText(txt, drawX + 1.8f, baselineY + 2.0f, shadowP)
            }
            albedoCanvas.drawText(txt, drawX, baselineY, paint)

            // Height/Normal map relief so 3D directional lighting catches embossed/debossed lettering
            val heightLevel = when {
                tb.isEmbossed -> 236
                tb.role == "ISSUER" || tb.role == "TITLE" -> 196
                else -> 166
            }
            val heightP = Paint(paint).apply {
                color = Color.rgb(heightLevel, heightLevel, heightLevel)
            }
            heightCanvas.drawText(txt, drawX, baselineY, heightP)

            // Metallic/Roughness PBR highlight for silver/gold foil & embossed numbers!
            if (tb.isMetallicInk || tb.isEmbossed) {
                val pbrTextP = Paint(paint).apply {
                    color = Color.rgb(224, 44, 255) // high metallic, low roughness
                }
                pbrCanvas.drawText(txt, drawX, baselineY, pbrTextP)
            } else {
                val pbrInkP = Paint(paint).apply {
                    color = Color.rgb(42, 132, 255)
                }
                pbrCanvas.drawText(txt, drawX, baselineY, pbrInkP)
            }

            // Physical 3D extrusion mask ONLY for embossed card numbers/names so flat text stays crisp
            if (tb.isEmbossed) {
                val maskP = Paint(paint).apply { color = Color.WHITE }
                maskCanvas.drawText(txt, drawX, baselineY, maskP)
            }
        }

        // ── LAYER 4: Scannable 1D Barcode & 2D QR / Data Matrix Quiet-Zone Pads ──
        if (barcodeType != BarcodeType.NONE && barcodeValue.isNotBlank()) {
            if (barcodeType.is2DSquare) {
                val qrAnchor = anchors.firstOrNull { it.kind == AnchorKind.BARCODE_2D }
                val padRect = if (qrAnchor != null) {
                    val side = min(qrAnchor.normW * w, qrAnchor.normH * h).coerceIn(110f, h * 0.48f)
                    val cx = (qrAnchor.normX + qrAnchor.normW * 0.5f) * w
                    val cy = (qrAnchor.normY + qrAnchor.normH * 0.5f) * h
                    RectF(
                        (cx - side * 0.56f).coerceIn(14f, w - side - 14f),
                        (cy - side * 0.56f).coerceIn(14f, h - side - 14f),
                        (cx + side * 0.56f).coerceIn(side + 14f, w - 14f),
                        (cy + side * 0.56f).coerceIn(side + 14f, h - 14f)
                    )
                } else {
                    val side = h * 0.34f
                    if (isFront) {
                        RectF(w - side - 36f, h * 0.28f, w - 36f, h * 0.28f + side)
                    } else {
                        RectF(36f, h * 0.42f, 36f + side, h * 0.42f + side)
                    }
                }
                // Crisp matte white quiet-zone backing pad for 3D extruded QR / Data Matrix
                albedoCanvas.drawRoundRect(padRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
                pbrCanvas.drawRoundRect(padRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(0, 224, 255) // zero metallic, matte paper roughness for scan reliability
                })
                heightCanvas.drawRoundRect(padRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(142, 142, 142)
                })
            } else {
                val bcAnchor = anchors.firstOrNull { it.kind == AnchorKind.BARCODE_1D }
                val bcRect = if (bcAnchor != null) {
                    anchorToRect(bcAnchor, w, h, padX = 10f, padY = 8f)
                } else {
                    RectF(w * 0.52f, h * 0.24f, w * 0.94f, h * 0.48f)
                }
                val bcBmp = BarcodeEngine.generateBarcodeBitmap(
                    content = barcodeValue,
                    type = barcodeType,
                    widthPx = 560,
                    heightPx = 200
                )
                if (bcBmp != null) {
                    albedoCanvas.drawRoundRect(bcRect, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
                    val inner = RectF(bcRect.left + 10f, bcRect.top + 8f, bcRect.right - 10f, bcRect.bottom - 8f)
                    albedoCanvas.drawBitmap(bcBmp, null, inner, Paint(Paint.FILTER_BITMAP_FLAG))
                    bcBmp.recycle()
                    // Matte zero-glare finish over barcode
                    pbrCanvas.drawRoundRect(bcRect, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.rgb(0, 228, 255)
                    })
                }
            }
        }

        // Armed NFC subtle edge indicator
        if (isFront && isArmed) {
            val armP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 8f
                color = Color.rgb(255, 76, 16)
            }
            albedoCanvas.drawRoundRect(RectF(6f, 6f, w - 6f, h - 6f), 26f, 26f, armP)
        }
    }

    /**
     * Builds a meaningful Metallic/Roughness PBR map for procedural cards, chips, tags & coins
     * from their height map + text extrusion mask so embossed lettering, coin rims, and chip pads
     * catch realistic metallic sheen in the PBR shader!
     */
    fun buildProceduralPbrMap(
        pass: WalletPass,
        heightBitmap: Bitmap,
        textMaskBitmap: Bitmap,
        isFront: Boolean
    ): Bitmap {
        val pbr = createBitmap(PBR_POT, PBR_POT)
        val baseMetallic = when (pass.assetType) {
            AssetType.COIN -> 212
            AssetType.CHIP -> 148
            AssetType.TAG -> 84
            AssetType.CARD -> when {
                pass.skinStyle.name.contains("METAL", ignoreCase = true) ||
                    pass.skinStyle.name.contains("TITANIUM", ignoreCase = true) ||
                    pass.skinStyle.name.contains("CHROME", ignoreCase = true) -> 168
                else -> 36
            }
        }
        val baseRoughness = when (pass.assetType) {
            AssetType.COIN -> 54
            AssetType.CHIP -> 78
            AssetType.TAG -> 112
            AssetType.CARD -> if (baseMetallic > 100) 76 else 114
        }

        val hScaled = Bitmap.createScaledBitmap(heightBitmap, PBR_POT, PBR_POT, true)
        val mScaled = Bitmap.createScaledBitmap(textMaskBitmap, PBR_POT, PBR_POT, true)
        val hPx = IntArray(PBR_POT * PBR_POT)
        val mPx = IntArray(PBR_POT * PBR_POT)
        hScaled.getPixels(hPx, 0, PBR_POT, 0, 0, PBR_POT, PBR_POT)
        mScaled.getPixels(mPx, 0, PBR_POT, 0, 0, PBR_POT, PBR_POT)
        hScaled.recycle()
        mScaled.recycle()

        val out = IntArray(PBR_POT * PBR_POT)
        for (i in out.indices) {
            val hVal = hPx[i] and 0xFF
            val isRaisedText = (mPx[i] and 0xFF) > 100
            val m = when {
                isRaisedText -> (baseMetallic + 115).coerceIn(160, 238)
                hVal > 165 -> (baseMetallic + 65).coerceIn(60, 230)
                else -> baseMetallic
            }
            val r = when {
                isRaisedText -> 48
                hVal > 165 -> (baseRoughness - 24).coerceIn(36, 200)
                else -> baseRoughness
            }
            out[i] = (0xFF shl 24) or (m shl 16) or (r shl 8) or 0xFF
        }

        pbr.setPixels(out, 0, PBR_POT, 0, 0, PBR_POT, PBR_POT)

        // Ensure procedural card barcodes stay matte zero-glare
        val c = Canvas(pbr)
        val bcType = if (isFront) pass.barcodeType else pass.backBarcodeType
        val bcVal = if (isFront) pass.barcodeValue else pass.backBarcodeValue
        if (bcType != BarcodeType.NONE && bcVal.isNotBlank() && !bcType.is2DSquare) {
            c.drawRect(PBR_POT * 0.48f, PBR_POT * 0.22f, PBR_POT * 0.96f, PBR_POT * 0.56f, Paint().apply {
                color = Color.rgb(0, 224, 255)
            })
        }
        return pbr
    }

    /**
     * Quick Win #2: Crisp Bundled Procedural Vector Payment Network Decals.
     * Replaces blurry photographed corner logos with sharp foil-mapped vector art!
     */
    private fun drawNetworkVectorDecal(
        albedoCanvas: Canvas,
        heightCanvas: Canvas,
        pbrCanvas: Canvas,
        rect: RectF,
        network: String,
        isDarkBg: Boolean,
        displayTf: Typeface
    ) {
        val foilPbr = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(232, 40, 255) }
        val bevelHeight = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(198, 198, 198) }

        when (network) {
            "MASTERCARD" -> {
                val r = min(rect.height() * 0.42f, rect.width() * 0.28f)
                val cy = rect.centerY()
                val leftCx = rect.centerX() - r * 0.62f
                val rightCx = rect.centerX() + r * 0.62f
                albedoCanvas.drawCircle(leftCx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(235, 0, 27)
                })
                albedoCanvas.drawCircle(rightCx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(232, 247, 158, 27)
                })
                // Interlocking amber lens center
                val overlap = Path().apply {
                    addCircle(leftCx, cy, r, Path.Direction.CW)
                }
                val rightPath = Path().apply {
                    addCircle(rightCx, cy, r, Path.Direction.CW)
                }
                overlap.op(rightPath, Path.Op.INTERSECT)
                albedoCanvas.drawPath(overlap, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(255, 95, 0)
                })
                heightCanvas.drawCircle(leftCx, cy, r, bevelHeight)
                heightCanvas.drawCircle(rightCx, cy, r, bevelHeight)
                pbrCanvas.drawCircle(leftCx, cy, r, foilPbr)
                pbrCanvas.drawCircle(rightCx, cy, r, foilPbr)
            }

            "VISA" -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = Typeface.create(displayTf, Typeface.BOLD_ITALIC)
                    textAlign = Paint.Align.CENTER
                    textSize = (rect.height() * 0.84f).coerceIn(24f, 68f)
                    color = if (isDarkBg) Color.rgb(246, 249, 255) else Color.rgb(20, 52, 203)
                    letterSpacing = 0.04f
                }
                val fm = p.fontMetrics
                val baseY = rect.centerY() - (fm.ascent + fm.descent) * 0.5f
                albedoCanvas.drawText("VISA", rect.centerX(), baseY, p)
                // Signature gold tip accent bar
                albedoCanvas.drawRect(
                    rect.left + rect.width() * 0.08f,
                    rect.top + rect.height() * 0.14f,
                    rect.left + rect.width() * 0.24f,
                    rect.top + rect.height() * 0.26f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(247, 182, 0) }
                )
                heightCanvas.drawText("VISA", rect.centerX(), baseY, Paint(p).apply { color = Color.rgb(206, 206, 206) })
                pbrCanvas.drawText("VISA", rect.centerX(), baseY, Paint(p).apply { color = Color.rgb(236, 36, 255) })
            }

            "AMEX" -> {
                val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        rect.left, rect.top, rect.right, rect.bottom,
                        Color.rgb(0, 111, 207), Color.rgb(0, 82, 165), Shader.TileMode.CLAMP
                    )
                }
                albedoCanvas.drawRoundRect(rect, 10f, 10f, boxPaint)
                albedoCanvas.drawRoundRect(rect, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 3f
                    color = Color.WHITE
                })
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = displayTf
                    textAlign = Paint.Align.CENTER
                    textSize = (rect.height() * 0.34f).coerceIn(14f, 30f)
                    color = Color.WHITE
                }
                albedoCanvas.drawText("AMERICAN", rect.centerX(), rect.centerY() - 4f, tp)
                albedoCanvas.drawText("EXPRESS", rect.centerX(), rect.centerY() + tp.textSize * 0.92f, tp)
                heightCanvas.drawRoundRect(rect, 10f, 10f, bevelHeight)
                pbrCanvas.drawRoundRect(rect, 10f, 10f, foilPbr)
            }

            "DISCOVER" -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = displayTf
                    textAlign = Paint.Align.CENTER
                    textSize = (rect.height() * 0.44f).coerceIn(16f, 36f)
                    color = if (isDarkBg) Color.WHITE else Color.rgb(24, 28, 36)
                }
                albedoCanvas.drawText("DISCOVER", rect.centerX(), rect.centerY(), p)
                val swoop = RectF(rect.left + rect.width() * 0.14f, rect.centerY() + 6f, rect.right - rect.width() * 0.14f, rect.bottom - 4f)
                albedoCanvas.drawArc(swoop, 0f, 180f, true, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(245, 118, 22)
                })
                heightCanvas.drawRect(rect, bevelHeight)
                pbrCanvas.drawRect(rect, foilPbr)
            }

            else -> {
                // JCB / UNIONPAY / DINERS crisp foil badge
                val pillP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (isDarkBg) Color.argb(215, 240, 244, 250) else Color.argb(220, 18, 28, 48)
                }
                albedoCanvas.drawRoundRect(rect, 10f, 10f, pillP)
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = displayTf
                    textAlign = Paint.Align.CENTER
                    textSize = (rect.height() * 0.46f).coerceIn(16f, 34f)
                    color = if (isDarkBg) Color.rgb(18, 24, 38) else Color.WHITE
                }
                val fm = tp.fontMetrics
                albedoCanvas.drawText(network.take(10), rect.centerX(), rect.centerY() - (fm.ascent + fm.descent) * 0.5f, tp)
                heightCanvas.drawRoundRect(rect, 10f, 10f, bevelHeight)
                pbrCanvas.drawRoundRect(rect, 10f, 10f, foilPbr)
            }
        }
    }

    private fun drawContactlessVector(
        albedoCanvas: Canvas,
        heightCanvas: Canvas,
        pbrCanvas: Canvas,
        rect: RectF,
        colorInt: Int
    ) {
        val cx = rect.left + rect.width() * 0.22f
        val cy = rect.centerY()
        val maxR = min(rect.width(), rect.height()) * 0.62f
        val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = (maxR * 0.14f).coerceIn(2.6f, 5.5f)
            color = colorInt
        }
        val hP = Paint(strokeP).apply { color = Color.rgb(196, 196, 196) }
        val pP = Paint(strokeP).apply { color = Color.rgb(218, 50, 255) }

        for (step in 1..4) {
            val r = maxR * (step / 4f)
            val arcRect = RectF(cx - r, cy - r, cx + r, cy + r)
            albedoCanvas.drawArc(arcRect, -42f, 84f, false, strokeP)
            heightCanvas.drawArc(arcRect, -42f, 84f, false, hP)
            pbrCanvas.drawArc(arcRect, -42f, 84f, false, pP)
        }
    }

    private fun anchorToRect(anchor: CardAnchorBox, w: Float, h: Float, padX: Float = 0f, padY: Float = 0f): RectF {
        val l = (anchor.normX * w - padX).coerceIn(10f, w - 30f)
        val t = (anchor.normY * h - padY).coerceIn(10f, h - 24f)
        val r = ((anchor.normX + anchor.normW) * w + padX).coerceIn(l + 20f, w - 10f)
        val b = ((anchor.normY + anchor.normH) * h + padY).coerceIn(t + 16f, h - 10f)
        return RectF(l, t, r, b)
    }

    private fun isRegionDark(bmp: Bitmap, normX: Float, normY: Float): Boolean {
        val cx = (normX * bmp.width).toInt().coerceIn(2, bmp.width - 3)
        val cy = (normY * bmp.height).toInt().coerceIn(2, bmp.height - 3)
        var sum = 0f
        var cnt = 0
        for (dy in -2..2) {
            for (dx in -2..2) {
                val p = bmp.getPixel(cx + dx, cy + dy)
                sum += 0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)
                cnt++
            }
        }
        return (sum / cnt.coerceAtLeast(1)) < 128f
    }
}
