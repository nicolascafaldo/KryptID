package com.example.graphics3d

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import com.example.R
import com.example.data.model.AssetDesignCatalog
import com.example.data.model.AssetType
import com.example.data.model.BarcodeType
import com.example.data.model.BorderStyle
import com.example.data.model.CardColorLayout
import com.example.data.model.CardFontStyle
import com.example.data.model.PassCategory
import com.example.data.model.PatternMotif
import com.example.data.model.WalletPass
import com.example.util.BarcodeEngine
import com.example.util.CardOcrEngine
import com.example.util.CardSymbolExtractor
import com.example.util.DecodedSymbolGlyph
import com.example.util.FreehandCodec
import com.example.util.PresetSymbolGlyphs
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class Card3DTextureBundle(
    val frontAlbedo: Bitmap,
    val frontNormal: Bitmap,
    val backAlbedo: Bitmap,
    val backNormal: Bitmap,
    val frontTextMask: Bitmap,
    val backTextMask: Bitmap,
    val frontFreehandPrimaryMask: Bitmap?,
    val frontFreehandAccentMask: Bitmap?,
    val backFreehandPrimaryMask: Bitmap?,
    val backFreehandAccentMask: Bitmap?,
    val primaryColor: FloatArray,
    val secondaryColor: FloatArray,
    val accentColor: FloatArray,
    val inkColor: FloatArray,
    val slabWallColor: FloatArray,
    val specularStrength: Float,
    val shininess: Float
)

/**
 * Generates high-DPI 1024x1024 Albedo textures, 1024x1024 Tangent-Space Normal Maps, and high-res
 * 420px extrusion masks so EVERY word, number, metadata field, hardware emblem, and freehand
 * drawing stroke is crisply beveled and physically raised in low-profile tactile 3D across all
 * 400 Styles & 40 Form Factors (Cards, Chips, Tags, Coins).
 */
object Card3DTextureGenerator {

    private const val ALBEDO_POT = 1024
    private const val NORMAL_POT = 1024
    private const val MASK_LONG_EDGE = 560

    fun generateCardTextures(context: Context, pass: WalletPass, isArmed: Boolean): Card3DTextureBundle {
        val form = AssetDesignCatalog.formFactorFor(pass.assetType, pass.formFactorIndex)
        val styleSpec = AssetDesignCatalog.styleFor(pass.assetType, pass.styleId)

        val aspect = (form.halfWidth / form.halfHeight).coerceIn(0.55f, 2.0f)
        val texW: Float
        val texH: Float
        val maskW: Int
        val maskH: Int
        if (aspect >= 1f) {
            texW = 1024f
            texH = (1024f / aspect).coerceIn(520f, 1024f)
            maskW = MASK_LONG_EDGE
            maskH = (MASK_LONG_EDGE / aspect).toInt().coerceIn(220, MASK_LONG_EDGE)
        } else {
            texH = 1024f
            texW = (1024f * aspect).coerceIn(560f, 1024f)
            maskH = MASK_LONG_EDGE
            maskW = (MASK_LONG_EDGE * aspect).toInt().coerceIn(228, MASK_LONG_EDGE)
        }

        val fonts = loadFontBundle(context)
        val primary = pass.primaryHex.toInt()
        val secondary = pass.secondaryHex.toInt()
        val accent = pass.accentHex.toInt()
        val isBright = wcagLuminance(primary) > 0.34f
        val ink = if (isBright) Color.rgb(12, 15, 22) else Color.rgb(246, 248, 252)
        val secondaryIsDarkRich = wcagLuminance(secondary) < 0.42f
        val badgeBg = when {
            isBright && secondaryIsDarkRich -> secondary
            isBright -> Color.rgb(14, 17, 24)
            else -> Color.rgb(246, 248, 252)
        }
        val badgeText = if (isBright) Color.rgb(246, 248, 252) else Color.rgb(14, 17, 24)
        val seamInk = if (isBright) Color.rgb(18, 22, 30) else Color.rgb(10, 12, 18)
        val slabWall = if (isBright) blendColors(primary, seamInk, 0.22f) else blendColors(primary, Color.WHITE, 0.14f)

        val embossedNumber = resolveCardNumber(pass)

        // --- FRONT ALBEDO + 1024 NORMAL + HIGH-RES RAISED 3D TEXT MASK ---
        val frontAlbedo = createBitmap(ALBEDO_POT, ALBEDO_POT)
        val frontHeight = createBitmap(NORMAL_POT, NORMAL_POT)
        val frontTextMask = createBitmap(maskW, maskH)

        val frontAlbedoCanvas = Canvas(frontAlbedo).apply { scale(ALBEDO_POT / texW, ALBEDO_POT / texH) }
        val frontHeightCanvas = Canvas(frontHeight).apply { scale(NORMAL_POT / texW, NORMAL_POT / texH) }
        val frontMaskCanvas = Canvas(frontTextMask).apply {
            drawColor(Color.BLACK)
            scale(maskW / texW, maskH / texH)
        }

        renderFrontFace(
            albedoCanvas = frontAlbedoCanvas,
            heightCanvas = frontHeightCanvas,
            maskCanvas = frontMaskCanvas,
            w = texW,
            h = texH,
            pass = pass,
            borderStyle = styleSpec.borderStyle,
            isArmed = isArmed,
            primary = primary,
            secondary = secondary,
            accent = accent,
            ink = ink,
            badgeBg = badgeBg,
            badgeText = badgeText,
            seamInk = seamInk,
            isBright = isBright,
            embossedNumber = embossedNumber,
            fonts = fonts
        )
        clipMaskToSafeSilhouette(frontTextMask, pass.assetType, pass.formFactorIndex)
        val frontNormal = heightToNormalMap(frontHeight, strength = 2.0f)
        frontHeight.recycle()

        // --- BACK ALBEDO + 1024 NORMAL + HIGH-RES RAISED 3D TEXT MASK ---
        val backAlbedo = createBitmap(ALBEDO_POT, ALBEDO_POT)
        val backHeight = createBitmap(NORMAL_POT, NORMAL_POT)
        val backTextMask = createBitmap(maskW, maskH)

        val backAlbedoCanvas = Canvas(backAlbedo).apply { scale(ALBEDO_POT / texW, ALBEDO_POT / texH) }
        val backHeightCanvas = Canvas(backHeight).apply { scale(NORMAL_POT / texW, NORMAL_POT / texH) }
        val backMaskCanvas = Canvas(backTextMask).apply {
            drawColor(Color.BLACK)
            scale(maskW / texW, maskH / texH)
        }

        renderBackFace(
            albedoCanvas = backAlbedoCanvas,
            heightCanvas = backHeightCanvas,
            maskCanvas = backMaskCanvas,
            w = texW,
            h = texH,
            pass = pass,
            borderStyle = styleSpec.borderStyle,
            primary = primary,
            secondary = secondary,
            accent = accent,
            ink = ink,
            badgeBg = badgeBg,
            badgeText = badgeText,
            seamInk = seamInk,
            isBright = isBright,
            embossedNumber = embossedNumber,
            fonts = fonts
        )
        clipMaskToSafeSilhouette(backTextMask, pass.assetType, pass.formFactorIndex)
        val backNormal = heightToNormalMap(backHeight, strength = 1.9f)
        backHeight.recycle()

        // --- FREEHAND 3D EXTRUSION MASKS (FRONT & BACK) ---
        val (fFreePrim, fFreeAcc) = renderFreehandMasks(
            encoded = pass.frontFreehandData,
            albedoCanvas = frontAlbedoCanvas,
            w = texW,
            h = texH,
            maskW = maskW,
            maskH = maskH,
            ink = ink,
            accent = accent,
            assetType = pass.assetType,
            formFactorIndex = pass.formFactorIndex
        )
        val (bFreePrim, bFreeAcc) = renderFreehandMasks(
            encoded = pass.backFreehandData,
            albedoCanvas = backAlbedoCanvas,
            w = texW,
            h = texH,
            maskW = maskW,
            maskH = maskH,
            ink = ink,
            accent = accent,
            assetType = pass.assetType,
            formFactorIndex = pass.formFactorIndex
        )

        return Card3DTextureBundle(
            frontAlbedo = frontAlbedo,
            frontNormal = frontNormal,
            backAlbedo = backAlbedo,
            backNormal = backNormal,
            frontTextMask = frontTextMask,
            backTextMask = backTextMask,
            frontFreehandPrimaryMask = fFreePrim,
            frontFreehandAccentMask = fFreeAcc,
            backFreehandPrimaryMask = bFreePrim,
            backFreehandAccentMask = bFreeAcc,
            primaryColor = colorToVec3(primary),
            secondaryColor = colorToVec3(secondary),
            accentColor = colorToVec3(accent),
            inkColor = colorToVec3(ink),
            slabWallColor = colorToVec3(slabWall),
            specularStrength = styleSpec.specularStrength,
            shininess = styleSpec.shininess
        )
    }

    fun generateEmvChipTexture(): Pair<Bitmap, Bitmap> {
        val pot = 512
        val w = 512f
        val h = 384f
        val albedo = createBitmap(pot, pot)
        val height = createBitmap(pot, pot)
        val ca = Canvas(albedo).apply { scale(1f, pot.toFloat() / h) }
        val ch = Canvas(height).apply { scale(1f, pot.toFloat() / h) }

        ca.drawColor(Color.rgb(230, 198, 120))
        ch.drawColor(Color.rgb(186, 186, 186))

        // Subtle brushed gold grain across EMV contact pads
        val grain = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(24, 255, 245, 200)
            strokeWidth = 2f
        }
        var gy = 4f
        while (gy < h) {
            ca.drawLine(0f, gy, w, gy, grain)
            gy += 8f
        }

        val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(34, 30, 22)
            style = Paint.Style.STROKE
            strokeWidth = 10f
            strokeJoin = Paint.Join.ROUND
        }
        val grooveH = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(42, 42, 42)
            style = Paint.Style.STROKE
            strokeWidth = 12f
            strokeJoin = Paint.Join.ROUND
        }

        val r = RectF(18f, 18f, w - 18f, h - 18f)
        ca.drawRoundRect(r, 34f, 34f, groovePaint)
        ch.drawRoundRect(r, 34f, 34f, grooveH)

        val x1 = w * 0.34f
        val x2 = w * 0.66f
        val y1 = h * 0.34f
        val y2 = h * 0.66f
        listOf(
            floatArrayOf(x1, 18f, x1, h - 18f),
            floatArrayOf(x2, 18f, x2, h - 18f),
            floatArrayOf(18f, y1, x1, y1),
            floatArrayOf(18f, y2, x1, y2),
            floatArrayOf(x2, y1, w - 18f, y1),
            floatArrayOf(x2, y2, w - 18f, y2)
        ).forEach { seg ->
            ca.drawLine(seg[0], seg[1], seg[2], seg[3], groovePaint)
            ch.drawLine(seg[0], seg[1], seg[2], seg[3], grooveH)
        }

        val centerPad = RectF(x1 + 18f, h * 0.25f, x2 - 18f, h * 0.75f)
        ca.drawRoundRect(centerPad, 18f, 18f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(245, 220, 152)
            style = Paint.Style.FILL
        })
        ca.drawRoundRect(centerPad, 18f, 18f, groovePaint)
        ch.drawRoundRect(centerPad, 18f, 18f, grooveH)

        val normal = heightToNormalMap(height, strength = 2.6f)
        height.recycle()
        return Pair(albedo, normal)
    }

    // ======================== FRONT & BACK FACE RENDERERS ========================

    private fun renderFrontFace(
        albedoCanvas: Canvas,
        heightCanvas: Canvas,
        maskCanvas: Canvas,
        w: Float,
        h: Float,
        pass: WalletPass,
        borderStyle: BorderStyle,
        isArmed: Boolean,
        primary: Int,
        secondary: Int,
        accent: Int,
        ink: Int,
        badgeBg: Int,
        badgeText: Int,
        seamInk: Int,
        isBright: Boolean,
        embossedNumber: String,
        fonts: FontBundle
    ) {
        heightCanvas.drawColor(Color.rgb(128, 128, 128))
        drawThreeColorLayout(albedoCanvas, heightCanvas, w, h, pass.colorLayout, primary, secondary, accent, seamInk, mirrored = false)
        drawPatternMotif(albedoCanvas, heightCanvas, w, h, pass.patternMotif, ink, accent)
        if (pass.assetType == AssetType.CARD && pass.formFactorIndex != 3 && pass.dbRibbonStyle.isNotBlank()) {
            drawDbRibbonGraphic(albedoCanvas, heightCanvas, w, h, pass.dbRibbonStyle, secondary, accent)
        }
        drawBorderFraming(albedoCanvas, heightCanvas, w, h, borderStyle, pass.assetType, ink)

        val displayTypeface = fonts.resolve(pass.fontStyle)
        val mono = fonts.resolveSecondary(pass.fontStyle)
        val lang = pass.language

        when (pass.assetType) {
            AssetType.COIN -> renderCoinFront(
                albedoCanvas, heightCanvas, maskCanvas, w, h, pass, isArmed,
                primary, ink, accent, badgeBg, badgeText, isBright, embossedNumber, displayTypeface, mono
            )
            AssetType.CHIP -> renderChipFront(
                albedoCanvas, heightCanvas, maskCanvas, w, h, pass, isArmed,
                primary, ink, accent, badgeBg, badgeText, isBright, embossedNumber, displayTypeface, mono
            )
            AssetType.TAG -> renderTagFront(
                albedoCanvas, heightCanvas, maskCanvas, w, h, pass, isArmed,
                primary, ink, accent, badgeBg, badgeText, isBright, embossedNumber, displayTypeface, mono
            )
            AssetType.CARD -> {
                if (pass.formFactorIndex == 3) {
                    renderVerticalBadgeFront(
                        albedoCanvas, heightCanvas, maskCanvas, w, h, pass, isArmed,
                        primary, secondary, ink, accent, badgeBg, badgeText, isBright, embossedNumber, displayTypeface, mono
                    )
                } else {
                    renderStandardCardFront(
                        albedoCanvas, heightCanvas, maskCanvas, w, h, pass, isArmed,
                        primary, secondary, ink, accent, badgeBg, badgeText, isBright, embossedNumber, displayTypeface, mono, lang.frontWord
                    )
                }
            }
        }
    }

    private fun renderStandardCardFront(
        albedoCanvas: Canvas,
        heightCanvas: Canvas,
        maskCanvas: Canvas,
        w: Float,
        h: Float,
        pass: WalletPass,
        isArmed: Boolean,
        primary: Int,
        secondary: Int,
        ink: Int,
        accent: Int,
        badgeBg: Int,
        badgeText: Int,
        isBright: Boolean,
        embossedNumber: String,
        displayTf: Typeface,
        mono: Typeface,
        frontWord: String
    ) {
        val padX = w * 0.060f
        val issuerText = pass.issuer.uppercase().take(26)

        // Flat Custom, Preset, or 100K-DB Vector Symbol — flush on base card surface at true corner position!
        val drawnLogoRect = drawFlatCardSymbol(
            albedoCanvas = albedoCanvas,
            w = w,
            h = h,
            pass = pass,
            secondary = secondary,
            ink = ink,
            accent = accent,
            displayTf = displayTf
        )

        // Only add a gentle translucent contrast band if secondary color actually collides with ink luminance on vertical/tri splits
        val lowContrastSplit = kotlin.math.abs(wcagLuminance(secondary) - wcagLuminance(ink)) < 0.30f
        if (lowContrastSplit && (pass.colorLayout == CardColorLayout.TRI_STRIPE || pass.colorLayout == CardColorLayout.VERTICAL_SPLIT)) {
            val scrim = RectF(padX - 10f, h * 0.56f, w - padX + 10f, h * 0.935f)
            albedoCanvas.drawRoundRect(scrim, 16f, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(primary, 178)
            })
        }

        // Top Issuer header: shifts cleanly to the right of any Top-Left logo so it NEVER overlaps the emblem or swoosh!
        val hasTopLeftLogo = (drawnLogoRect != null && drawnLogoRect.centerX() < w * 0.36f && drawnLogoRect.centerY() < h * 0.36f) ||
            (pass.dbIssuerPlacement == "NEXT_TO_TOP_LEFT_LOGO" && drawnLogoRect != null)
        val issuerLeft = if (hasTopLeftLogo) {
            (drawnLogoRect.right + 16f).coerceIn(w * 0.22f, w * 0.38f)
        } else {
            padX
        }
        val hasTopRightSwoosh = pass.dbRibbonStyle == "TOP_RIGHT_DUAL_SWOOSH"
        val issuerRightLimit = when {
            isArmed -> w - 224f
            hasTopRightSwoosh -> w * 0.56f
            else -> w * 0.72f
        }
        if (issuerText.isNotBlank()) {
            val badgeMaxTextW = (issuerRightLimit - issuerLeft - 40f).coerceAtLeast(w * 0.28f)
            val badgeTextPaint = fitPaintToWidth(
                makeFontPaint(displayTf, pass.fontStyle, h * 0.040f, badgeText),
                issuerText,
                badgeMaxTextW,
                minScale = 0.56f
            )
            val badgeTextW = badgeTextPaint.measureText(issuerText)
            val badgeRect = RectF(
                issuerLeft,
                h * 0.074f,
                (issuerLeft + badgeTextW + 38f).coerceAtMost(issuerRightLimit),
                h * 0.166f
            )
            albedoCanvas.drawRoundRect(badgeRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = badgeBg })
            heightCanvas.drawRoundRect(badgeRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(174, 174, 174) })
            albedoCanvas.drawText(issuerText, badgeRect.left + 19f, badgeRect.bottom - h * 0.030f, badgeTextPaint)
        }

        // Top-right Armed NFC badge or subtle NFC wave emblem (only when NFC is actually enabled)
        if (isArmed) {
            val liveRect = RectF(w - 208f, h * 0.074f, w - padX, h * 0.166f)
            albedoCanvas.drawRoundRect(liveRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 59, 0) })
            heightCanvas.drawRoundRect(liveRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(196, 196, 196) })
            albedoCanvas.drawText("NFC LIVE", liveRect.left + 22f, liveRect.bottom - h * 0.028f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = mono
                textSize = h * 0.036f
                color = Color.WHITE
            })
        } else if (pass.isNfcEnabled) {
            drawNfcWaveEmblem(albedoCanvas, heightCanvas, w - padX - 24f, h * 0.120f, h * 0.042f, ink)
        }

        // Recessed Metallic EMV Chip Socket Surround ONLY when physical chip is present
        if (pass.hasChip) {
            val chipCx = w * 0.175f
            val chipCy = h * 0.430f
            val socket = RectF(chipCx - w * 0.088f, chipCy - h * 0.118f, chipCx + w * 0.088f, chipCy + h * 0.118f)
            albedoCanvas.drawRoundRect(socket, 18f, 18f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(ink, 42)
                style = Paint.Style.FILL
            })
            albedoCanvas.drawRoundRect(socket, 18f, 18f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(ink, 118)
                style = Paint.Style.STROKE
                strokeWidth = 3.5f
            })
            heightCanvas.drawRoundRect(socket, 18f, 18f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(74, 74, 74)
                style = Paint.Style.STROKE
                strokeWidth = 7f
            })
        }

        // Front 2D square code (QR / Data Matrix / Aztec) quiet-zone pad OR 1D linear barcode bay
        val hasFront2D = pass.barcodeType.is2DSquare && pass.barcodeValue.isNotBlank()
        val hasFrontLinear = pass.barcodeType != BarcodeType.NONE &&
            !pass.barcodeType.is2DSquare &&
            pass.barcodeValue.isNotBlank()

        if (hasFront2D) {
            val (cxFrac, cyFrac, sideFrac) = if (pass.barcodeType == BarcodeType.DATA_MATRIX) {
                Triple(0.86f, 0.48f, 0.21f)
            } else {
                Triple(0.825f, 0.46f, 0.28f)
            }
            val padSide = h * sideFrac * 1.18f
            val qCx = w * cxFrac
            val qCy = h * cyFrac
            val padRect = RectF(qCx - padSide * 0.5f, qCy - padSide * 0.5f, qCx + padSide * 0.5f, qCy + padSide * 0.5f)
            albedoCanvas.drawRoundRect(padRect, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            albedoCanvas.drawRoundRect(padRect, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(ink, 72)
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
            })
        } else if (hasFrontLinear) {
            val barRect = RectF(w * 0.56f, h * 0.27f, w - padX, h * 0.52f)
            albedoCanvas.drawRoundRect(barRect, 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            val barBmp = BarcodeEngine.generateBarcodeBitmap(pass.barcodeValue, pass.barcodeType, 420, 140)
            if (barBmp != null) {
                albedoCanvas.drawBitmap(barBmp, null, RectF(barRect.left + 12f, barRect.top + 10f, barRect.right - 12f, barRect.bottom - 10f), null)
                barBmp.recycle()
            }
        }

        // Upper-middle Front Info Block: Subtitle/Tier + Front Notes (e.g. "Emergency Road Service", "(518) 426-1000", "Plus")
        val hasRightGraphic = hasFront2D || hasFrontLinear ||
            (drawnLogoRect != null && drawnLogoRect.centerX() > w * 0.58f && drawnLogoRect.centerY() in (h * 0.22f)..(h * 0.56f))
        val midStartX = if (pass.hasChip) w * 0.295f else padX
        val midMaxW = ((if (hasRightGraphic) w * 0.68f else w - padX) - midStartX).coerceAtLeast(w * 0.30f)

        val issuerTokens = issuerText.split(Regex("[^A-Z0-9]+")).filter { it.length >= 2 }.toSet()
        val frontInfoLines = buildList {
            val seen = HashSet<String>()
            fun pushLine(s: String, isAccentTier: Boolean = false, bypassNoiseFilter: Boolean = false) {
                val clean = s.trim()
                if (clean.isBlank()) return
                val up = clean.uppercase()
                if (up == issuerText || up == pass.title.uppercase()) return
                if (!bypassNoiseFilter) {
                    if (up in issuerTokens || (up.length <= 4 && issuerText.contains(up))) return
                    if (CardOcrEngine.isLikelyGibberishText(clean)) return
                }
                if (seen.add(up)) add(clean to isAccentTier)
            }
            if (pass.customFrontText.isNotBlank()) pushLine(pass.customFrontText, false, bypassNoiseFilter = true)
            // Front notes (service lines, phone, membership length) in natural order
            pass.notes.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.take(3).forEach { ln ->
                pushLine(ln, false)
            }
            // Show PHONE field in upper-mid block if present on card front
            pass.fields.entries.firstOrNull { it.key.equals("PHONE", ignoreCase = true) }?.value?.let { phone ->
                pushLine(phone, false, bypassNoiseFilter = true)
            }
            if (pass.subtitle.isNotBlank()) pushLine(pass.subtitle, true, bypassNoiseFilter = true)
        }.take(4)

        val midStepY = if (frontInfoLines.size >= 4) h * 0.056f else h * 0.068f
        val topLeftLogoBottom = if (hasTopLeftLogo) drawnLogoRect.bottom else 0f
        val midStartY = maxOf(
            if (hasTopLeftLogo) h * 0.295f else h * 0.280f,
            topLeftLogoBottom + h * 0.044f
        ).coerceAtMost(h * 0.355f)
        frontInfoLines.forEachIndexed { idx, (rawText, isAccentTier) ->
            val ly = midStartY + idx * midStepY
            if (ly <= h * 0.545f) {
                val regionBg = regionBgColorAt(ly / h, 0.25f, pass.colorLayout, primary, secondary, accent, mirrored = false)
                val lineInk = if (isAccentTier && wcagLuminance(regionBg) > 0.45f && wcagLuminance(accent) < 0.45f) {
                    accent
                } else {
                    inkForBg(regionBg)
                }
                val lineBright = wcagLuminance(regionBg) > 0.36f
                val displayStr = rawText.uppercase().take(34)
                val baseSize = when {
                    isAccentTier -> h * 0.040f
                    idx == 0 -> h * 0.035f
                    else -> h * 0.030f
                }
                val p = fitPaintToWidth(
                    makeFontPaint(if (idx == 0 || isAccentTier) displayTf else mono, pass.fontStyle, baseSize, lineInk),
                    displayStr,
                    midMaxW,
                    minScale = 0.56f
                )
                drawRaised3DText(
                    albedoCanvas, heightCanvas, maskCanvas,
                    displayStr, midStartX, ly, p, lineInk, lineBright, primaryInk = ink
                )
            }
        }

        // Actual Card / Member Number — auto-fitted to full width so EVERY digit stays sharp and unclipped!
        if (embossedNumber.isNotBlank()) {
            val numY = h * 0.628f
            val numBg = regionBgColorAt(numY / h, 0.35f, pass.colorLayout, primary, secondary, accent, mirrored = false)
            val numInk = inkForBg(numBg)
            val numBright = wcagLuminance(numBg) > 0.36f
            val numStr = embossedNumber.trim()
            val numPaint = fitPaintToWidth(
                makeFontPaint(mono, pass.fontStyle, h * 0.056f, numInk),
                numStr,
                w - padX * 2f,
                minScale = 0.52f
            )
            drawRaised3DText(
                albedoCanvas, heightCanvas, maskCanvas,
                numStr,
                padX, numY, numPaint, numInk, numBright, primaryInk = ink
            )
        }

        // Structured Real Metadata Fields Strip (up to 3 actual card fields, e.g., MEMBER SINCE / VALID THRU)
        val shownMidUpper = frontInfoLines.map { it.first.uppercase() }.toSet()
        val displayFields = extractDisplayFields(pass, embossedNumber)
            .filterNot { (k, v) -> k.equals("PHONE", ignoreCase = true) && v.uppercase() in shownMidUpper }
            .take(3)
        if (displayFields.isNotEmpty()) {
            val cols = displayFields.size.coerceAtLeast(2)
            val colSpan = (w - padX * 2f) / cols
            val fldY = h * 0.742f
            val fldBg = regionBgColorAt(fldY / h, 0.35f, pass.colorLayout, primary, secondary, accent, mirrored = false)
            val fldInk = inkForBg(fldBg)
            val fldBright = wcagLuminance(fldBg) > 0.36f
            val lblPaint = makeFontPaint(mono, pass.fontStyle, h * 0.022f, withAlpha(fldInk, 185))
            displayFields.forEachIndexed { idx, (k, v) ->
                val fx = padX + idx * colSpan
                val valStr = v.uppercase().take(24)
                val valPaint = fitPaintToWidth(
                    makeFontPaint(mono, pass.fontStyle, h * 0.033f, fldInk),
                    valStr,
                    colSpan - 16f,
                    minScale = 0.58f
                )
                albedoCanvas.drawText(k.uppercase().take(16), fx, h * 0.698f, lblPaint)
                drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, valStr, fx, fldY, valPaint, fldInk, fldBright, primaryInk = ink)
            }
        }

        // Subtle sculpted divider hairline above bottom title bar
        val footY = h * 0.896f
        val footBg = regionBgColorAt(footY / h, 0.30f, pass.colorLayout, primary, secondary, accent, mirrored = false)
        val footInk = inkForBg(footBg)
        val footBright = wcagLuminance(footBg) > 0.36f
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(footInk, 60); strokeWidth = 2.2f }
        albedoCanvas.drawLine(padX, h * 0.795f, w - padX, h * 0.795f, divPaint)

        // Bottom-left Embossed Card Title / Holder Name (with adaptive contrast ink for dark footer bands!)
        if (pass.title.isNotBlank()) {
            val titleStr = pass.title.uppercase().take(34)
            val maxTitleW = if (pass.isNfcEnabled) w * 0.60f else (w - padX * 2f)
            val titlePaint = fitPaintToWidth(
                makeFontPaint(displayTf, pass.fontStyle, h * 0.050f, footInk),
                titleStr,
                maxTitleW,
                minScale = 0.54f
            )
            drawRaised3DText(
                albedoCanvas, heightCanvas, maskCanvas,
                titleStr,
                padX, footY, titlePaint, footInk, footBright, primaryInk = ink
            )
        }

        // Bottom-right Stamp: ONLY show NFC ATC if NFC is active, otherwise keep clean
        if (pass.isNfcEnabled) {
            val rightStamp = "NFC · ATC ${"%03d".format(pass.atc)}"
            val stampPaint = makeFontPaint(mono, pass.fontStyle, h * 0.032f, footInk).apply { textAlign = Paint.Align.RIGHT }
            drawRaised3DText(
                albedoCanvas, heightCanvas, maskCanvas,
                rightStamp,
                w - padX, footY, stampPaint, footInk, footBright, primaryInk = ink
            )
        }
    }

    private fun renderVerticalBadgeFront(
        albedoCanvas: Canvas,
        heightCanvas: Canvas,
        maskCanvas: Canvas,
        w: Float,
        h: Float,
        pass: WalletPass,
        isArmed: Boolean,
        primary: Int,
        secondary: Int,
        ink: Int,
        accent: Int,
        badgeBg: Int,
        badgeText: Int,
        isBright: Boolean,
        embossedNumber: String,
        displayTf: Typeface,
        mono: Typeface
    ) {
        val cx = w * 0.5f

        // Flat custom/preset symbol flush on the vertical badge surface
        drawFlatCardSymbol(
            albedoCanvas = albedoCanvas,
            w = w,
            h = h,
            pass = pass,
            secondary = secondary,
            ink = ink,
            accent = accent,
            displayTf = displayTf
        )

        // Recessed Lanyard Slot Collar at top center
        val slot = RectF(cx - w * 0.14f, h * 0.042f, cx + w * 0.14f, h * 0.072f)
        albedoCanvas.drawRoundRect(slot, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(18, 22, 28) })
        albedoCanvas.drawRoundRect(slot, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(ink, 150); style = Paint.Style.STROKE; strokeWidth = 4f
        })
        heightCanvas.drawRoundRect(slot, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(52, 52, 52) })

        val safeBadgeW = w * 0.76f

        // Issuer header bar
        val issuerText = pass.issuer.uppercase().take(24)
        if (issuerText.isNotBlank()) {
            val badgePaint = fitPaintToWidth(
                makeFontPaint(displayTf, pass.fontStyle, w * 0.052f, badgeText).apply { textAlign = Paint.Align.CENTER },
                issuerText,
                safeBadgeW,
                minScale = 0.58f
            )
            val badgeRect = RectF(w * 0.10f, h * 0.102f, w * 0.90f, h * 0.172f)
            albedoCanvas.drawRoundRect(badgeRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = badgeBg })
            heightCanvas.drawRoundRect(badgeRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(174, 174, 174) })
            albedoCanvas.drawText(issuerText, cx, badgeRect.bottom - h * 0.022f, badgePaint)
        }

        // Optional NFC Contactless Wave Badge below header
        if (pass.isNfcEnabled) {
            drawNfcWaveEmblem(albedoCanvas, heightCanvas, w * 0.84f, h * 0.225f, w * 0.048f, ink)
        }

        // Subtle lower credential plate for crystal-clear reading
        val plate = RectF(w * 0.08f, h * 0.545f, w * 0.92f, h * 0.935f)
        albedoCanvas.drawRoundRect(plate, 18f, 18f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(primary, 136) })
        albedoCanvas.drawRoundRect(plate, 18f, 18f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(ink, 58); style = Paint.Style.STROKE; strokeWidth = 2.5f
        })

        // Embossed Title
        if (pass.title.isNotBlank()) {
            val titleStr = pass.title.uppercase().take(26)
            val titlePaint = fitPaintToWidth(
                makeFontPaint(displayTf, pass.fontStyle, w * 0.068f, ink).apply { textAlign = Paint.Align.CENTER },
                titleStr,
                safeBadgeW,
                minScale = 0.54f
            )
            drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, titleStr, cx, h * 0.618f, titlePaint, ink, isBright)
        }

        // Custom text or subtitle
        val subLine = pass.customFrontText.ifBlank { pass.subtitle }.uppercase().take(28)
        if (subLine.isNotBlank()) {
            val subPaint = fitPaintToWidth(
                makeFontPaint(mono, pass.fontStyle, w * 0.042f, ink).apply { textAlign = Paint.Align.CENTER },
                subLine,
                safeBadgeW,
                minScale = 0.58f
            )
            drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, subLine, cx, h * 0.684f, subPaint, ink, isBright)
        }

        // First structured field
        val firstField = extractDisplayFields(pass, embossedNumber).firstOrNull()
        if (firstField != null) {
            val fldStr = "${firstField.first}: ${firstField.second}".uppercase().take(28)
            val fldPaint = fitPaintToWidth(
                makeFontPaint(mono, pass.fontStyle, w * 0.036f, withAlpha(ink, 215)).apply { textAlign = Paint.Align.CENTER },
                fldStr,
                safeBadgeW,
                minScale = 0.58f
            )
            drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, fldStr, cx, h * 0.748f, fldPaint, ink, isBright)
        }

        // Actual Embossed ID Number (full unclipped number!)
        if (embossedNumber.isNotBlank()) {
            val numStr = embossedNumber.trim()
            val numPaint = fitPaintToWidth(
                makeFontPaint(mono, pass.fontStyle, w * 0.050f, ink).apply { textAlign = Paint.Align.CENTER },
                numStr,
                safeBadgeW,
                minScale = 0.50f
            )
            drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, numStr, cx, h * 0.828f, numPaint, ink, isBright)
        }

        if (isArmed) {
            val footPaint = makeFontPaint(mono, pass.fontStyle, w * 0.038f, ink).apply { textAlign = Paint.Align.CENTER }
            drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, "NFC LIVE", cx, h * 0.902f, footPaint, ink, isBright)
        }
    }

    private fun renderChipFront(
        albedoCanvas: Canvas,
        heightCanvas: Canvas,
        maskCanvas: Canvas,
        w: Float,
        h: Float,
        pass: WalletPass,
        isArmed: Boolean,
        primary: Int,
        ink: Int,
        accent: Int,
        badgeBg: Int,
        badgeText: Int,
        isBright: Boolean,
        embossedNumber: String,
        displayTf: Typeface,
        mono: Typeface
    ) {
        val cx = w * 0.5f
        val minD = minOf(w, h)

        // Precision silicon ceramic PCB bus traces radiating subtly from central die zone
        val tracePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(ink, 42)
            style = Paint.Style.STROKE
            strokeWidth = 3.2f
            strokeCap = Paint.Cap.ROUND
        }
        val traceH = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(154, 154, 154)
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        val dieBox = RectF(w * 0.25f, h * 0.23f, w * 0.75f, h * 0.56f)
        albedoCanvas.drawRoundRect(dieBox, 16f, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(ink, 26); style = Paint.Style.FILL
        })
        albedoCanvas.drawRoundRect(dieBox, 16f, 16f, Paint(tracePaint).apply { color = withAlpha(ink, 82); strokeWidth = 3.5f })
        heightCanvas.drawRoundRect(dieBox, 16f, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(164, 164, 164); style = Paint.Style.STROKE; strokeWidth = 6f
        })
        for (i in 0 until 4) {
            val ty = dieBox.top + dieBox.height() * (0.20f + i * 0.20f)
            albedoCanvas.drawLine(w * 0.08f, ty, dieBox.left, ty, tracePaint)
            albedoCanvas.drawLine(dieBox.right, ty, w * 0.92f, ty, tracePaint)
            heightCanvas.drawLine(w * 0.08f, ty, dieBox.left, ty, traceH)
            heightCanvas.drawLine(dieBox.right, ty, w * 0.92f, ty, traceH)
        }

        // Recessed Pin-1 silicon orientation dot marker in top-left corner
        albedoCanvas.drawCircle(w * 0.135f, h * 0.140f, minD * 0.028f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })
        heightCanvas.drawCircle(w * 0.135f, h * 0.140f, minD * 0.030f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(66, 66, 66) })

        // Top Algorithm / NFC status pill
        val algoText = (pass.keyAlgorithm.ifBlank { pass.language.keyWord }).uppercase().take(13)
        val pillRight = if (pass.isNfcEnabled) w * 0.78f else w * 0.89f
        val pillRect = RectF(w * 0.22f, h * 0.095f, pillRight, h * 0.185f)
        albedoCanvas.drawRoundRect(pillRect, 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = badgeBg })
        heightCanvas.drawRoundRect(pillRect, 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(170, 170, 170) })
        val pillPaint = makeFontPaint(mono, pass.fontStyle, minD * 0.044f, badgeText).apply { textAlign = Paint.Align.CENTER }
        albedoCanvas.drawText(if (isArmed) "NFC LIVE" else algoText, pillRect.centerX(), pillRect.bottom - h * 0.026f, pillPaint)

        if (pass.isNfcEnabled) {
            drawNfcWaveEmblem(albedoCanvas, heightCanvas, w * 0.86f, h * 0.140f, minD * 0.042f, ink)
        }

        val hasFrontQr = pass.barcodeType.is2DSquare && pass.barcodeValue.isNotBlank()
        if (hasFrontQr) {
            val qrPadSide = minD * 0.34f
            val qrCy = h * 0.44f
            val qrPad = RectF(cx - qrPadSide * 0.5f, qrCy - qrPadSide * 0.5f, cx + qrPadSide * 0.5f, qrCy + qrPadSide * 0.5f)
            albedoCanvas.drawRoundRect(qrPad, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            albedoCanvas.drawRoundRect(qrPad, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(ink, 82); style = Paint.Style.STROKE; strokeWidth = 2.5f
            })
        }

        // Lower info panel with soft contrast plate
        val infoPlate = RectF(w * 0.09f, h * 0.605f, w * 0.91f, h * 0.920f)
        albedoCanvas.drawRoundRect(infoPlate, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(primary, 152) })

        val safeChipW = w * 0.76f
        // Physically raised 3D chip title + saved value (only chunk-by-4 for hex hashes!)
        val titleStr = pass.title.uppercase().take(18)
        val titlePaint = fitPaintToWidth(
            makeFontPaint(displayTf, pass.fontStyle, minD * 0.068f, ink).apply { textAlign = Paint.Align.CENTER },
            titleStr,
            safeChipW,
            minScale = 0.56f
        )
        drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, titleStr, cx, h * 0.680f, titlePaint, ink, isBright)

        val valueLine = if (pass.keyHashHex.isNotBlank()) {
            pass.keyHashHex.uppercase().take(16).chunked(4).joinToString(" ")
        } else {
            pass.virtualTokenId.ifBlank { embossedNumber }.trim().take(22)
        }
        if (valueLine.isNotBlank()) {
            val numPaint = fitPaintToWidth(
                makeFontPaint(mono, pass.fontStyle, minD * 0.048f, ink).apply { textAlign = Paint.Align.CENTER },
                valueLine,
                safeChipW,
                minScale = 0.54f
            )
            drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, valueLine, cx, h * 0.785f, numPaint, ink, isBright)
        }

        val footText = pass.customFrontText.ifBlank {
            pass.subtitle.ifBlank { pass.issuer }
        }.uppercase().take(20)
        val footPaint = fitPaintToWidth(
            makeFontPaint(mono, pass.fontStyle, minD * 0.038f, ink).apply { textAlign = Paint.Align.CENTER },
            footText,
            safeChipW,
            minScale = 0.58f
        )
        drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, footText, cx, h * 0.878f, footPaint, ink, isBright)
    }

    private fun renderTagFront(
        albedoCanvas: Canvas,
        heightCanvas: Canvas,
        maskCanvas: Canvas,
        w: Float,
        h: Float,
        pass: WalletPass,
        isArmed: Boolean,
        primary: Int,
        ink: Int,
        accent: Int,
        badgeBg: Int,
        badgeText: Int,
        isBright: Boolean,
        embossedNumber: String,
        displayTf: Typeface,
        mono: Typeface
    ) {
        val cx = w * 0.5f

        // Sculpted grommet reinforce collar at top-center leading into the 3D metal eyelet
        val collar = RectF(cx - w * 0.14f, h * 0.042f, cx + w * 0.14f, h * 0.105f)
        albedoCanvas.drawRoundRect(collar, 20f, 20f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(ink, 52); style = Paint.Style.FILL
        })
        heightCanvas.drawRoundRect(collar, 20f, 20f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(186, 186, 186); style = Paint.Style.STROKE; strokeWidth = 6f
        })

        // Recessed inner inlay perimeter channel
        val inlay = RectF(w * 0.095f, h * 0.128f, w * 0.905f, h * 0.920f)
        albedoCanvas.drawRoundRect(inlay, 26f, 26f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(ink, 62); style = Paint.Style.STROKE; strokeWidth = 3.5f
        })
        heightCanvas.drawRoundRect(inlay, 26f, 26f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(92, 92, 92); style = Paint.Style.STROKE; strokeWidth = 6f
        })

        val topBadge = (if (isArmed) "NFC LIVE" else pass.keyAlgorithm.ifBlank { pass.issuer }).uppercase().take(14)
        val pillRect = RectF(w * 0.15f, h * 0.155f, w * 0.85f, h * 0.232f)
        albedoCanvas.drawRoundRect(pillRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = badgeBg })
        heightCanvas.drawRoundRect(pillRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(174, 174, 174) })
        val pillPaint = makeFontPaint(mono, pass.fontStyle, w * 0.056f, badgeText).apply { textAlign = Paint.Align.CENTER }
        albedoCanvas.drawText(topBadge, cx, pillRect.bottom - h * 0.022f, pillPaint)

        if (pass.isNfcEnabled) {
            drawNfcWaveEmblem(albedoCanvas, heightCanvas, w * 0.82f, h * 0.285f, w * 0.055f, ink)
        }

        val hasFrontQr = pass.barcodeType.is2DSquare && pass.barcodeValue.isNotBlank()
        if (hasFrontQr) {
            val qrPadSide = minOf(w, h) * 0.68f
            val qrCy = h * 0.46f
            val qrPad = RectF(cx - qrPadSide * 0.5f, qrCy - qrPadSide * 0.5f, cx + qrPadSide * 0.5f, qrCy + qrPadSide * 0.5f)
            albedoCanvas.drawRoundRect(qrPad, 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            albedoCanvas.drawRoundRect(qrPad, 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(ink, 82); style = Paint.Style.STROKE; strokeWidth = 2.5f
            })
        }

        // Soft contrast backplate behind lower raised text
        val textPlate = RectF(w * 0.12f, h * 0.625f, w * 0.88f, h * 0.900f)
        albedoCanvas.drawRoundRect(textPlate, 18f, 18f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(primary, 146) })

        val safeTagW = w * 0.70f
        val titleStr = pass.title.uppercase().take(16)
        val titlePaint = fitPaintToWidth(
            makeFontPaint(displayTf, pass.fontStyle, w * 0.078f, ink).apply { textAlign = Paint.Align.CENTER },
            titleStr,
            safeTagW,
            minScale = 0.56f
        )
        drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, titleStr, cx, h * 0.690f, titlePaint, ink, isBright)

        val code = if (pass.keyHashHex.isNotBlank()) {
            pass.keyHashHex.uppercase().take(12).chunked(4).joinToString(" ")
        } else {
            pass.virtualTokenId.ifBlank { embossedNumber }.trim().take(20)
        }
        if (code.isNotBlank()) {
            val numPaint = fitPaintToWidth(
                makeFontPaint(mono, pass.fontStyle, w * 0.056f, ink).apply { textAlign = Paint.Align.CENTER },
                code,
                safeTagW,
                minScale = 0.54f
            )
            drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, code, cx, h * 0.772f, numPaint, ink, isBright)
        }

        val subLine = pass.customFrontText.ifBlank { pass.subtitle.ifBlank { pass.issuer } }.uppercase().take(18)
        val botPaint = fitPaintToWidth(
            makeFontPaint(mono, pass.fontStyle, w * 0.044f, ink).apply { textAlign = Paint.Align.CENTER },
            subLine,
            safeTagW,
            minScale = 0.58f
        )
        drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, subLine, cx, h * 0.840f, botPaint, ink, isBright)

        val footTag = if (pass.isNfcEnabled) "NFC · ATC ${"%03d".format(pass.atc)}" else pass.keyAlgorithm.ifBlank { pass.language.keyWord }.uppercase()
        val fPaint = makeFontPaint(mono, pass.fontStyle, w * 0.038f, withAlpha(ink, 210)).apply { textAlign = Paint.Align.CENTER }
        albedoCanvas.drawText(footTag.take(16), cx, h * 0.886f, fPaint)
    }

    private fun renderCoinFront(
        albedoCanvas: Canvas,
        heightCanvas: Canvas,
        maskCanvas: Canvas,
        w: Float,
        h: Float,
        pass: WalletPass,
        isArmed: Boolean,
        primary: Int,
        ink: Int,
        accent: Int,
        badgeBg: Int,
        badgeText: Int,
        isBright: Boolean,
        embossedNumber: String,
        displayTf: Typeface,
        mono: Typeface
    ) {
        val cx = w * 0.5f
        val cy = h * 0.5f
        val r = minOf(w, h) * 0.44f

        // Numismatic double rim + precision 72-bead sovereign pearl ring (albedo + 1024 normal map!)
        drawCoinMintRings(albedoCanvas, heightCanvas, cx, cy, r, ink, accent)

        // Top legend
        val header = (if (isArmed) "NFC LIVE" else pass.issuer.ifBlank { pass.language.keyWord }).uppercase().take(13)
        val topPaint = makeFontPaint(mono, pass.fontStyle, w * 0.048f, ink).apply { textAlign = Paint.Align.CENTER }
        drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, header, cx, h * 0.232f, topPaint, ink, isBright)

        if (pass.isNfcEnabled) {
            drawNfcWaveEmblem(albedoCanvas, heightCanvas, cx, h * 0.148f, w * 0.032f, ink)
        }

        // Center medallion pedestal ring OR crisp pure-white quiet-zone pad behind 3D QR
        val hasFrontQr = pass.barcodeType.is2DSquare && pass.barcodeValue.isNotBlank()
        if (hasFrontQr) {
            val qrPadSide = minOf(w, h) * 0.34f
            val qrCy = h * 0.455f
            val qrPad = RectF(cx - qrPadSide * 0.5f, qrCy - qrPadSide * 0.5f, cx + qrPadSide * 0.5f, qrCy + qrPadSide * 0.5f)
            albedoCanvas.drawRoundRect(qrPad, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            albedoCanvas.drawRoundRect(qrPad, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(ink, 82); style = Paint.Style.STROKE; strokeWidth = 2.5f
            })
        } else {
            albedoCanvas.drawCircle(cx, h * 0.445f, r * 0.42f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(ink, 24); style = Paint.Style.FILL
            })
            heightCanvas.drawCircle(cx, h * 0.445f, r * 0.42f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(156, 156, 156); style = Paint.Style.STROKE; strokeWidth = 5f
            })
        }

        val safeCoinW = w * 0.58f
        val titleStr = pass.title.uppercase().take(16)
        val titlePaint = fitPaintToWidth(
            makeFontPaint(displayTf, pass.fontStyle, w * 0.064f, ink).apply { textAlign = Paint.Align.CENTER },
            titleStr,
            safeCoinW,
            minScale = 0.56f
        )
        drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, titleStr, cx, h * 0.678f, titlePaint, ink, isBright)

        val digest = if (pass.keyHashHex.isNotBlank()) {
            pass.keyHashHex.uppercase().take(12).chunked(4).joinToString(" ")
        } else {
            pass.virtualTokenId.ifBlank { embossedNumber }.trim().take(18)
        }
        if (digest.isNotBlank()) {
            val numPaint = fitPaintToWidth(
                makeFontPaint(mono, pass.fontStyle, w * 0.044f, ink).apply { textAlign = Paint.Align.CENTER },
                digest,
                safeCoinW,
                minScale = 0.56f
            )
            drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, digest, cx, h * 0.754f, numPaint, ink, isBright)
        }

        val foot = pass.customFrontText.ifBlank { pass.keyAlgorithm.ifBlank { pass.language.verifiedWord } }.uppercase().take(12)
        val footPaint = fitPaintToWidth(
            makeFontPaint(mono, pass.fontStyle, w * 0.038f, badgeText).apply { textAlign = Paint.Align.CENTER },
            foot,
            w * 0.38f,
            minScale = 0.60f
        )
        val pill = RectF(cx - w * 0.22f, h * 0.794f, cx + w * 0.22f, h * 0.866f)
        albedoCanvas.drawRoundRect(pill, 16f, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = badgeBg })
        heightCanvas.drawRoundRect(pill, 16f, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(174, 174, 174) })
        albedoCanvas.drawText(foot, cx, pill.bottom - h * 0.020f, footPaint)
    }

    private fun renderBackFace(
        albedoCanvas: Canvas,
        heightCanvas: Canvas,
        maskCanvas: Canvas,
        w: Float,
        h: Float,
        pass: WalletPass,
        borderStyle: BorderStyle,
        primary: Int,
        secondary: Int,
        accent: Int,
        ink: Int,
        badgeBg: Int,
        badgeText: Int,
        seamInk: Int,
        isBright: Boolean,
        embossedNumber: String,
        fonts: FontBundle
    ) {
        heightCanvas.drawColor(Color.rgb(128, 128, 128))
        drawThreeColorLayout(albedoCanvas, heightCanvas, w, h, pass.colorLayout, primary, secondary, accent, seamInk, mirrored = true)
        drawPatternMotif(albedoCanvas, heightCanvas, w, h, pass.patternMotif, ink, accent)
        drawBorderFraming(albedoCanvas, heightCanvas, w, h, borderStyle, pass.assetType, ink)

        val mono = fonts.resolveSecondary(pass.fontStyle)
        val displayTf = fonts.resolve(pass.fontStyle)
        val lang = pass.language
        val hasBackQr = pass.backBarcodeType.is2DSquare && pass.backBarcodeValue.isNotBlank()

        if (pass.assetType != AssetType.CARD || pass.formFactorIndex == 3) {
            renderCompactAssetBack(
                albedoCanvas, heightCanvas, maskCanvas, w, h, pass,
                primary, ink, accent, badgeBg, badgeText, isBright,
                embossedNumber, hasBackQr, displayTf, mono, lang.backWord
            )
            return
        }

        // --- STANDARD LANDSCAPE CARD BACK ---
        val padX = w * 0.060f

        // Subtle etched NFC RF induction antenna coil on back when NFC is enabled!
        if (pass.isNfcEnabled) {
            drawNfcAntennaCoil(albedoCanvas, heightCanvas, w, h, ink)
        }

        // Brushed Security Signature Strip directly beneath the 3D magnetic stripe (when hasMagstripe == true)
        val contentTopY: Float
        if (pass.hasMagstripe) {
            val sigTop = h * 0.342f
            val sigBot = h * 0.448f
            val sigRect = RectF(padX, sigTop, w - padX, sigBot)
            albedoCanvas.drawRoundRect(sigRect, 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(236, 238, 242) })
            val secLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(38, 90, 108, 136); strokeWidth = 2f }
            var sx = sigRect.left + 12f
            while (sx < sigRect.right - 24f) {
                albedoCanvas.drawLine(sx, sigRect.bottom, sx + 22f, sigRect.top, secLine)
                sx += 18f
            }
            albedoCanvas.drawText("AUTHORIZED SIGNATURE", sigRect.left + 14f, sigRect.bottom - 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = mono
                textSize = h * 0.023f
                color = Color.argb(120, 30, 38, 52)
            })
            albedoCanvas.drawRoundRect(sigRect, 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(seamInk, 110); style = Paint.Style.STROKE; strokeWidth = 3f
            })
            heightCanvas.drawRoundRect(sigRect, 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(104, 104, 104); style = Paint.Style.STROKE; strokeWidth = 5f
            })
            contentTopY = h * 0.482f
        } else {
            contentTopY = h * 0.118f
        }

        // Content safe right boundary (Back 3D 2D Code occupies u = 0.62..0.96 when hasBackQr)
        val safeRightX = if (hasBackQr) w * 0.58f else w - padX

        // Crisp pure-white quiet-zone backing pad behind back 3D QR / Data Matrix / Aztec
        if (hasBackQr) {
            val padSide = h * 0.30f * 1.16f
            val qCx = w * 0.80f
            val qCy = h * 0.58f
            val padRect = RectF(qCx - padSide * 0.5f, qCy - padSide * 0.5f, qCx + padSide * 0.5f, qCy + padSide * 0.5f)
            albedoCanvas.drawRoundRect(padRect, 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            albedoCanvas.drawRoundRect(padRect, 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(seamInk, 90); style = Paint.Style.STROKE; strokeWidth = 2.8f
            })
        }

        // Soft contrast plate only when secondary color collides with ink luminance
        val lowContrastBack = kotlin.math.abs(wcagLuminance(secondary) - wcagLuminance(ink)) < 0.30f
        if (lowContrastBack && (pass.colorLayout == CardColorLayout.TRI_STRIPE || pass.colorLayout == CardColorLayout.VERTICAL_SPLIT)) {
            val backPlate = RectF(padX - 10f, contentTopY - 10f, safeRightX + 8f, h * 0.72f)
            albedoCanvas.drawRoundRect(backPlate, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(primary, 174) })
        }

        var cursorY = contentTopY

        val safeContentW = (safeRightX - padX).coerceAtLeast(w * 0.32f)

        // Back Issuer Pill (auto-fitted cleanly)
        val issuerBack = pass.issuer.uppercase().take(28)
        if (issuerBack.isNotBlank()) {
            val pillPaint = fitPaintToWidth(
                makeFontPaint(mono, pass.fontStyle, h * 0.028f, badgeText),
                issuerBack,
                safeContentW - 30f,
                minScale = 0.58f
            )
            val pw = pillPaint.measureText(issuerBack)
            val pillRect = RectF(padX, cursorY, (padX + pw + 32f).coerceAtMost(safeRightX), cursorY + h * 0.056f)
            albedoCanvas.drawRoundRect(pillRect, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = badgeBg })
            heightCanvas.drawRoundRect(pillRect, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(172, 172, 172) })
            albedoCanvas.drawText(issuerBack, pillRect.left + 15f, pillRect.bottom - h * 0.017f, pillPaint)
            cursorY += h * 0.096f
        } else {
            cursorY += h * 0.040f
        }

        // Back Embossed Card Number (adaptive contrast ink so it's ALWAYS readable over any color split!)
        if (embossedNumber.isNotBlank()) {
            val numBg = regionBgColorAt(cursorY / h, 0.30f, pass.colorLayout, primary, secondary, accent, mirrored = true)
            val numInk = inkForBg(numBg)
            val numBright = wcagLuminance(numBg) > 0.36f
            val numStr = embossedNumber.trim()
            val numPaint = fitPaintToWidth(
                makeFontPaint(mono, pass.fontStyle, h * 0.040f, numInk),
                numStr,
                safeContentW,
                minScale = 0.52f
            )
            drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, numStr, padX, cursorY, numPaint, numInk, numBright, primaryInk = ink)
            cursorY += h * 0.050f
        }

        // Custom Back Engraving
        if (pass.customBackText.isNotBlank()) {
            val cbBg = regionBgColorAt(cursorY / h, 0.30f, pass.colorLayout, primary, secondary, accent, mirrored = true)
            val cbInk = inkForBg(cbBg)
            val cbBright = wcagLuminance(cbBg) > 0.36f
            val cbText = pass.customBackText.uppercase().take(34)
            val cbPaint = fitPaintToWidth(
                makeFontPaint(displayTf, pass.fontStyle, h * 0.030f, cbInk),
                cbText,
                safeContentW,
                minScale = 0.60f
            )
            drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, cbText, padX, cursorY, cbPaint, cbInk, cbBright, primaryInk = ink)
            cursorY += h * 0.044f
        }

        // Structured Metadata Fields Table (compact single/double row so plenty of room remains for ALL back notes!)
        val extraFields = extractDisplayFields(pass, embossedNumber).take(if (hasBackQr) 2 else 3)
        if (extraFields.isNotEmpty() && cursorY < h * 0.66f) {
            val cols = if (hasBackQr) 1 else extraFields.size.coerceAtLeast(2)
            val colW = safeContentW / cols
            val fldBg = regionBgColorAt((cursorY + h * 0.02f) / h, 0.30f, pass.colorLayout, primary, secondary, accent, mirrored = true)
            val fldInk = inkForBg(fldBg)
            val fldBright = wcagLuminance(fldBg) > 0.36f
            val lblPaint = makeFontPaint(mono, pass.fontStyle, h * 0.019f, withAlpha(fldInk, 185))
            extraFields.forEachIndexed { idx, (k, v) ->
                val col = idx % cols
                val row = idx / cols
                val fx = padX + col * colW
                val fy = cursorY + row * (h * 0.058f)
                if (fy + h * 0.030f < h * 0.72f) {
                    val vStr = v.uppercase().take(24)
                    val valPaint = fitPaintToWidth(
                        makeFontPaint(mono, pass.fontStyle, h * 0.027f, fldInk),
                        vStr,
                        colW - 12f,
                        minScale = 0.60f
                    )
                    albedoCanvas.drawText(k.uppercase().take(14), fx, fy, lblPaint)
                    drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, vStr, fx, fy + h * 0.028f, valPaint, fldInk, fldBright, primaryInk = ink)
                }
            }
            val usedRows = (extraFields.size + cols - 1) / cols
            cursorY += usedRows * (h * 0.058f) + h * 0.014f
        }

        // ALL Real Back Notes lines — adaptive font sizing + adaptive contrast ink per row (NEVER cuts off bottom lines!)
        val hasBackLinear = pass.backBarcodeType != BarcodeType.NONE &&
            !pass.backBarcodeType.is2DSquare &&
            pass.backBarcodeValue.isNotBlank()
        val notesBottomLimit = if (hasBackLinear) h * 0.725f else h * 0.942f
        val backCopyRaw = pass.backNotes.ifBlank { pass.notes }.trim()
        val backCopy = backCopyRaw.split('\n')
            .map { it.trim() }
            .filter { ln -> ln.isNotEmpty() && !CardOcrEngine.isLikelyGibberishText(ln) }
            .joinToString("\n")
        if (backCopy.isNotBlank() && cursorY < notesBottomLimit) {
            val availH = (notesBottomLimit - cursorY).coerceAtLeast(h * 0.08f)
            val rawParagraphCount = backCopy.split('\n').count { it.isNotBlank() }
            val useCompact = rawParagraphCount >= 4 || backCopy.length > 130
            val fontSize = if (useCompact) h * 0.0215f else h * 0.025f
            val lineStep = if (useCompact) h * 0.035f else h * 0.042f
            val maxFitLines = ((availH / lineStep).toInt() + 1).coerceIn(3, 8)
            val measurePaint = makeFontPaint(mono, pass.fontStyle, fontSize, ink)
            val wrappedLines = wrapWordsToLines(backCopy.uppercase(), measurePaint, safeContentW, maxLines = maxFitLines)
            wrappedLines.forEachIndexed { i, line ->
                val ny = cursorY + i * lineStep
                if (ny <= notesBottomLimit) {
                    val rowBg = regionBgColorAt(ny / h, 0.30f, pass.colorLayout, primary, secondary, accent, mirrored = true)
                    val rowInk = inkForBg(rowBg)
                    val rowBright = wcagLuminance(rowBg) > 0.36f
                    val rowPaint = makeFontPaint(mono, pass.fontStyle, fontSize, rowInk)
                    drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, line, padX, ny, rowPaint, rowInk, rowBright, primaryInk = ink)
                }
            }
        }

        // Crisp Recessed Linear Barcode Bay at bottom
        if (hasBackLinear) {
            val stripRect = RectF(padX, h - h * 0.245f, w - padX, h - h * 0.074f)
            albedoCanvas.drawRoundRect(stripRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            albedoCanvas.drawRoundRect(stripRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = seamInk; style = Paint.Style.STROKE; strokeWidth = 5f
            })
            heightCanvas.drawRoundRect(stripRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(92, 92, 92); style = Paint.Style.STROKE; strokeWidth = 6f
            })
            val barBmp = BarcodeEngine.generateBarcodeBitmap(pass.backBarcodeValue, pass.backBarcodeType, 760, 120)
            if (barBmp != null) {
                albedoCanvas.drawBitmap(barBmp, null, RectF(stripRect.left + 26f, stripRect.top + 14f, stripRect.right - 26f, stripRect.bottom - 14f), null)
                barBmp.recycle()
            }
        }
    }

    private fun renderCompactAssetBack(
        albedoCanvas: Canvas,
        heightCanvas: Canvas,
        maskCanvas: Canvas,
        w: Float,
        h: Float,
        pass: WalletPass,
        primary: Int,
        ink: Int,
        accent: Int,
        badgeBg: Int,
        badgeText: Int,
        isBright: Boolean,
        embossedNumber: String,
        hasBackQr: Boolean,
        displayTf: Typeface,
        mono: Typeface,
        backWord: String
    ) {
        val cx = w * 0.5f
        val minD = minOf(w, h)

        if (pass.assetType == AssetType.COIN) {
            drawCoinMintRings(albedoCanvas, heightCanvas, cx, h * 0.5f, minD * 0.44f, ink, accent)
        }

        // Top Back Hallmark Pill
        val pillText = "$backWord · ${pass.keyAlgorithm.ifBlank { pass.category.shortLabel }}".uppercase().take(16)
        val pillTop = if (pass.assetType == AssetType.COIN) h * 0.175f else h * 0.120f
        val pillBot = pillTop + h * 0.075f
        val pill = RectF(w * 0.16f, pillTop, w * 0.84f, pillBot)
        albedoCanvas.drawRoundRect(pill, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = badgeBg })
        heightCanvas.drawRoundRect(pill, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(172, 172, 172) })
        albedoCanvas.drawText(
            pillText, cx, pill.bottom - h * 0.022f,
            makeFontPaint(mono, pass.fontStyle, minD * 0.044f, badgeText).apply { textAlign = Paint.Align.CENTER }
        )

        // Full cryptographic hash digest (chunked by 4) OR clean wrapped real-world text (password/phrase/QR/item)
        val hashStartY = pillBot + h * 0.088f
        val hashStepY = h * 0.072f
        val safeBackW = if (pass.assetType == AssetType.COIN) w * 0.62f else w * 0.78f
        val maxLines = if (hasBackQr) 2 else 4
        val backLines: List<String> = if (pass.keyHashHex.isNotBlank()) {
            val lineChunk = if (pass.assetType == AssetType.TAG) 12 else 16
            pass.keyHashHex.uppercase().chunked(lineChunk).take(maxLines).map { ln ->
                if (ln.length >= 8) ln.chunked(4).joinToString(" ") else ln
            }
        } else {
            val rawText = pass.backNotes.ifBlank { pass.notes.ifBlank { pass.virtualTokenId.ifBlank { embossedNumber } } }.trim()
            val measureP = makeFontPaint(mono, pass.fontStyle, minD * 0.044f, ink)
            wrapWordsToLines(rawText, measureP, safeBackW, maxLines = maxLines)
        }
        backLines.forEachIndexed { idx, ln ->
            val p = fitPaintToWidth(
                makeFontPaint(mono, pass.fontStyle, minD * 0.044f, ink).apply { textAlign = Paint.Align.CENTER },
                ln,
                safeBackW,
                minScale = 0.58f
            )
            drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, ln, cx, hashStartY + idx * hashStepY, p, ink, isBright)
        }
        val lines = backLines

        // Structured Key / Badge Metadata + Custom Back Engraving (cleanly avoids Back QR lower zone when present)
        if (!hasBackQr) {
            var yCursor = hashStartY + lines.size * hashStepY + h * 0.022f
            val firstField = extractDisplayFields(pass, embossedNumber).firstOrNull()
            if (firstField != null && yCursor < h * 0.74f) {
                val fPaint = makeFontPaint(mono, pass.fontStyle, minD * 0.036f, withAlpha(ink, 210)).apply { textAlign = Paint.Align.CENTER }
                drawRaised3DText(
                    albedoCanvas, heightCanvas, maskCanvas,
                    "${firstField.first}: ${firstField.second}".uppercase().take(18),
                    cx, yCursor, fPaint, ink, isBright
                )
                yCursor += h * 0.068f
            }

            val customBack = pass.customBackText.ifBlank { pass.backNotes.ifBlank { pass.notes } }.uppercase().take(20)
            if (customBack.isNotBlank() && yCursor < h * 0.84f) {
                val cbPaint = makeFontPaint(displayTf, pass.fontStyle, minD * 0.044f, ink).apply { textAlign = Paint.Align.CENTER }
                drawRaised3DText(albedoCanvas, heightCanvas, maskCanvas, customBack, cx, yCursor, cbPaint, ink, isBright)
            }

            // NFC / ATC footer stamp on back
            if (pass.isNfcEnabled) {
                val nfcFoot = "NFC · ATC ${"%03d".format(pass.atc)}"
                val nfPaint = makeFontPaint(mono, pass.fontStyle, minD * 0.034f, withAlpha(ink, 200)).apply { textAlign = Paint.Align.CENTER }
                albedoCanvas.drawText(nfcFoot, cx, h * 0.875f, nfPaint)
            }
        }
    }

    // ======================== FLAT SURFACE SYMBOL & HARDWARE ARTWORK HELPERS ========================

    /**
     * Renders custom photo-extracted symbols, user-selected preset emblems, OR crisp 100K-DB
     * procedural vector emblems completely FLAT / flush as part of the base card model at the
     * exact true corner coordinates (NEVER pushed toward the center!). Returns drawn bounds so
     * the Issuer header can align cleanly beside a Top-Left logo without overlapping it.
     */
    private fun drawFlatCardSymbol(
        albedoCanvas: Canvas,
        w: Float,
        h: Float,
        pass: WalletPass,
        secondary: Int,
        ink: Int,
        accent: Int,
        displayTf: Typeface
    ): RectF? {
        val glyph: DecodedSymbolGlyph? = when {
            pass.presetSymbolId.isNotBlank() -> PresetSymbolGlyphs.generate(pass.presetSymbolId)
            pass.customSymbolData.isNotBlank() -> CardSymbolExtractor.decodeGlyph(pass.customSymbolData)
            else -> null
        }

        val minSide = minOf(w, h)
        // Form-factor-aware bevel-safe insets so rounded/chamfered/pill corners NEVER clip logos or symbols!
        val (safeInsetX, safeInsetY) = when (pass.formFactorIndex) {
            2, 4, 5, 6, 8, 9 -> Pair(w * 0.082f, h * 0.105f)
            else -> Pair(w * 0.066f, h * 0.082f)
        }
        val drawSize = (minSide * pass.symbolScale.coerceIn(0.14f, 0.30f) * 1.24f).coerceIn(minSide * 0.16f, minSide * 0.29f)

        // Preserve exact corner placement while staying safely inside the 3D corner bevel!
        var cx = w * pass.symbolPosX.coerceIn(0.10f, 0.90f)
        var cy = h * pass.symbolPosY.coerceIn(0.12f, 0.88f)

        // Smart collision avoidance ONLY if directly overlapping an EMV chip or Front 2D/1D Code
        if (pass.hasChip && pass.formFactorIndex != 3 && cx < w * 0.30f && cy in (h * 0.30f)..(h * 0.58f)) {
            cx = w * 0.17f
            cy = h * 0.17f
        }
        val hasFront2D = pass.barcodeType.is2DSquare && pass.barcodeValue.isNotBlank()
        if (hasFront2D && pass.formFactorIndex != 3 && cx > w * 0.64f && cy in (h * 0.28f)..(h * 0.66f)) {
            cy = h * 0.17f
            cx = w * 0.17f
        }

        val half = drawSize * 0.5f
        val dst = RectF(
            (cx - half).coerceIn(safeInsetX, (w - safeInsetX - drawSize).coerceAtLeast(safeInsetX)),
            (cy - half).coerceIn(safeInsetY, (h - safeInsetY - drawSize).coerceAtLeast(safeInsetY)),
            (cx + half).coerceIn(safeInsetX + drawSize, w - safeInsetX),
            (cy + half).coerceIn(safeInsetY + drawSize, h - safeInsetY)
        )

        if (glyph != null && glyph.size > 0 && glyph.pixels.size >= glyph.size * glyph.size) {
            val dim = glyph.size
            val symBmp = createBitmap(dim, dim)
            val outPx = IntArray(dim * dim)
            val secColor = withAlpha(secondary, 244)
            val accColor = withAlpha(accent, 248)
            val inkColor = withAlpha(ink, 234)
            for (i in 0 until dim * dim) {
                val code = glyph.pixels[i].toInt()
                outPx[i] = if (glyph.isTriColor) {
                    when (code) {
                        1 -> secColor
                        2 -> accColor
                        3 -> inkColor
                        else -> Color.TRANSPARENT
                    }
                } else {
                    when (code) {
                        1 -> inkColor
                        2 -> accColor
                        else -> Color.TRANSPARENT
                    }
                }
            }
            symBmp.setPixels(outPx, 0, dim, 0, 0, dim, dim)
            val smoothPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            albedoCanvas.drawBitmap(symBmp, null, dst, smoothPaint)
            symBmp.recycle()
            return dst
        }

        // Crisp procedural flat vector emblem fallback guided by the 100K-Card DB when photo crop was absent!
        if (pass.dbSymbolStyle.isNotBlank()) {
            drawDbVectorSymbol(
                canvas = albedoCanvas,
                dst = dst,
                symbolStyle = pass.dbSymbolStyle,
                brandLabel = pass.dbMatchedBrand.substringBefore(" ").ifBlank { pass.issuer.substringBefore(" ") },
                secondary = secondary,
                accent = accent,
                ink = ink,
                displayTf = displayTf
            )
            return dst
        }
        return null
    }

    /**
     * Renders sleek flat vector ribbons/accents guided by the 100,000-Card Design Database.
     */
    private fun drawDbRibbonGraphic(
        albedo: Canvas,
        height: Canvas,
        w: Float,
        h: Float,
        ribbonStyle: String,
        secondary: Int,
        accent: Int
    ) {
        val secPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = secondary; style = Paint.Style.FILL }
        val accPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; style = Paint.Style.FILL }
        val seamH = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(142, 142, 142); style = Paint.Style.STROKE; strokeWidth = 4f }

        when (ribbonStyle) {
            "TOP_RIGHT_DUAL_SWOOSH" -> {
                // Smooth tapered dual-color swoosh strictly right of issuer (x >= 0.59), below rounded corner arc (y >= 0.12), and above 2D code pad (y <= 0.29)!
                val blueSwoosh = Path().apply {
                    moveTo(w * 0.59f, h * 0.215f)
                    cubicTo(w * 0.73f, h * 0.205f, w * 0.87f, h * 0.155f, w, h * 0.120f)
                    lineTo(w, h * 0.205f)
                    cubicTo(w * 0.87f, h * 0.235f, w * 0.73f, h * 0.250f, w * 0.59f, h * 0.215f)
                    close()
                }
                val redSwoosh = Path().apply {
                    moveTo(w * 0.65f, h * 0.260f)
                    cubicTo(w * 0.78f, h * 0.250f, w * 0.90f, h * 0.215f, w, h * 0.205f)
                    lineTo(w, h * 0.272f)
                    cubicTo(w * 0.89f, h * 0.285f, w * 0.76f, h * 0.288f, w * 0.65f, h * 0.260f)
                    close()
                }
                albedo.drawPath(blueSwoosh, secPaint)
                albedo.drawPath(redSwoosh, accPaint)
                height.drawPath(blueSwoosh, seamH)
            }
            "TOP_HEADER_BAR" -> {
                albedo.drawRect(0f, 0f, w, h * 0.056f, secPaint)
                albedo.drawRect(0f, h * 0.056f, w, h * 0.072f, accPaint)
            }
            "BOTTOM_ACCENT_BAR" -> {
                albedo.drawRect(0f, h * 0.935f, w, h, accPaint)
            }
            "LEFT_STRIPE" -> {
                albedo.drawRect(0f, 0f, w * 0.032f, h, secPaint)
                albedo.drawRect(w * 0.032f, 0f, w * 0.044f, h, accPaint)
            }
            "DIAGONAL_CORNER" -> {
                val p = Path().apply {
                    moveTo(w * 0.76f, 0f); lineTo(w, 0f); lineTo(w, h * 0.24f); close()
                }
                albedo.drawPath(p, accPaint)
            }
            else -> Unit
        }
    }

    /**
     * Renders crisp flat vector corner emblems for all 12 symbol archetypes in the 100K-Card DB,
     * inset cleanly inside [dst] so strokes and rotated ovals NEVER clip!
     */
    private fun drawDbVectorSymbol(
        canvas: Canvas,
        dst: RectF,
        symbolStyle: String,
        brandLabel: String,
        secondary: Int,
        accent: Int,
        ink: Int,
        displayTf: Typeface
    ) {
        val sw = (dst.width() * 0.062f).coerceIn(3f, 7.5f)
        val innerPad = sw + 5f
        val safeDst = RectF(
            dst.left + innerPad,
            dst.top + innerPad,
            dst.right - innerPad,
            dst.bottom - innerPad
        )
        val cx = safeDst.centerX()
        val cy = safeDst.centerY()
        val rx = safeDst.width() * 0.44f
        val ry = safeDst.height() * 0.32f
        val secStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondary; style = Paint.Style.STROKE; strokeWidth = sw
        }
        val accFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; style = Paint.Style.FILL }
        val secFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = secondary; style = Paint.Style.FILL }

        when (symbolStyle) {
            "OVAL_ORBIT" -> {
                val oval = RectF(cx - rx, cy - ry, cx + rx, cy + ry)
                canvas.save()
                canvas.rotate(-10f, cx, cy)
                canvas.drawOval(oval, secStroke)
                val inner = RectF(cx - rx * 0.80f, cy - ry * 0.72f, cx + rx * 0.80f, cy + ry * 0.72f)
                canvas.drawOval(inner, Paint(accFill).apply { alpha = 28 })
                canvas.restore()
                val shortMark = brandLabel.uppercase().take(4).ifBlank { "ID" }
                val tp = fitPaintToWidth(
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = displayTf
                        textSize = safeDst.height() * 0.34f
                        color = accent
                        textAlign = Paint.Align.CENTER
                    },
                    shortMark,
                    safeDst.width() * 0.72f,
                    minScale = 0.55f
                )
                canvas.drawText(shortMark, cx, cy + tp.textSize * 0.36f, tp)
            }
            "DUAL_CIRCLE" -> {
                val r = minOf(safeDst.width(), safeDst.height()) * 0.30f
                canvas.drawCircle(cx - r * 0.55f, cy, r, accFill)
                canvas.drawCircle(cx + r * 0.55f, cy, r, Paint(secFill).apply { alpha = 215 })
            }
            "SHIELD_CREST" -> {
                val p = Path().apply {
                    moveTo(cx, safeDst.top + safeDst.height() * 0.04f)
                    lineTo(safeDst.right - safeDst.width() * 0.12f, safeDst.top + safeDst.height() * 0.22f)
                    lineTo(safeDst.right - safeDst.width() * 0.16f, cy + safeDst.height() * 0.18f)
                    lineTo(cx, safeDst.bottom - safeDst.height() * 0.04f)
                    lineTo(safeDst.left + safeDst.width() * 0.16f, cy + safeDst.height() * 0.18f)
                    lineTo(safeDst.left + safeDst.width() * 0.12f, safeDst.top + safeDst.height() * 0.22f)
                    close()
                }
                canvas.drawPath(p, secFill)
                canvas.drawPath(p, Paint(secStroke).apply { color = accent; strokeWidth = 4f })
            }
            "CROSS_MED" -> {
                val arm = minOf(safeDst.width(), safeDst.height()) * 0.16f
                val len = minOf(safeDst.width(), safeDst.height()) * 0.44f
                canvas.drawRoundRect(RectF(cx - arm, cy - len, cx + arm, cy + len), 6f, 6f, accFill)
                canvas.drawRoundRect(RectF(cx - len, cy - arm, cx + len, cy + arm), 6f, 6f, accFill)
            }
            "HEX_TECH" -> {
                val r = minOf(safeDst.width(), safeDst.height()) * 0.44f
                val p = Path()
                for (i in 0 until 6) {
                    val a = Math.toRadians(60.0 * i - 30.0)
                    val px = cx + r * cos(a).toFloat()
                    val py = cy + r * sin(a).toFloat()
                    if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
                }
                p.close()
                canvas.drawPath(p, secStroke)
                canvas.drawCircle(cx, cy, r * 0.34f, accFill)
            }
            "SWOOSH_ARC", "WING_RIBBON" -> {
                val arc = RectF(safeDst.left, safeDst.top + safeDst.height() * 0.14f, safeDst.right, safeDst.bottom - safeDst.height() * 0.10f)
                canvas.drawArc(arc, 195f, 155f, false, secStroke)
                canvas.drawArc(arc, 205f, 130f, false, Paint(secStroke).apply { color = accent; strokeWidth = secStroke.strokeWidth * 0.65f })
            }
            "STAR_BURST", "CROWN_BADGE" -> {
                val rOut = minOf(safeDst.width(), safeDst.height()) * 0.45f
                val rIn = rOut * 0.44f
                val p = Path()
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) rOut else rIn
                    val a = Math.toRadians(36.0 * i - 90.0)
                    val px = cx + r * cos(a).toFloat()
                    val py = cy + r * sin(a).toFloat()
                    if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
                }
                p.close()
                canvas.drawPath(p, accFill)
            }
            else -> {
                val shortMark = brandLabel.uppercase().take(4).ifBlank { "ID" }
                canvas.drawRoundRect(
                    RectF(safeDst.left, cy - ry * 0.90f, safeDst.right, cy + ry * 0.90f),
                    12f, 12f, secFill
                )
                val tp = fitPaintToWidth(
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = displayTf
                        textSize = safeDst.height() * 0.34f
                        color = inkForBg(secondary)
                        textAlign = Paint.Align.CENTER
                    },
                    shortMark,
                    safeDst.width() * 0.78f,
                    minScale = 0.55f
                )
                canvas.drawText(shortMark, cx, cy + tp.textSize * 0.35f, tp)
            }
        }
    }

    /**
     * Resolves the true background color behind a normalized (xFrac, yFrac) card position so every
     * line of text automatically switches to high-contrast white or charcoal ink!
     */
    private fun regionBgColorAt(
        yFrac: Float,
        xFrac: Float,
        layout: CardColorLayout,
        primary: Int,
        secondary: Int,
        accent: Int,
        mirrored: Boolean
    ): Int = when (layout) {
        CardColorLayout.HORIZONTAL_SPLIT -> if (yFrac >= 0.77f) secondary else primary
        CardColorLayout.SOLID_BAND -> if (yFrac >= 0.885f) {
            if (xFrac >= 0.80f) accent else secondary
        } else primary
        CardColorLayout.VERTICAL_SPLIT -> {
            val isSec = if (mirrored) xFrac < 0.32f else xFrac > 0.68f
            if (isSec) secondary else primary
        }
        CardColorLayout.TRI_STRIPE -> {
            val boundary = if (mirrored) (0.25f + 0.12f * yFrac) else (0.72f - 0.12f * yFrac)
            val isSec = if (mirrored) xFrac < boundary else xFrac > boundary
            if (isSec) secondary else primary
        }
        CardColorLayout.DIAGONAL_SLASH -> {
            val isSec = if (mirrored) {
                (xFrac / 0.38f + yFrac / 0.64f) < 1f
            } else {
                xFrac > 0.64f && yFrac > (1f - (xFrac - 0.64f) / 0.36f * 0.66f)
            }
            if (isSec) secondary else primary
        }
        CardColorLayout.FRAMED_INSET -> primary
    }

    private fun inkForBg(bgColor: Int): Int =
        if (wcagLuminance(bgColor) < 0.36f) Color.rgb(246, 248, 252) else Color.rgb(12, 15, 22)

    private fun drawNfcWaveEmblem(
        albedo: Canvas,
        height: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        ink: Int
    ) {
        val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(ink, 215)
            style = Paint.Style.STROKE
            strokeWidth = (radius * 0.14f).coerceIn(2.6f, 5.5f)
            strokeCap = Paint.Cap.ROUND
        }
        val waveH = Paint(wavePaint).apply { color = Color.rgb(214, 214, 214) }
        val originX = cx - radius * 0.42f
        for (i in 1..4) {
            val r = radius * (0.28f * i)
            val oval = RectF(originX - r, cy - r, originX + r, cy + r)
            albedo.drawArc(oval, -42f, 84f, false, wavePaint)
            height.drawArc(oval, -42f, 84f, false, waveH)
        }
    }

    private fun drawNfcAntennaCoil(
        albedo: Canvas,
        height: Canvas,
        w: Float,
        h: Float,
        ink: Int
    ) {
        val coilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(ink, 26)
            style = Paint.Style.STROKE
            strokeWidth = 2.4f
        }
        val coilH = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(142, 142, 142)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        for (ring in 0 until 3) {
            val ins = 26f + ring * 9f
            val rect = RectF(ins, ins, w - ins, h - ins)
            albedo.drawRoundRect(rect, 34f - ring * 4f, 34f - ring * 4f, coilPaint)
            height.drawRoundRect(rect, 34f - ring * 4f, 34f - ring * 4f, coilH)
        }
    }

    private fun drawCoinMintRings(
        albedo: Canvas,
        height: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        ink: Int,
        accent: Int
    ) {
        val outerRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(ink, 118)
            style = Paint.Style.STROKE
            strokeWidth = 5.5f
        }
        albedo.drawCircle(cx, cy, r, outerRing)
        height.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(206, 206, 206); style = Paint.Style.STROKE; strokeWidth = 7f
        })

        // 72-bead sovereign pearl mint ring
        val beadR = r * 0.942f
        val beadDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(ink, 128); style = Paint.Style.FILL }
        val beadH = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(218, 218, 218); style = Paint.Style.FILL }
        for (i in 0 until 72) {
            val ang = (2.0 * PI * i) / 72.0
            val bx = cx + beadR * cos(ang).toFloat()
            val by = cy + beadR * sin(ang).toFloat()
            albedo.drawCircle(bx, by, 3.6f, beadDot)
            height.drawCircle(bx, by, 4.0f, beadH)
        }

        // Inner hairline accent ring
        albedo.drawCircle(cx, cy, r * 0.885f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(accent, 96); style = Paint.Style.STROKE; strokeWidth = 3f
        })
        height.drawCircle(cx, cy, r * 0.885f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(98, 98, 98); style = Paint.Style.STROKE; strokeWidth = 4f
        })
    }

    private fun extractDisplayFields(pass: WalletPass, embossedNumber: String): List<Pair<String, String>> {
        val cleanNum = embossedNumber.replace(" ", "").uppercase()
        return pass.fields.entries
            .filter { (k, v) ->
                val cv = v.trim()
                if (cv.isBlank()) return@filter false
                val normalizedV = cv.replace(" ", "").uppercase()
                if (normalizedV == cleanNum) return@filter false
                val isIdKey = k.equals("CARD NO", true) || k.equals("MEMBER ID", true) || k.equals("KEY HASH", true)
                !isIdKey
            }
            .map { it.key.trim() to it.value.trim() }
    }

    // ======================== FREEHAND 3D MASK & ALBEDO RENDERER ========================

    private fun renderFreehandMasks(
        encoded: String,
        albedoCanvas: Canvas,
        w: Float,
        h: Float,
        maskW: Int,
        maskH: Int,
        ink: Int,
        accent: Int,
        assetType: AssetType,
        formFactorIndex: Int
    ): Pair<Bitmap?, Bitmap?> {
        val strokes = FreehandCodec.decode(encoded)
        if (strokes.isEmpty()) return Pair(null, null)

        val primStrokes = strokes.filter { !it.useAccentColor }
        val accStrokes = strokes.filter { it.useAccentColor }

        fun buildOne(list: List<FreehandStrokeCompat>, drawColor: Int): Bitmap? {
            if (list.isEmpty()) return null
            val bmp = createBitmap(maskW, maskH)
            val mc = Canvas(bmp).apply {
                drawColor(Color.BLACK)
                scale(maskW / w, maskH / h)
            }
            val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(95, 11, 13, 18)
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = drawColor
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            for (s in list) {
                val path = Path()
                val first = s.points.first()
                path.moveTo(first.first * w, first.second * h)
                for (i in 1 until s.points.size) {
                    path.lineTo(s.points[i].first * w, s.points[i].second * h)
                }
                val sw = (s.strokeWidthNorm * minOf(w, h)).coerceIn(8f, 44f)
                maskPaint.strokeWidth = sw * 1.02f
                shadowPaint.strokeWidth = sw * 1.08f
                fillPaint.strokeWidth = sw

                albedoCanvas.save()
                albedoCanvas.translate(2.5f, 3.2f)
                albedoCanvas.drawPath(path, shadowPaint)
                albedoCanvas.restore()
                albedoCanvas.drawPath(path, fillPaint)
                mc.drawPath(path, maskPaint)
            }
            clipMaskToSafeSilhouette(bmp, assetType, formFactorIndex)
            return bmp
        }

        val pBmp = buildOne(primStrokes.map { FreehandStrokeCompat(it.points, it.strokeWidthNorm) }, ink)
        val aBmp = buildOne(accStrokes.map { FreehandStrokeCompat(it.points, it.strokeWidthNorm) }, accent)
        return Pair(pBmp, aBmp)
    }

    private data class FreehandStrokeCompat(val points: List<Pair<Float, Float>>, val strokeWidthNorm: Float)

    // ======================== 12 SURFACE PATTERN MOTIFS ========================

    private fun drawPatternMotif(
        albedo: Canvas,
        height: Canvas,
        w: Float,
        h: Float,
        motif: PatternMotif,
        ink: Int,
        accent: Int
    ) {
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(ink, 36)
            style = Paint.Style.STROKE
            strokeWidth = 4f
            strokeCap = Paint.Cap.ROUND
        }
        val accentLine = Paint(linePaint).apply {
            color = withAlpha(accent, 68)
            strokeWidth = 5f
        }
        val grooveH = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(108, 108, 108)
            style = Paint.Style.STROKE
            strokeWidth = 4.5f
        }

        when (motif) {
            PatternMotif.CIRCUIT_TRACES -> {
                albedo.drawLine(w * 0.56f, 0f, w * 0.56f, h * 0.34f, linePaint)
                albedo.drawLine(w * 0.56f, h * 0.34f, w * 0.72f, h * 0.52f, linePaint)
                albedo.drawLine(w * 0.72f, h * 0.52f, w, h * 0.52f, linePaint)
                albedo.drawCircle(w * 0.72f, h * 0.52f, 18f, accentLine)
                height.drawCircle(w * 0.72f, h * 0.52f, 18f, grooveH)
                albedo.drawLine(0f, h * 0.28f, w * 0.24f, h * 0.28f, linePaint)
                albedo.drawCircle(w * 0.24f, h * 0.28f, 11f, accentLine)
            }
            PatternMotif.TACTICAL_GRID -> {
                var gx = 88f
                while (gx < w) { albedo.drawLine(gx, 0f, gx, h, linePaint); gx += 88f }
                var gy = 88f
                while (gy < h) { albedo.drawLine(0f, gy, w, gy, linePaint); gy += 88f }
            }
            PatternMotif.LASER_SCAN -> {
                var y = 32f
                while (y < h) {
                    albedo.drawLine(0f, y, w, y, Paint(linePaint).apply { strokeWidth = 2f })
                    y += 28f
                }
                albedo.drawLine(0f, h * 0.62f, w * 0.45f, h * 0.62f, accentLine)
                albedo.drawLine(w * 0.45f, h * 0.62f, w * 0.60f, h * 0.38f, accentLine)
                albedo.drawLine(w * 0.60f, h * 0.38f, w, h * 0.38f, accentLine)
            }
            PatternMotif.CONCENTRIC_WAVE -> {
                for (i in 1..6) {
                    val r = minOf(w, h) * 0.15f * i
                    albedo.drawCircle(w * 0.85f, h * 0.82f, r, linePaint)
                    height.drawCircle(w * 0.85f, h * 0.82f, r, grooveH)
                }
            }
            PatternMotif.CARBON_HEX -> {
                linePaint.pathEffect = DashPathEffect(floatArrayOf(34f, 18f), 0f)
                var y = -h
                while (y < h * 1.6f) {
                    albedo.drawLine(0f, y, w, y + w * 0.42f, linePaint)
                    albedo.drawLine(0f, y + w * 0.42f, w, y, linePaint)
                    y += 64f
                }
            }
            PatternMotif.GUILLOCHE_ROSETTE -> {
                val cx = w * 0.5f; val cy = h * 0.5f
                val r = minOf(w, h) * 0.34f
                for (i in 0 until 12) {
                    val a = (2.0 * PI * i) / 12.0
                    val ox = cx + r * 0.35f * cos(a).toFloat()
                    val oy = cy + r * 0.35f * sin(a).toFloat()
                    albedo.drawCircle(ox, oy, r * 0.55f, Paint(linePaint).apply { strokeWidth = 2.6f })
                }
            }
            PatternMotif.TOPO_CONTOURS -> {
                for (i in 1..5) {
                    val rect = RectF(w * 0.08f * i, h * 0.09f * i, w - w * 0.06f * i, h - h * 0.07f * i)
                    albedo.drawOval(rect, Paint(linePaint).apply { strokeWidth = 3f })
                    height.drawOval(rect, grooveH)
                }
            }
            PatternMotif.HAZARD_CHEVRON -> {
                val step = 76f
                var x = -h
                while (x < w + h) {
                    albedo.drawLine(x, h, x + h * 0.55f, 0f, Paint(linePaint).apply { strokeWidth = 12f; color = withAlpha(ink, 24) })
                    x += step
                }
            }
            PatternMotif.STARBURST_RADIAL -> {
                val cx = w * 0.5f; val cy = h * 0.5f
                val maxR = maxOf(w, h)
                for (i in 0 until 24) {
                    val a = (2.0 * PI * i) / 24.0
                    albedo.drawLine(cx, cy, cx + maxR * cos(a).toFloat(), cy + maxR * sin(a).toFloat(), Paint(linePaint).apply { strokeWidth = 2.5f })
                }
            }
            PatternMotif.DOT_MATRIX -> {
                val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(ink, 42); style = Paint.Style.FILL }
                var gx = 48f
                while (gx < w - 24f) {
                    var gy = 48f
                    while (gy < h - 24f) {
                        albedo.drawCircle(gx, gy, 3.8f, dot)
                        gy += 48f
                    }
                    gx += 48f
                }
            }
            PatternMotif.BRUSHED_METAL -> {
                val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(ink, 18); strokeWidth = 1.8f }
                var y = 6f
                while (y < h) {
                    albedo.drawLine(0f, y, w, y, brush)
                    y += 8f
                }
            }
            PatternMotif.MINIMAL_CLEAN -> {
                albedo.drawLine(w * 0.06f, h * 0.21f, w * 0.94f, h * 0.21f, Paint(linePaint).apply { strokeWidth = 2.2f })
            }
        }
    }

    private fun drawBorderFraming(
        albedo: Canvas,
        height: Canvas,
        w: Float,
        h: Float,
        borderStyle: BorderStyle,
        assetType: AssetType,
        ink: Int
    ) {
        if (assetType == AssetType.COIN) return
        val inset = minOf(w, h) * 0.042f
        val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(ink, 72)
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        val hp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(98, 98, 98)
            style = Paint.Style.STROKE
            strokeWidth = 4.5f
        }
        when (borderStyle) {
            BorderStyle.SINGLE_GROOVE -> {
                val r = RectF(inset, inset, w - inset, h - inset)
                albedo.drawRoundRect(r, 24f, 24f, bp)
                height.drawRoundRect(r, 24f, 24f, hp)
            }
            BorderStyle.DOUBLE_FRAME -> {
                val r1 = RectF(inset, inset, w - inset, h - inset)
                val r2 = RectF(inset + 12f, inset + 12f, w - inset - 12f, h - inset - 12f)
                albedo.drawRoundRect(r1, 24f, 24f, bp)
                albedo.drawRoundRect(r2, 18f, 18f, Paint(bp).apply { strokeWidth = 2.5f })
                height.drawRoundRect(r1, 24f, 24f, hp)
            }
            BorderStyle.CORNER_BRACKETS -> {
                val len = minOf(w, h) * 0.10f
                val strong = Paint(bp).apply { strokeWidth = 6f; color = withAlpha(ink, 110) }
                albedo.drawLine(inset, inset, inset + len, inset, strong)
                albedo.drawLine(inset, inset, inset, inset + len, strong)
                albedo.drawLine(w - inset, inset, w - inset - len, inset, strong)
                albedo.drawLine(w - inset, inset, w - inset, inset + len, strong)
                albedo.drawLine(inset, h - inset, inset + len, h - inset, strong)
                albedo.drawLine(inset, h - inset, inset, h - inset - len, strong)
                albedo.drawLine(w - inset, h - inset, w - inset - len, h - inset, strong)
                albedo.drawLine(w - inset, h - inset, w - inset, h - inset - len, strong)
            }
            BorderStyle.TICK_RULER -> {
                val r = RectF(inset, inset, w - inset, h - inset)
                albedo.drawRoundRect(r, 22f, 22f, Paint(bp).apply { strokeWidth = 2.6f })
                var tx = inset + 40f
                while (tx < w - inset - 40f) {
                    albedo.drawLine(tx, inset, tx, inset + 12f, bp)
                    albedo.drawLine(tx, h - inset, tx, h - inset - 12f, bp)
                    tx += 44f
                }
            }
            BorderStyle.CLEAN_EDGE -> Unit
        }
    }

    private fun drawThreeColorLayout(
        albedo: Canvas,
        height: Canvas,
        w: Float,
        h: Float,
        layout: CardColorLayout,
        primary: Int,
        secondary: Int,
        accent: Int,
        seamInk: Int,
        mirrored: Boolean
    ) {
        albedo.drawColor(primary)
        val secPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = secondary; style = Paint.Style.FILL }
        val accPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; style = Paint.Style.FILL }
        val seamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(seamInk, 128); style = Paint.Style.STROKE; strokeWidth = 4.5f }
        val seamHeight = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(86, 86, 86); style = Paint.Style.STROKE; strokeWidth = 6f }

        when (layout) {
            CardColorLayout.TRI_STRIPE -> {
                val xTop = if (mirrored) w * 0.25f else w * 0.72f
                val xBot = if (mirrored) w * 0.37f else w * 0.60f
                val secPath = Path().apply {
                    if (mirrored) { moveTo(0f, 0f); lineTo(xTop, 0f); lineTo(xBot, h); lineTo(0f, h) }
                    else { moveTo(xTop, 0f); lineTo(w, 0f); lineTo(w, h); lineTo(xBot, h) }
                    close()
                }
                albedo.drawPath(secPath, secPaint)
                val sw = w * 0.044f
                val accPath = Path().apply {
                    moveTo(xTop - sw * 0.5f, 0f); lineTo(xTop + sw * 0.5f, 0f)
                    lineTo(xBot + sw * 0.5f, h); lineTo(xBot - sw * 0.5f, h)
                    close()
                }
                albedo.drawPath(accPath, accPaint)
                albedo.drawLine(xTop - sw * 0.5f, 0f, xBot - sw * 0.5f, h, seamPaint)
                albedo.drawLine(xTop + sw * 0.5f, 0f, xBot + sw * 0.5f, h, seamPaint)
                height.drawLine(xTop - sw * 0.5f, 0f, xBot - sw * 0.5f, h, seamHeight)
                height.drawLine(xTop + sw * 0.5f, 0f, xBot + sw * 0.5f, h, seamHeight)
            }
            CardColorLayout.DIAGONAL_SLASH -> {
                // Sleek architectural corner diagonal slash (keeps left/center text zones clean and legible!)
                val secPath = Path().apply {
                    if (mirrored) { moveTo(0f, 0f); lineTo(w * 0.38f, 0f); lineTo(0f, h * 0.64f) }
                    else { moveTo(w * 0.64f, h); lineTo(w, h * 0.34f); lineTo(w, h) }
                    close()
                }
                albedo.drawPath(secPath, secPaint)
                val rib = w * 0.036f
                val accPath = Path().apply {
                    if (mirrored) {
                        moveTo(w * 0.38f - rib, 0f); lineTo(w * 0.38f, 0f)
                        lineTo(0f, h * 0.64f); lineTo(0f, h * 0.64f - rib * 0.82f)
                    } else {
                        moveTo(w * 0.64f, h); lineTo(w, h * 0.34f)
                        lineTo(w, h * 0.34f + rib * 0.82f); lineTo(w * 0.64f + rib, h)
                    }
                    close()
                }
                albedo.drawPath(accPath, accPaint)
                albedo.drawPath(accPath, seamPaint)
                height.drawPath(accPath, seamHeight)
            }
            CardColorLayout.HORIZONTAL_SPLIT -> {
                // Clean footer split below card number & metadata fields (NEVER slices through embossed digits!)
                val sy = h * 0.78f
                val bh = h * 0.028f
                albedo.drawRect(0f, sy, w, h, secPaint)
                albedo.drawRect(0f, sy - bh * 0.5f, w, sy + bh * 0.5f, accPaint)
                albedo.drawLine(0f, sy - bh * 0.5f, w, sy - bh * 0.5f, seamPaint)
                albedo.drawLine(0f, sy + bh * 0.5f, w, sy + bh * 0.5f, seamPaint)
                height.drawLine(0f, sy - bh * 0.5f, w, sy - bh * 0.5f, seamHeight)
                height.drawLine(0f, sy + bh * 0.5f, w, sy + bh * 0.5f, seamHeight)
            }
            CardColorLayout.VERTICAL_SPLIT -> {
                val sx = if (mirrored) w * 0.32f else w * 0.68f
                val bw = w * 0.038f
                if (mirrored) albedo.drawRect(0f, 0f, sx, h, secPaint) else albedo.drawRect(sx, 0f, w, h, secPaint)
                albedo.drawRect(sx - bw * 0.5f, 0f, sx + bw * 0.5f, h, accPaint)
                albedo.drawLine(sx - bw * 0.5f, 0f, sx - bw * 0.5f, h, seamPaint)
                albedo.drawLine(sx + bw * 0.5f, 0f, sx + bw * 0.5f, h, seamPaint)
                height.drawLine(sx - bw * 0.5f, 0f, sx - bw * 0.5f, h, seamHeight)
                height.drawLine(sx + bw * 0.5f, 0f, sx + bw * 0.5f, h, seamHeight)
            }
            CardColorLayout.FRAMED_INSET -> {
                val f = minOf(w, h) * 0.050f
                albedo.drawColor(secondary)
                val inner = RectF(f, f, w - f, h - f)
                albedo.drawRoundRect(inner, 26f, 26f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primary })
                albedo.drawRoundRect(inner, 26f, 26f, seamPaint)
                height.drawRoundRect(inner, 26f, 26f, seamHeight)
                albedo.drawRoundRect(RectF(w - f - w * 0.22f, f + 10f, w - f - 14f, f + 24f), 6f, 6f, accPaint)
            }
            CardColorLayout.SOLID_BAND -> {
                val rh = h * 0.115f
                albedo.drawRect(0f, h - rh, w, h, secPaint)
                albedo.drawRect(w - w * 0.20f, h - rh, w, h, accPaint)
                albedo.drawLine(0f, h - rh, w, h - rh, seamPaint)
                height.drawLine(0f, h - rh, w, h - rh, seamHeight)
            }
        }
    }

    /**
     * Precision stamped tactile relief lettering:
     * - Crisp upper-left micro-highlight + refined lower-right contact shadow on 1024px albedo
     * - Two-stage beveled height ramp into the 1024x1024 normal map for smooth metallic relief lighting
     * - Crisp 560px anti-aliased FILL-ONLY mask (zero stroke-bloating!) for legible low-profile 3D lettering
     *   so counters inside 0, 3, 5, 6, 8, 9, A, B, D, O, P, R stay razor-sharp and open!
     */
    private fun drawRaised3DText(
        albedoCanvas: Canvas,
        heightCanvas: Canvas,
        maskCanvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        paint: Paint,
        faceColor: Int,
        isBright: Boolean,
        primaryInk: Int = faceColor
    ) {
        if (text.isBlank()) return
        val contactShadow = Paint(paint).apply {
            color = Color.argb(if (isBright) 76 else 140, 8, 10, 16)
        }
        val topSpec = Paint(paint).apply {
            color = Color.argb(if (isBright) 64 else 92, 255, 255, 255)
        }
        val baseInk = Paint(paint).apply { color = faceColor }
        albedoCanvas.drawText(text, x + 1.8f, y + 2.2f, contactShadow)
        albedoCanvas.drawText(text, x - 1.0f, y - 1.0f, topSpec)
        albedoCanvas.drawText(text, x, y, baseInk)

        // Two-stage height ramp -> beveled rounded normal map shoulder + crisp flat plateau
        val bevelHalo = Paint(paint).apply {
            color = Color.rgb(184, 184, 184)
            style = Paint.Style.STROKE
            strokeWidth = (paint.textSize * 0.055f).coerceIn(1.3f, 3.2f)
            strokeJoin = Paint.Join.ROUND
        }
        val plateau = Paint(paint).apply {
            color = Color.rgb(242, 242, 242)
            style = Paint.Style.FILL
        }
        heightCanvas.drawText(text, x, y, bevelHalo)
        heightCanvas.drawText(text, x, y, plateau)

        // Extrude physically into 3D polygon mask ONLY when faceColor matches the card's primary ink
        // (so white text sitting on a dark footer band is never overdrawn by a dark 3D mesh; it still
        // receives full 1024x1024 beveled normal-map embossing!) and glyph size >= 19.5px.
        if (paint.textSize >= 19.5f && faceColor == primaryInk) {
            val mPaint = Paint(paint).apply {
                isAntiAlias = true
                color = Color.WHITE
                style = Paint.Style.FILL
            }
            maskCanvas.drawText(text, x, y, mPaint)
        }
    }

    /**
     * Auto-scales text size downward if needed so numbers, names, and titles NEVER clip off edges
     * or collide with adjacent QR codes / fields.
     */
    private fun fitPaintToWidth(
        basePaint: Paint,
        text: String,
        maxWidth: Float,
        minScale: Float = 0.55f
    ): Paint {
        if (text.isBlank() || maxWidth <= 10f) return basePaint
        val measured = basePaint.measureText(text)
        if (measured <= maxWidth) return basePaint
        val ratio = (maxWidth / measured).coerceIn(minScale, 1f)
        return Paint(basePaint).apply {
            textSize = basePaint.textSize * ratio
        }
    }

    /**
     * Word-wraps multi-line notes cleanly along newlines and word boundaries (NEVER slices words mid-letter).
     */
    private fun wrapWordsToLines(
        text: String,
        paint: Paint,
        maxWidth: Float,
        maxLines: Int
    ): List<String> {
        if (text.isBlank() || maxLines <= 0) return emptyList()
        val result = mutableListOf<String>()
        val paragraphs = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        for (para in paragraphs) {
            if (result.size >= maxLines) break
            val words = para.split(Regex("\\s+")).filter { it.isNotEmpty() }
            var current = StringBuilder()
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) <= maxWidth) {
                    current = StringBuilder(candidate)
                } else {
                    if (current.isNotEmpty()) {
                        result.add(current.toString())
                        if (result.size >= maxLines) break
                    }
                    // If single long token exceeds maxWidth, fit cleanly with ellipsis
                    var token = word
                    while (token.length > 4 && paint.measureText(token) > maxWidth) {
                        token = token.dropLast(1)
                    }
                    current = StringBuilder(token)
                }
            }
            if (current.isNotEmpty() && result.size < maxLines) {
                result.add(current.toString())
            }
        }
        return result
    }

    private fun clipMaskToSafeSilhouette(mask: Bitmap, assetType: AssetType, formFactorIndex: Int) {
        val w = mask.width
        val h = mask.height
        val pixels = IntArray(w * h)
        mask.getPixels(pixels, 0, w, 0, 0, w, h)
        val cx = w * 0.5f
        val cy = h * 0.5f
        val rx = w * 0.44f
        val ry = h * 0.44f
        val isCircular = assetType == AssetType.COIN && formFactorIndex != 7
        val marginX = (w * 0.048f).toInt()
        val marginY = (h * 0.048f).toInt()

        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var keep = x in marginX until (w - marginX) && y in marginY until (h - marginY)
                if (keep && isCircular) {
                    val nx = (x - cx) / rx
                    val ny = (y - cy) / ry
                    keep = (nx * nx + ny * ny) <= 0.92f
                }
                if (!keep) pixels[row + x] = Color.BLACK
            }
        }
        mask.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    // ======================== TYPOGRAPHY ENGINE (AUDIOWIDE STOCK + 8 VARIANTS) ========================

    private data class FontBundle(
        val audiowide: Typeface,
        val orbitron: Typeface,
        val mono: Typeface,
        val grotesk: Typeface
    ) {
        fun resolve(style: CardFontStyle): Typeface = when (style) {
            CardFontStyle.AUDIOWIDE -> audiowide
            CardFontStyle.ORBITRON_CYBER -> Typeface.create(orbitron, Typeface.BOLD)
            CardFontStyle.JETBRAINS_MONO -> Typeface.create(mono, Typeface.BOLD)
            CardFontStyle.SPACE_GROTESK -> Typeface.create(grotesk, Typeface.BOLD)
            CardFontStyle.CLASSIC_SERIF -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
            CardFontStyle.BOLD_STENCIL -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            CardFontStyle.WIDE_MINIMAL -> Typeface.create(grotesk, Typeface.NORMAL)
            CardFontStyle.CONDENSED_TECH -> Typeface.create(mono, Typeface.BOLD)
            CardFontStyle.ITALIC_SIGNATURE -> Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
        }

        fun resolveSecondary(style: CardFontStyle): Typeface = when (style) {
            CardFontStyle.AUDIOWIDE -> audiowide
            else -> mono
        }
    }

    private fun loadFontBundle(context: Context): FontBundle {
        val audiowide = runCatching { ResourcesCompat.getFont(context, R.font.audiowide) }.getOrNull() ?: Typeface.DEFAULT_BOLD
        val orbitron = runCatching { ResourcesCompat.getFont(context, R.font.orbitron) }.getOrNull() ?: audiowide
        val mono = runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull() ?: Typeface.MONOSPACE
        val grotesk = runCatching { ResourcesCompat.getFont(context, R.font.space_grotesk) }.getOrNull() ?: Typeface.SANS_SERIF
        return FontBundle(audiowide, orbitron, mono, grotesk)
    }

    private fun makeFontPaint(tf: Typeface, style: CardFontStyle, sizePx: Float, colorInt: Int): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = tf
            textSize = sizePx
            color = colorInt
            letterSpacing = when (style) {
                CardFontStyle.AUDIOWIDE -> 0.055f
                CardFontStyle.WIDE_MINIMAL -> 0.20f
                CardFontStyle.ORBITRON_CYBER -> 0.10f
                CardFontStyle.JETBRAINS_MONO -> 0.09f
                CardFontStyle.CONDENSED_TECH -> 0.02f
                CardFontStyle.BOLD_STENCIL -> 0.12f
                else -> 0.055f
            }
            textScaleX = when (style) {
                CardFontStyle.CONDENSED_TECH -> 0.85f
                CardFontStyle.WIDE_MINIMAL -> 1.07f
                else -> 1.0f
            }
            isFakeBoldText = (style == CardFontStyle.BOLD_STENCIL)
        }

    // ======================== FAST 1024x1024 SOBEL NORMAL MAP & COLOR UTILS ========================

    private fun heightToNormalMap(heightBitmap: Bitmap, strength: Float): Bitmap {
        val w = heightBitmap.width
        val h = heightBitmap.height
        val src = IntArray(w * h)
        heightBitmap.getPixels(src, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)
        val inv255 = 1f / 255f
        val maxX = w - 1
        val maxY = h - 1

        for (y in 0 until h) {
            val yUp = if (y > 0) (y - 1) * w else 0
            val yMid = y * w
            val yDn = if (y < maxY) (y + 1) * w else maxY * w
            for (x in 0 until w) {
                val xL = if (x > 0) x - 1 else 0
                val xR = if (x < maxX) x + 1 else maxX

                val tl = (src[yUp + xL] and 0xFF) * inv255
                val t = (src[yUp + x] and 0xFF) * inv255
                val tr = (src[yUp + xR] and 0xFF) * inv255
                val l = (src[yMid + xL] and 0xFF) * inv255
                val r = (src[yMid + xR] and 0xFF) * inv255
                val bl = (src[yDn + xL] and 0xFF) * inv255
                val b = (src[yDn + x] and 0xFF) * inv255
                val br = (src[yDn + xR] and 0xFF) * inv255

                val dx = (tr + 2f * r + br) - (tl + 2f * l + bl)
                val dy = (bl + 2f * b + br) - (tl + 2f * t + tr)

                var nx = -dx * strength
                var ny = dy * strength
                var nz = 1.0f
                val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(0.0001f)
                nx /= len; ny /= len; nz /= len

                val ri = ((nx * 0.5f + 0.5f) * 255f).toInt().coerceIn(0, 255)
                val gi = ((ny * 0.5f + 0.5f) * 255f).toInt().coerceIn(0, 255)
                val bi = ((nz * 0.5f + 0.5f) * 255f).toInt().coerceIn(0, 255)
                out[yMid + x] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun resolveCardNumber(pass: WalletPass): String {
        // 1. Always prioritize the card's ACTUAL number/ID from physical scan or fields first!
        val idField = pass.fields.entries.firstOrNull { (k, v) ->
            v.isNotBlank() && (
                k.contains("ID", true) || k.contains("NO", true) ||
                    k.contains("NUM", true) || k.contains("#") ||
                    k.contains("CODE", true) || k.contains("ACCOUNT", true) ||
                    k.contains("MEMBER", true)
                )
        }?.value?.trim()
        if (!idField.isNullOrBlank()) return idField.uppercase().take(24)

        // 2. For Key Gen assets (Chip, Tag, Coin), render the real key hash digest
        if (pass.keyHashHex.isNotBlank()) return pass.keyHashHex.uppercase().take(16).chunked(4).joinToString("  ")

        // 3. Only use virtualTokenId for explicit contactless token passes
        if (pass.isNfcEnabled && pass.category == PassCategory.CONTACTLESS_TOKEN && pass.virtualTokenId.isNotBlank()) {
            return pass.virtualTokenId.replace("-", "  ")
        }

        if (pass.category == PassCategory.WALLET_SHORTCUT) return "SYSTEM PAY BRIDGE"

        // 4. Short non-URL barcode values represent real member/pass numbers
        val cleanFront = pass.barcodeValue.trim()
        if (cleanFront.length in 5..24 && !cleanFront.startsWith("http", ignoreCase = true)) {
            return cleanFront.uppercase()
        }
        val cleanBack = pass.backBarcodeValue.trim()
        if (cleanBack.length in 5..24 && !cleanBack.startsWith("http", ignoreCase = true)) {
            return cleanBack.uppercase()
        }

        // Never fabricate fake "KID ..." numbers for physical cards that don't have one!
        return ""
    }

    private fun wcagLuminance(color: Int): Float =
        (0.2126f * Color.red(color) + 0.7152f * Color.green(color) + 0.0722f * Color.blue(color)) / 255f

    private fun blendColors(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        return Color.rgb(
            (Color.red(c1) * inv + Color.red(c2) * ratio).toInt().coerceIn(0, 255),
            (Color.green(c1) * inv + Color.green(c2) * ratio).toInt().coerceIn(0, 255),
            (Color.blue(c1) * inv + Color.blue(c2) * ratio).toInt().coerceIn(0, 255)
        )
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun colorToVec3(color: Int): FloatArray = floatArrayOf(
        Color.red(color) / 255f,
        Color.green(color) / 255f,
        Color.blue(color) / 255f
    )
}
