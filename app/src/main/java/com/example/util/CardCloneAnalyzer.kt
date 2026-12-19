package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.get
import androidx.core.graphics.scale
import com.example.data.model.AnchorKind
import com.example.data.model.BarcodeType
import com.example.data.model.CardAnchorBox
import com.example.data.model.CardColorLayout
import com.example.data.model.CardFontStyle
import com.example.data.model.CardTextPlacement
import com.example.data.model.PassCategory
import com.example.data.model.PatternMotif
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class ClonedCardData(
    val title: String,
    val issuer: String,
    val subtitle: String,
    val detectedNumber: String,
    val hasChip: Boolean,
    val hasMagstripe: Boolean,
    val barcodeType: BarcodeType,
    val barcodeValue: String,
    val backBarcodeType: BarcodeType,
    val backBarcodeValue: String,
    val fields: Map<String, String>,
    val suggestedCategory: PassCategory,
    val skin: ExtractedHoloSkin,
    val colorLayout: CardColorLayout,
    val matchedStyleId: Int,
    val matchedMotif: PatternMotif,
    val matchedFontStyle: CardFontStyle,
    val matchedFormFactorIndex: Int,
    val customFrontText: String,
    val customBackText: String,
    val customSymbolData: String,
    val customSymbolLabel: String,
    val customSymbolPosX: Float,
    val customSymbolPosY: Float,
    val customSymbolScale: Float,
    val dbMatchedBrand: String = "",
    val dbRibbonStyle: String = "",
    val dbIssuerPlacement: String = "",
    val dbSymbolStyle: String = "",
    val frontArtworkPath: String = "",
    val backArtworkPath: String = "",
    val frontTextBlocks: List<CardTextPlacement> = emptyList(),
    val backTextBlocks: List<CardTextPlacement> = emptyList(),
    val frontAnchors: List<CardAnchorBox> = emptyList(),
    val backAnchors: List<CardAnchorBox> = emptyList(),
    val detectedNetwork: String = "",
    val useInpaintedArtwork: Boolean = false,
    val perspectiveWarped: Boolean = false,
    val glareRemovedFrames: Int = 1,
    val activeModelsSummary: String = "",
    val rawFrontOcrLines: List<String>,
    val rawBackOcrLines: List<String>,
    val summaryMessage: String
)

/**
 * 100% On-Device Dual-Sided Card Clone Analyzer.
 * Analyzes both the FRONT and BACK photos of a physical card completely offline:
 * - Multi-pass preprocessed ML Kit OCR (Raw + Sharpened Contrast + Inverted Dark-Card Pass)
 * - Element-level visual row reconstruction & cross-pass character consensus voting
 * - Context-aware digit/letter disambiguation, Luhn verification & phone-number filtering
 * - Strict 2D-First ML Kit + ZXing Tiled Barcode / QR / Data Matrix Scanning (2D codes NEVER become 1D barcodes!)
 * - Strictly visual EMV smart-chip & back magnetic-stripe detectors
 * - Perceptual 3-color palette, 6-layout classifier, 100-style & 10-form-factor matching
 * - 100,000-Card Offline Design, Style, Symbol & Placement Database integration
 * - High-res 96x96 flat custom emblem extraction with true corner coordinates (zero center drift)
 */
object CardCloneAnalyzer {

    private suspend fun <T> Task<T>.awaitOrNull(): T? = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener {
            if (cont.isActive) cont.resume(null)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.resume(null)
        }
    }

    suspend fun analyzeCardBitmap(
        sourceBitmap: Bitmap,
        context: Context? = null
    ): ClonedCardData = analyzeFrontAndBack(frontBitmap = sourceBitmap, backBitmap = null, context = context)

    suspend fun analyzeFrontAndBack(
        frontBitmap: Bitmap,
        backBitmap: Bitmap?,
        context: Context? = null
    ): ClonedCardData = analyzeFrontAndBackFrames(
        frontFrames = listOf(frontBitmap),
        backFrames = backBitmap?.let { listOf(it) } ?: emptyList(),
        context = context
    )

    /**
     * Full 4-Stage Embedded ML + CV Dual-Sided Card Cloning Pipeline:
     * 1. Card Detection, Perspective Homography Unwarping (OpenCV + DeepLabV3 -> exact ISO 1024x646)
     *    & Multi-Frame ORB+RANSAC Glare Removal.
     * 2. Bounding-Box OCR (ML Kit), Exact Barcode/QR Capture, EfficientDet-Lite0 Anchor Detection,
     *    BIN/IIN Payment Network Lookup, and Snapped Text Layout Placements.
     * 3. On-Device Background Cleanup Inpainting via Embedded MI-GAN 512 FP16 (LiteRT GPU/CPU)
     *    with multi-scale harmonic pyramid fallback, saved as clean 1024x646 PNG artwork.
     * 4. Outputs layered metadata ready for the OpenGL ES 2.0 Metallic/Roughness PBR 3D Renderer.
     */
    suspend fun analyzeFrontAndBackFrames(
        frontFrames: List<Bitmap>,
        backFrames: List<Bitmap> = emptyList(),
        context: Context? = null
    ): ClonedCardData = withContext(Dispatchers.Default) {
        require(frontFrames.isNotEmpty()) { "At least one front frame is required" }

        // Ensure 100,000-card design/style/symbol/placement database is ready offline
        CardDesignDatabase.ensureLoaded(context)

        val safeFrontInputs = frontFrames.map { ensureSoftwareArgb(it) }
        val safeBackInputs = backFrames.map { ensureSoftwareArgb(it) }

        // ── STAGE 1: Perspective Homography Unwarping (OpenCV + DeepLabV3) & Multi-Frame Glare Removal ──
        val frontWarped = CardGeometryEngine.fuseMultiFrameAntiGlareWithMl(safeFrontInputs, context)
        val backWarped = if (safeBackInputs.isNotEmpty()) {
            CardGeometryEngine.fuseMultiFrameAntiGlareWithMl(safeBackInputs, context)
        } else null

        val safeFront = frontWarped.bitmap
        val safeBack = backWarped?.bitmap

        // Recycle temporary input copies (never recycling caller's original bitmaps)
        safeFrontInputs.forEachIndexed { idx, bmp ->
            if (bmp !== frontFrames[idx] && bmp !== safeFront && !bmp.isRecycled) runCatching { bmp.recycle() }
        }
        safeBackInputs.forEachIndexed { idx, bmp ->
            if (bmp !== backFrames[idx] && bmp !== safeBack && !bmp.isRecycled) runCatching { bmp.recycle() }
        }

        // ── STAGE 2: Multi-Pass Bounding-Box OCR + 2D-First Barcode + EfficientDet-Lite0 + BIN Vectors ──
        val frontScan = runVisionScan(safeFront)
        val backScan = safeBack?.let { runVisionScan(it) }

        val frontVisualLines = frontScan.visualLines
        val backVisualLines = backScan?.visualLines ?: emptyList()
        val frontBarcode = frontScan.barcode
        val backBarcode = backScan?.barcode

        val parsed = CardOcrEngine.parseCardFromVisualLines(
            frontLines = frontVisualLines,
            backLines = backVisualLines,
            frontBarcode = frontBarcode,
            backBarcode = backBarcode
        )

        val frontTexts = frontVisualLines.map { it.text }
        val backTexts = backVisualLines.map { it.text }

        // Quick Win #2: BIN/IIN + OCR payment network recognition (for crisp vector logo replacement)
        val binLookup = CardFeatureAndBinEngine.identifyBinAndNetwork(
            detectedNumber = parsed.detectedNumber,
            ocrTexts = frontTexts + backTexts
        )

        // Run embedded EfficientDet-Lite0 on warped front card for neural chip/emblem/logo proposals
        val frontMlDetections = if (context != null) {
            CardMlModelsEngine.detectObjectsWithEfficientDet(context, safeFront)
        } else emptyList()

        // Detect exact physical anchors (EMV chip, contactless, network logo, 2D/1D barcode boxes)
        val frontAnchors = CardFeatureAndBinEngine.detectAnchorFeatures(
            warpedBitmap = safeFront,
            visualLines = frontVisualLines,
            barcode = frontBarcode,
            barcodeExcludedRects = frontScan.barcodeExcludedRects,
            detectedNetwork = binLookup.network,
            isFront = true,
            mlDetections = frontMlDetections
        )
        val backAnchors = if (safeBack != null && backScan != null) {
            CardFeatureAndBinEngine.detectAnchorFeatures(
                warpedBitmap = safeBack,
                visualLines = backVisualLines,
                barcode = backBarcode,
                barcodeExcludedRects = backScan.barcodeExcludedRects,
                detectedNetwork = "",
                isFront = false
            )
        } else emptyList()

        // Strictly visual physical hardware detection (NEVER fabricated when absent!)
        val hasChipAnchor = frontAnchors.any { it.kind == AnchorKind.EMV_CHIP }
        val hasChip = hasChipAnchor || detectPhysicalChipOnFront(safeFront, frontScan.allExcludedRects)
        val visualMagstripeDetected = safeBack?.let { detectMagstripeOnBack(it) } ?: false

        // Build baseline-snapped, margin-aligned exact normalized text placements for 3D PBR rendering
        val frontNetworkAnchor = frontAnchors.firstOrNull { it.kind == AnchorKind.NETWORK_LOGO }
        val frontTextBlocks = CardFeatureAndBinEngine.buildSnappedTextPlacements(
            warpedBitmap = safeFront,
            visualLines = frontVisualLines,
            detectedNumber = parsed.detectedNumber,
            issuer = parsed.issuer,
            title = parsed.title,
            subtitle = parsed.subtitle,
            replacedNetworkBox = frontNetworkAnchor,
            isFront = true
        )
        val backTextBlocks = if (safeBack != null) {
            CardFeatureAndBinEngine.buildSnappedTextPlacements(
                warpedBitmap = safeBack,
                visualLines = backVisualLines,
                detectedNumber = parsed.detectedNumber,
                issuer = parsed.issuer,
                title = parsed.title,
                subtitle = parsed.subtitle,
                replacedNetworkBox = null,
                isFront = false
            )
        } else emptyList()

        // ── STAGE 3: Embedded MI-GAN 512 FP16 LiteRT Inpainting (Strips Text/Chip/Logo/Barcodes) ──
        val frontMaskBoxes = buildList {
            frontTextBlocks.forEach { tb ->
                add(RectF(tb.normX, tb.normY, tb.normX + tb.normW, tb.normY + tb.normH))
            }
            // Mask detected OCR lines that were filtered as network wordmarks too
            frontAnchors.forEach { a ->
                if (a.kind == AnchorKind.EMV_CHIP ||
                    a.kind == AnchorKind.CONTACTLESS ||
                    a.kind == AnchorKind.NETWORK_LOGO ||
                    a.kind == AnchorKind.BARCODE_2D ||
                    a.kind == AnchorKind.BARCODE_1D
                ) {
                    add(RectF(a.normX, a.normY, a.normX + a.normW, a.normY + a.normH))
                }
            }
        }
        val backMaskBoxes = buildList {
            backTextBlocks.forEach { tb ->
                add(RectF(tb.normX, tb.normY, tb.normX + tb.normW, tb.normY + tb.normH))
            }
            backAnchors.forEach { a ->
                add(RectF(a.normX, a.normY, a.normX + a.normW, a.normY + a.normH))
            }
            if (visualMagstripeDetected) {
                add(RectF(0.0f, 0.08f, 1.0f, 0.28f))
            }
        }

        val artId = UUID.randomUUID().toString().take(12)
        val (cleanFrontArtwork, frontUsedMiGan) = CardInpaintingEngine.inpaintCardArtworkAsync(
            context = context,
            warpedSource = safeFront,
            maskNormBoxes = frontMaskBoxes
        )
        val frontArtworkPath = CardInpaintingEngine.saveInpaintedArtwork(
            context = context,
            bitmap = cleanFrontArtwork,
            fileName = "card_${artId}_front.png"
        )
        if (cleanFrontArtwork !== safeFront && !cleanFrontArtwork.isRecycled) {
            runCatching { cleanFrontArtwork.recycle() }
        }

        var backArtworkPath = ""
        if (safeBack != null) {
            val (cleanBackArtwork, _) = CardInpaintingEngine.inpaintCardArtworkAsync(
                context = context,
                warpedSource = safeBack,
                maskNormBoxes = backMaskBoxes
            )
            backArtworkPath = CardInpaintingEngine.saveInpaintedArtwork(
                context = context,
                bitmap = cleanBackArtwork,
                fileName = "card_${artId}_back.png"
            )
            if (cleanBackArtwork !== safeBack && !cleanBackArtwork.isRecycled) {
                runCatching { cleanBackArtwork.recycle() }
            }
        }

        // Release idle LiteRT workspaces to free GPU/RAM for OpenGL ES 3D card rendering
        CardMlModelsEngine.releaseIdleModels()

        // 4. Extract 3-color palette, spatial layout, matched style (1..100), and form factor (1..10)
        val skin = HoloSkinExtractor.extractSkinFromBitmap(safeFront, parsed.category)

        // 5. Query the 100,000-Card Design, Style, Symbol & Placement Database!
        val dbMatch = CardDesignDatabase.matchCardDesign(
            frontTexts = frontTexts,
            backTexts = backTexts,
            issuer = parsed.issuer.ifBlank { binLookup.issuerHint },
            title = parsed.title,
            subtitle = parsed.subtitle,
            category = parsed.category,
            primaryHex = skin.primaryHex,
            secondaryHex = skin.secondaryHex,
            accentHex = skin.accentHex
        )

        // 6. Extract custom flat graphic emblem from front face — EXEMPTING short stylized corner wordmark logos (e.g. "AAA")!
        val symbolExclusions = buildList {
            addAll(frontScan.barcodeExcludedRects)
            frontVisualLines.forEachIndexed { idx, line ->
                val rect = frontScan.textBoxes.getOrNull(idx) ?: return@forEachIndexed
                if (!isStylizedCornerWordmarkLogo(safeFront, line, rect)) {
                    add(rect)
                }
            }
            if (hasChip) {
                val chipAnchor = frontAnchors.firstOrNull { it.kind == AnchorKind.EMV_CHIP }
                if (chipAnchor != null) {
                    add(
                        Rect(
                            (chipAnchor.normX * safeFront.width).toInt(),
                            (chipAnchor.normY * safeFront.height).toInt(),
                            ((chipAnchor.normX + chipAnchor.normW) * safeFront.width).toInt(),
                            ((chipAnchor.normY + chipAnchor.normH) * safeFront.height).toInt()
                        )
                    )
                } else {
                    add(
                        Rect(
                            (safeFront.width * 0.08f).toInt(),
                            (safeFront.height * 0.30f).toInt(),
                            (safeFront.width * 0.30f).toInt(),
                            (safeFront.height * 0.60f).toInt()
                        )
                    )
                }
            }
        }
        val extractedSymbol = CardSymbolExtractor.extractCustomSymbol(
            frontBitmap = safeFront,
            excludedRects = symbolExclusions,
            secondaryHex = skin.secondaryHex,
            accentHex = skin.accentHex
        )

        if (!safeFront.isRecycled) runCatching { safeFront.recycle() }
        if (safeBack != null && !safeBack.isRecycled) runCatching { safeBack.recycle() }

        val detectedFontStyle = HoloSkinExtractor.classifyFontStyle(
            ocrLines = frontTexts,
            textBoxes = frontScan.textBoxes,
            fallbackStyle = skin.matchedFontStyle,
            primaryHex = skin.primaryHex
        )

        // 7. Apply 100k-Card DB design, ribbon, symbol & corner placement guidance while keeping 100% REAL colors, text & codes!
        val strongBrandMatch = dbMatch != null && dbMatch.isBrandMatch && dbMatch.confidence >= 0.52f
        val dbRec = dbMatch?.record

        val finalColorLayout = when {
            strongBrandMatch && dbRec != null -> dbRec.colorLayout
            else -> skin.colorLayout
        }
        val finalMotif = when {
            strongBrandMatch && dbRec != null -> dbRec.motif
            dbRec != null && skin.matchedMotif == PatternMotif.DOT_MATRIX -> dbRec.motif
            else -> skin.matchedMotif
        }
        val finalStyleId = if (strongBrandMatch && dbRec != null) dbRec.styleId else skin.matchedStyleId
        val finalFormFactor = if (strongBrandMatch && dbRec != null) dbRec.formFactorIndex else skin.matchedFormFactorIndex

        val extractedIsCenterDrift = extractedSymbol != null &&
            extractedSymbol.normX in 0.34f..0.66f &&
            extractedSymbol.normY in 0.30f..0.68f
        val finalSymbolPosX = when {
            strongBrandMatch && dbRec != null && (extractedSymbol == null || extractedIsCenterDrift) -> dbRec.logoNormX
            extractedSymbol != null -> extractedSymbol.normX
            dbRec != null -> dbRec.logoNormX
            else -> 0.16f
        }
        val finalSymbolPosY = when {
            strongBrandMatch && dbRec != null && (extractedSymbol == null || extractedIsCenterDrift) -> dbRec.logoNormY
            extractedSymbol != null -> extractedSymbol.normY
            dbRec != null -> dbRec.logoNormY
            else -> 0.17f
        }
        val finalSymbolScale = when {
            strongBrandMatch && dbRec != null && (extractedSymbol == null || extractedIsCenterDrift) -> dbRec.logoNormScale
            extractedSymbol != null -> extractedSymbol.normScale
            dbRec != null -> dbRec.logoNormScale
            else -> 0.22f
        }

        val finalIssuer = when {
            strongBrandMatch && dbRec != null && dbRec.brand.isNotBlank() -> {
                val curIssuer = parsed.issuer.trim()
                when {
                    curIssuer.isBlank() -> dbRec.brand
                    !curIssuer.contains(dbRec.brand, ignoreCase = true) && curIssuer.length <= 22 ->
                        "${dbRec.brand} · $curIssuer"
                    else -> curIssuer
                }
            }
            parsed.issuer.isBlank() && binLookup.issuerHint.isNotBlank() -> binLookup.issuerHint
            else -> parsed.issuer
        }

        val finalDbBrand = if (strongBrandMatch && dbRec != null) dbMatch.matchedLabel else ""
        val finalDbRibbon = when {
            strongBrandMatch && dbRec != null -> dbRec.ribbonStyle
            dbRec != null && dbRec.ribbonStyle != "TOP_RIGHT_DUAL_SWOOSH" -> dbRec.ribbonStyle
            else -> ""
        }
        val finalDbIssuerPlacement = when {
            strongBrandMatch && dbRec != null -> dbRec.issuerPlacement
            extractedSymbol != null && finalSymbolPosX < 0.32f && finalSymbolPosY < 0.34f -> "NEXT_TO_TOP_LEFT_LOGO"
            else -> "TOP_LEFT"
        }
        val finalDbSymbolStyle = if (strongBrandMatch && dbRec != null) dbRec.symbolStyle else ""

        val mlStatus = CardMlModelsEngine.lastStatus
        val modelTags = buildList {
            if (frontWarped.usedOpenCv) add("OpenCV")
            if (frontWarped.usedDeepLabMask || mlStatus.deepLabActive) add("DeepLabV3")
            if (mlStatus.efficientDetActive) add("EfficientDet")
            if (frontUsedMiGan) add("MI-GAN (${mlStatus.miganBackend})")
        }
        val activeModelsSummary = modelTags.joinToString(" · ")

        val summaryParts = buildList {
            if (frontArtworkPath.isNotBlank()) {
                add(if (frontUsedMiGan) "MI-GAN Inpainted" else "Inpainted Art")
            }
            if (frontWarped.quadFound) add("ISO Unwarped")
            if (frontWarped.glareRemovedFrames >= 2) add("${frontWarped.glareRemovedFrames}× Anti-Glare")
            if (binLookup.network.isNotBlank()) add("${binLookup.network} Vector")
            if (finalDbBrand.isNotBlank()) {
                add("100K DB: ${finalDbBrand.take(18)}")
            }
            if (parsed.detectedNumber.isNotBlank()) add("# ${parsed.detectedNumber.take(22)}")
            if (frontBarcode != null) add("Front ${frontBarcode.type.displayName}")
            if (backBarcode != null) add("Back ${backBarcode.type.displayName}")
            if (hasChip) add("EMV Chip")
            if (visualMagstripeDetected) add("Magstripe")
        }

        ClonedCardData(
            title = parsed.title,
            issuer = finalIssuer,
            subtitle = parsed.subtitle,
            detectedNumber = parsed.detectedNumber,
            hasChip = hasChip,
            hasMagstripe = visualMagstripeDetected,
            barcodeType = frontBarcode?.type ?: BarcodeType.NONE,
            barcodeValue = frontBarcode?.rawValue.orEmpty(),
            backBarcodeType = backBarcode?.type ?: BarcodeType.NONE,
            backBarcodeValue = backBarcode?.rawValue.orEmpty(),
            fields = parsed.fields,
            suggestedCategory = parsed.category,
            skin = skin,
            colorLayout = finalColorLayout,
            matchedStyleId = finalStyleId,
            matchedMotif = finalMotif,
            matchedFontStyle = detectedFontStyle,
            matchedFormFactorIndex = finalFormFactor,
            customFrontText = "",
            customBackText = "",
            customSymbolData = extractedSymbol?.glyphData.orEmpty(),
            customSymbolLabel = extractedSymbol?.label.orEmpty(),
            customSymbolPosX = finalSymbolPosX,
            customSymbolPosY = finalSymbolPosY,
            customSymbolScale = finalSymbolScale,
            dbMatchedBrand = finalDbBrand,
            dbRibbonStyle = finalDbRibbon,
            dbIssuerPlacement = finalDbIssuerPlacement,
            dbSymbolStyle = finalDbSymbolStyle,
            frontArtworkPath = frontArtworkPath,
            backArtworkPath = backArtworkPath,
            frontTextBlocks = frontTextBlocks,
            backTextBlocks = backTextBlocks,
            frontAnchors = frontAnchors,
            backAnchors = backAnchors,
            detectedNetwork = binLookup.network,
            useInpaintedArtwork = frontArtworkPath.isNotBlank(),
            perspectiveWarped = frontWarped.quadFound,
            glareRemovedFrames = frontWarped.glareRemovedFrames,
            activeModelsSummary = activeModelsSummary,
            rawFrontOcrLines = parsed.cleanFrontNotes,
            rawBackOcrLines = parsed.cleanBackNotes,
            summaryMessage = summaryParts.joinToString(" · ")
        )
    }

    private data class SingleFaceScan(
        val visualLines: List<VisualOcrLine>,
        val textBoxes: List<Rect>,
        val barcode: DecodedBarcode?,
        val barcodeExcludedRects: List<Rect>,
        val allExcludedRects: List<Rect>
    )

    private suspend fun runVisionScan(bitmap: Bitmap): SingleFaceScan {
        val ocrBase = CardOcrEngine.prepareOcrBaseBitmap(bitmap)
        val srcW = bitmap.width.coerceAtLeast(1)
        val srcH = bitmap.height.coerceAtLeast(1)
        val barcodeExcluded = mutableListOf<Rect>()

        // --- STRICT 2D-FIRST MULTI-PASS BARCODE / QR / DATA MATRIX SCANNING ---
        val barcodeOptions = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                Barcode.FORMAT_QR_CODE,
                Barcode.FORMAT_DATA_MATRIX,
                Barcode.FORMAT_AZTEC,
                Barcode.FORMAT_PDF417,
                Barcode.FORMAT_CODE_128,
                Barcode.FORMAT_CODE_39,
                Barcode.FORMAT_EAN_13,
                Barcode.FORMAT_UPC_A
            )
            .build()
        val barcodeClient = BarcodeScanning.getClient(barcodeOptions)
        val rawInput = InputImage.fromBitmap(ocrBase, 0)
        val mlBarcodes = runCatching { barcodeClient.process(rawInput).awaitOrNull() }.getOrNull().orEmpty()
        val scaleToSrcX = srcW.toFloat() / ocrBase.width.coerceAtLeast(1)
        val scaleToSrcY = srcH.toFloat() / ocrBase.height.coerceAtLeast(1)

        var decodedBarcode: DecodedBarcode? = selectVerifiedMlBarcode(
            barcodes = mlBarcodes,
            imgW = ocrBase.width,
            imgH = ocrBase.height,
            scaleToSrcX = scaleToSrcX,
            scaleToSrcY = scaleToSrcY,
            outExcluded = barcodeExcluded
        )

        // CRITICAL 2D-FIRST GUARANTEE: If ML Kit did not return a true 2D square code,
        // ALWAYS run tiled 2D-only ZXing (QR / Data Matrix / Aztec) BEFORE trusting any 1D read!
        // This guarantees a small square QR or Data Matrix code is NEVER turned into a 1D barcode!
        if (decodedBarcode == null || !decodedBarcode.type.is2DSquare) {
            val zxing2D = BarcodeEngine.decode2DOnlyFromBitmap(ocrBase)
            if (zxing2D != null && zxing2D.type.is2DSquare) {
                decodedBarcode = zxing2D
                add2DExclusionRect(zxing2D, srcW, srcH, barcodeExcluded)
            }
        }

        // High-contrast pass if still no verified barcode (or no 2D code yet)
        if (decodedBarcode == null || !decodedBarcode.type.is2DSquare) {
            val boosted = CardOcrEngine.createHighContrastBarcodeBitmap(ocrBase)
            if (boosted != null) {
                val boostImg = InputImage.fromBitmap(boosted, 0)
                val mlBoosted = runCatching { barcodeClient.process(boostImg).awaitOrNull() }.getOrNull().orEmpty()
                val bsx = srcW.toFloat() / boosted.width.coerceAtLeast(1)
                val bsy = srcH.toFloat() / boosted.height.coerceAtLeast(1)
                val mlBoostPicked = selectVerifiedMlBarcode(
                    barcodes = mlBoosted,
                    imgW = boosted.width,
                    imgH = boosted.height,
                    scaleToSrcX = bsx,
                    scaleToSrcY = bsy,
                    outExcluded = barcodeExcluded
                )
                if (mlBoostPicked != null && (decodedBarcode == null || mlBoostPicked.type.is2DSquare)) {
                    decodedBarcode = mlBoostPicked
                }
                if (decodedBarcode == null || !decodedBarcode.type.is2DSquare) {
                    val zxingBoost2D = BarcodeEngine.decode2DOnlyFromBitmap(boosted)
                    if (zxingBoost2D != null && zxingBoost2D.type.is2DSquare) {
                        decodedBarcode = zxingBoost2D
                        add2DExclusionRect(zxingBoost2D, srcW, srcH, barcodeExcluded)
                    }
                }
                // Only fall back to strict wide-1D ZXing if NO 2D or ML barcode was found at all
                if (decodedBarcode == null) {
                    decodedBarcode = BarcodeEngine.decodeBarcodeFromBitmap(boosted)
                }
                boosted.recycle()
            }
        }
        runCatching { barcodeClient.close() }

        // --- MULTI-PASS PREPROCESSED CONSENSUS OCR ---
        val textClient = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val passResults = mutableListOf<List<VisualOcrLine>>()

        val pass1Lines = runSingleOcrPass(textClient, ocrBase)
        if (pass1Lines.isNotEmpty()) passResults.add(pass1Lines)

        val sharpBmp = runCatching { CardOcrEngine.createSharpenedContrastBitmap(ocrBase, invert = false) }.getOrNull()
        val pass2Lines = if (sharpBmp != null) {
            val lines = runSingleOcrPass(textClient, sharpBmp)
            sharpBmp.recycle()
            lines
        } else emptyList()
        if (pass2Lines.isNotEmpty()) passResults.add(pass2Lines)

        val avgLuma = CardOcrEngine.estimateAverageLuminance(ocrBase)
        val bestConfSoFar = (pass1Lines + pass2Lines).map { it.confidence }.average().takeIf { !it.isNaN() }?.toFloat() ?: 0f
        if (avgLuma < 0.48f || bestConfSoFar < 0.84f || maxOf(pass1Lines.size, pass2Lines.size) < 3) {
            val invBmp = runCatching { CardOcrEngine.createSharpenedContrastBitmap(ocrBase, invert = true) }.getOrNull()
            if (invBmp != null) {
                val pass3Lines = runSingleOcrPass(textClient, invBmp)
                invBmp.recycle()
                if (pass3Lines.isNotEmpty()) passResults.add(pass3Lines)
            }
        }
        runCatching { textClient.close() }

        if (ocrBase !== bitmap) runCatching { ocrBase.recycle() }

        val fusedLinesRaw = CardOcrEngine.fuseMultiPassLines(passResults)
        // Filter out stray OCR hallucinated inside barcode/QR modules or clipped on extreme 2% outer edges
        val fusedLines = fusedLinesRaw.filter { ln ->
            val onExtremeEdge = ln.normRight < 0.025f || ln.normLeft > 0.975f ||
                ln.normBottom < 0.025f || ln.normTop > 0.975f
            if (onExtremeEdge) return@filter false
            val lineBox = Rect(
                (ln.normLeft * srcW).toInt(),
                (ln.normTop * srcH).toInt(),
                (ln.normRight * srcW).toInt(),
                (ln.normBottom * srcH).toInt()
            )
            val lineArea = (lineBox.width() * lineBox.height()).coerceAtLeast(1)
            val insideBarcode = barcodeExcluded.any { bc ->
                val ix = min(lineBox.right, bc.right) - max(lineBox.left, bc.left)
                val iy = min(lineBox.bottom, bc.bottom) - max(lineBox.top, bc.top)
                ix > 0 && iy > 0 && (ix * iy).toFloat() / lineArea > 0.35f
            }
            !insideBarcode
        }
        val textBoxes = fusedLines.map { ln ->
            Rect(
                (ln.normLeft * srcW).toInt().coerceIn(0, srcW),
                (ln.normTop * srcH).toInt().coerceIn(0, srcH),
                (ln.normRight * srcW).toInt().coerceIn(0, srcW),
                (ln.normBottom * srcH).toInt().coerceIn(0, srcH)
            )
        }
        val allExcluded = ArrayList<Rect>(barcodeExcluded.size + textBoxes.size).apply {
            addAll(barcodeExcluded)
            addAll(textBoxes)
        }

        return SingleFaceScan(
            visualLines = fusedLines,
            textBoxes = textBoxes,
            barcode = decodedBarcode,
            barcodeExcludedRects = barcodeExcluded,
            allExcludedRects = allExcluded
        )
    }

    /**
     * Strictly verifies ML Kit barcode detections:
     * 1. Always prefers 2D formats (QR / Data Matrix / Aztec) over 1D formats.
     * 2. NEVER turns a square bounding box (aspect 0.50..1.70) or unknown format into a 1D barcode!
     * 3. Rejects spurious short/narrow 1D false positives (requires wide aspect >= 1.75 & length >= 6).
     */
    private fun selectVerifiedMlBarcode(
        barcodes: List<Barcode>,
        imgW: Int,
        imgH: Int,
        scaleToSrcX: Float,
        scaleToSrcY: Float,
        outExcluded: MutableList<Rect>
    ): DecodedBarcode? {
        if (barcodes.isEmpty()) return null
        val verified = mutableListOf<Pair<DecodedBarcode, Rect?>>()

        for (bc in barcodes) {
            val raw = bc.rawValue?.trim().orEmpty()
            if (raw.isEmpty()) continue
            val box = bc.boundingBox
            val mapped = mapMlKitBarcodeFormatOrNull(bc.format)
            val boxAspect = if (box != null && box.height() > 0) {
                box.width().toFloat() / box.height().toFloat()
            } else -1f

            val resolvedType: BarcodeType = when {
                mapped != null && mapped.is2DSquare -> mapped
                // Guard: if the physical bounding box is square-ish, NEVER convert it into a 1D linear barcode!
                boxAspect in 0.50f..1.70f -> {
                    if (raw.startsWith("http", ignoreCase = true) || raw.length > 28) {
                        BarcodeType.QR_CODE
                    } else {
                        BarcodeType.DATA_MATRIX
                    }
                }
                mapped == BarcodeType.PDF_417 -> BarcodeType.PDF_417
                mapped == BarcodeType.CODE_128 || mapped == BarcodeType.EAN_13 -> {
                    // Validate genuine wide 1D barcode geometry so text/2D noise never becomes a giant 1D barcode!
                    val wideEnough = box == null || (boxAspect >= 1.75f && box.width() >= imgW * 0.16f)
                    if (!wideEnough || raw.length < 6) continue
                    mapped
                }
                else -> continue
            }

            val normCx = if (box != null && imgW > 0) (box.exactCenterX() / imgW).coerceIn(0f, 1f) else 0.5f
            val normCy = if (box != null && imgH > 0) (box.exactCenterY() / imgH).coerceIn(0f, 1f) else 0.5f
            verified.add(DecodedBarcode(rawValue = raw, type = resolvedType, normCenterX = normCx, normCenterY = normCy) to box)
        }

        if (verified.isEmpty()) return null
        // Prioritize 2D square codes first, then PDF417, then verified 1D codes
        val best = verified.sortedBy { (bc, _) ->
            when {
                bc.type.is2DSquare -> 0
                bc.type == BarcodeType.PDF_417 -> 1
                else -> 2
            }
        }.first()

        best.second?.let { r ->
            outExcluded.add(
                Rect(
                    (r.left * scaleToSrcX).toInt(),
                    (r.top * scaleToSrcY).toInt(),
                    (r.right * scaleToSrcX).toInt(),
                    (r.bottom * scaleToSrcY).toInt()
                )
            )
        }
        return best.first
    }

    private fun add2DExclusionRect(
        decoded: DecodedBarcode,
        srcW: Int,
        srcH: Int,
        outExcluded: MutableList<Rect>
    ) {
        val halfW = (srcW * 0.11f).toInt()
        val halfH = (srcH * 0.16f).toInt()
        val cx = (decoded.normCenterX * srcW).toInt()
        val cy = (decoded.normCenterY * srcH).toInt()
        outExcluded.add(
            Rect(
                (cx - halfW).coerceIn(0, srcW),
                (cy - halfH).coerceIn(0, srcH),
                (cx + halfW).coerceIn(0, srcW),
                (cy + halfH).coerceIn(0, srcH)
            )
        )
    }

    /**
     * Detects when an OCR text box in the upper card corners is actually a short stylized colorful
     * brand emblem/wordmark (e.g. red "AAA" in an oval, blue "VISA", gold "AMEX") so we do NOT
     * mask it out during custom symbol extraction!
     */
    private fun isStylizedCornerWordmarkLogo(
        bitmap: Bitmap,
        line: VisualOcrLine,
        rect: Rect
    ): Boolean {
        val clean = line.text.trim()
        if (clean.length !in 2..5) return false
        if (clean.any { it.isDigit() }) return false
        val inUpperCorner = line.normCenterY < 0.36f && (line.normCenterX < 0.34f || line.normCenterX > 0.66f)
        if (!inUpperCorner) return false
        if (rect.width() < 12 || rect.height() < 10) return false

        return runCatching {
            val stepX = (rect.width() / 10).coerceAtLeast(1)
            val stepY = (rect.height() / 8).coerceAtLeast(1)
            val hsv = FloatArray(3)
            var vividCount = 0
            var total = 0
            var y = rect.top.coerceIn(0, bitmap.height - 1)
            val yEnd = rect.bottom.coerceIn(0, bitmap.height - 1)
            val xStart = rect.left.coerceIn(0, bitmap.width - 1)
            val xEnd = rect.right.coerceIn(0, bitmap.width - 1)
            while (y <= yEnd) {
                var x = xStart
                while (x <= xEnd) {
                    val px = bitmap[x, y]
                    Color.RGBToHSV(Color.red(px), Color.green(px), Color.blue(px), hsv)
                    if (hsv[1] >= 0.34f && hsv[2] >= 0.22f) vividCount++
                    total++
                    x += stepX
                }
                y += stepY
            }
            total > 0 && (vividCount.toFloat() / total) >= 0.16f
        }.getOrDefault(false)
    }

    private suspend fun runSingleOcrPass(
        textClient: TextRecognizer,
        bitmap: Bitmap
    ): List<VisualOcrLine> {
        val img = InputImage.fromBitmap(bitmap, 0)
        val result: Text = runCatching { textClient.process(img).awaitOrNull() }.getOrNull() ?: return emptyList()
        val bw = bitmap.width.coerceAtLeast(1).toFloat()
        val bh = bitmap.height.coerceAtLeast(1).toFloat()

        val tokens = mutableListOf<OcrTokenBox>()
        for (block in result.textBlocks) {
            for (line in block.lines) {
                val lineConf = line.confidence.takeIf { it > 0f } ?: 0.72f
                if (line.elements.isNotEmpty()) {
                    for (el in line.elements) {
                        val r = el.boundingBox ?: line.boundingBox ?: continue
                        val txt = el.text.trim()
                        if (txt.isEmpty()) continue
                        val conf = el.confidence.takeIf { it > 0f } ?: lineConf
                        tokens.add(
                            OcrTokenBox(
                                text = txt,
                                normLeft = (r.left / bw).coerceIn(0f, 1f),
                                normTop = (r.top / bh).coerceIn(0f, 1f),
                                normRight = (r.right / bw).coerceIn(0f, 1f),
                                normBottom = (r.bottom / bh).coerceIn(0f, 1f),
                                confidence = conf
                            )
                        )
                    }
                } else {
                    val r = line.boundingBox ?: continue
                    val txt = line.text.trim()
                    if (txt.isNotEmpty()) {
                        tokens.add(
                            OcrTokenBox(
                                text = txt,
                                normLeft = (r.left / bw).coerceIn(0f, 1f),
                                normTop = (r.top / bh).coerceIn(0f, 1f),
                                normRight = (r.right / bw).coerceIn(0f, 1f),
                                normBottom = (r.bottom / bh).coerceIn(0f, 1f),
                                confidence = lineConf
                            )
                        )
                    }
                }
            }
        }
        return CardOcrEngine.reconstructVisualLines(tokens)
    }

    /**
     * Strict multi-signal visual detector for a real physical EMV gold/silver contact chip
     * in the ISO 7816 left-middle region (x: 10%..27%, y: 34%..57%).
     */
    private fun detectPhysicalChipOnFront(bitmap: Bitmap, excludedRects: List<Rect>): Boolean {
        return runCatching {
            val w = bitmap.width.coerceAtLeast(1)
            val h = bitmap.height.coerceAtLeast(1)
            val chipZoneSrc = Rect(
                (w * 0.10f).toInt(),
                (h * 0.34f).toInt(),
                (w * 0.27f).toInt(),
                (h * 0.57f).toInt()
            )
            val chipArea = (chipZoneSrc.width() * chipZoneSrc.height()).coerceAtLeast(1)
            for (r in excludedRects) {
                val inter = Rect(chipZoneSrc)
                if (inter.intersect(r)) {
                    val overlap = (inter.width() * inter.height()).toFloat() / chipArea
                    if (overlap > 0.24f) return false
                }
            }

            val sw = 160
            val sh = 100
            val scaled = bitmap.scale(sw, sh)
            val hsv = FloatArray(3)

            val x0 = (sw * 0.11f).toInt()
            val x1 = (sw * 0.26f).toInt()
            val y0 = (sh * 0.35f).toInt()
            val y1 = (sh * 0.56f).toInt()

            var goldPx = 0
            var silverPx = 0
            var coreR = 0f; var coreG = 0f; var coreB = 0f
            var horizGrooves = 0
            var vertGrooves = 0
            var total = 0

            val lumas = Array(y1 - y0) { FloatArray(x1 - x0) }
            for (y in y0 until y1) {
                for (x in x0 until x1) {
                    val px = scaled[x, y]
                    val r = Color.red(px)
                    val g = Color.green(px)
                    val b = Color.blue(px)
                    coreR += r; coreG += g; coreB += b
                    val luma = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                    lumas[y - y0][x - x0] = luma

                    Color.RGBToHSV(r, g, b, hsv)
                    val isGold = hsv[0] in 28f..58f && hsv[1] in 0.22f..0.74f && hsv[2] in 0.48f..0.94f
                    val isSilver = hsv[1] < 0.14f && hsv[2] in 0.56f..0.86f
                    if (isGold) goldPx++ else if (isSilver) silverPx++
                    total++
                }
            }

            val rows = y1 - y0
            val cols = x1 - x0
            for (ry in 1 until rows - 1) {
                for (cx in 1 until cols - 1) {
                    val center = lumas[ry][cx]
                    val dH = abs(lumas[ry][cx + 1] - lumas[ry][cx - 1])
                    val dV = abs(lumas[ry + 1][cx] - lumas[ry - 1][cx])
                    if (dH > 0.17f && center < 0.66f) horizGrooves++
                    if (dV > 0.17f && center < 0.66f) vertGrooves++
                }
            }

            var ringR = 0f; var ringG = 0f; var ringB = 0f; var ringN = 0
            val rx0 = (x0 - 5).coerceAtLeast(1)
            val rx1 = (x1 + 5).coerceAtMost(sw - 2)
            val ry0 = (y0 - 5).coerceAtLeast(1)
            val ry1 = (y1 + 5).coerceAtMost(sh - 2)
            for (y in ry0 until ry1) {
                for (x in rx0 until rx1) {
                    val insideChip = x in (x0 - 1)..x1 && y in (y0 - 1)..y1
                    if (!insideChip) {
                        val px = scaled[x, y]
                        ringR += Color.red(px)
                        ringG += Color.green(px)
                        ringB += Color.blue(px)
                        ringN++
                    }
                }
            }
            scaled.recycle()

            if (total == 0 || ringN == 0) return false
            coreR /= total; coreG /= total; coreB /= total
            ringR /= ringN; ringG /= ringN; ringB /= ringN

            val rMean = (coreR + ringR) * 0.5f
            val dr = coreR - ringR
            val dg = coreG - ringG
            val db = coreB - ringB
            val borderColorDelta = sqrt((2f + rMean / 256f) * dr * dr + 4f * dg * dg + (2f + (255f - rMean) / 256f) * db * db)

            val goldRatio = goldPx.toFloat() / total
            val silverRatio = silverPx.toFloat() / total
            val metallicRatio = goldRatio + silverRatio
            val innerArea = ((rows - 2) * (cols - 2)).coerceAtLeast(1)
            val hGrooveRatio = horizGrooves.toFloat() / innerArea
            val vGrooveRatio = vertGrooves.toFloat() / innerArea

            val hasContactGrooves = hGrooveRatio >= 0.045f && vGrooveRatio >= 0.045f
            val hasMetallicSurface = (goldRatio >= 0.44f && borderColorDelta >= 38f) ||
                (metallicRatio >= 0.56f && borderColorDelta >= 52f)

            hasMetallicSurface && hasContactGrooves
        }.getOrDefault(false)
    }

    /**
     * Detects a dark horizontal magnetic stripe band across the top third of a card back,
     * requiring clear brightness contrast against the lower card back so all-black cards don't false-positive.
     */
    private fun detectMagstripeOnBack(bitmap: Bitmap): Boolean {
        return runCatching {
            val scaled = bitmap.scale(120, 76)
            var darkRows = 0
            var stripeLumaSum = 0f
            var stripeCount = 0
            val yStart = (scaled.height * 0.08f).toInt()
            val yEnd = (scaled.height * 0.34f).toInt()
            val xStart = (scaled.width * 0.10f).toInt()
            val xEnd = (scaled.width * 0.90f).toInt()

            for (y in yStart until yEnd) {
                var darkPx = 0
                val rowWidth = (xEnd - xStart).coerceAtLeast(1)
                for (x in xStart until xEnd) {
                    val px = scaled[x, y]
                    val luma = (0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)) / 255f
                    if (luma < 0.21f) {
                        darkPx++
                        stripeLumaSum += luma
                        stripeCount++
                    }
                }
                if (darkPx.toFloat() / rowWidth > 0.80f) {
                    darkRows++
                }
            }

            var lowerLumaSum = 0f
            var lowerCount = 0
            for (y in (scaled.height * 0.44f).toInt() until (scaled.height * 0.84f).toInt()) {
                for (x in xStart until xEnd) {
                    val px = scaled[x, y]
                    lowerLumaSum += (0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)) / 255f
                    lowerCount++
                }
            }
            scaled.recycle()

            if (darkRows < 5 || stripeCount == 0 || lowerCount == 0) return false
            val stripeMean = stripeLumaSum / stripeCount
            val lowerMean = lowerLumaSum / lowerCount
            (lowerMean - stripeMean) > 0.16f
        }.getOrDefault(false)
    }

    private fun ensureSoftwareArgb(source: Bitmap): Bitmap {
        return if (source.config != Bitmap.Config.ARGB_8888) {
            source.copy(Bitmap.Config.ARGB_8888, false) ?: source
        } else {
            source
        }
    }

    internal fun mapMlKitBarcodeFormatOrNull(format: Int): BarcodeType? = when (format) {
        Barcode.FORMAT_QR_CODE -> BarcodeType.QR_CODE
        Barcode.FORMAT_DATA_MATRIX -> BarcodeType.DATA_MATRIX
        Barcode.FORMAT_AZTEC -> BarcodeType.AZTEC
        Barcode.FORMAT_PDF417 -> BarcodeType.PDF_417
        Barcode.FORMAT_EAN_13, Barcode.FORMAT_UPC_A -> BarcodeType.EAN_13
        Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39 -> BarcodeType.CODE_128
        else -> null
    }
}
