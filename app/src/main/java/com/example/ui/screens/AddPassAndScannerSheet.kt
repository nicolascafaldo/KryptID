package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AssetDesignCatalog
import com.example.data.model.AssetType
import com.example.data.model.BarcodeType
import com.example.data.model.CardAnchorBox
import com.example.data.model.CardColorLayout
import com.example.data.model.CardFontStyle
import com.example.data.model.CardTextPlacement
import com.example.data.model.HoloSkinStyle
import com.example.data.model.PassCategory
import com.example.data.model.PatternMotif
import com.example.data.model.ShortcutTarget
import com.example.data.model.WalletPass
import com.example.ui.components.CyberGridBackdrop
import com.example.ui.components.Interactive3DCardStage
import com.example.ui.components.rememberCard3DRotationController
import com.example.ui.theme.LightInk
import com.example.ui.theme.MarathonVolt
import com.example.util.ClonedCardData

private enum class AddCardStep {
    CAPTURE_FRONT,
    CAPTURE_BACK,
    ANALYZING,
    PREVIEW_3D,
    REVIEW_EDIT
}

private enum class ReviewSubMenu(val title: String, val icon: ImageVector) {
    CARD_INFO("Card Information", Icons.Filled.Badge),
    CODES("QR & Barcodes", Icons.Filled.QrCode2),
    HARDWARE("Physical Hardware", Icons.Filled.Memory),
    LOOK_SYMBOL("Style & Flat Symbol", Icons.Filled.Palette)
}

/**
 * Guided Add Card Flow:
 * 1. Full-screen Front photo capture (`CAPTURE_FRONT`)
 * 2. Full-screen Back photo capture (`CAPTURE_BACK`, or skip back)
 * 3. Offline ML Kit OCR + multi-pass QR/Barcode + strict visual Chip/Magstripe + 100-Style matching (`ANALYZING`)
 * 4. Interactive rotatable 3D Generated Card Preview (`PREVIEW_3D`)
 * 5. Clean Separate-Menu Review & Edit workspace (`REVIEW_EDIT`) with zero forced encryption
 */
@Composable
fun AddPassAndScannerOverlay(
    onClose: () -> Unit,
    onSavePass: (WalletPass) -> Unit,
    onCloneCardFromFrontAndBack: (Bitmap, Bitmap?, (ClonedCardData?) -> Unit) -> Unit,
    @Suppress("UNUSED_PARAMETER") onCloneCardFromFrontAndBackUris: (Uri, Uri?, (ClonedCardData?) -> Unit) -> Unit,
    onImportPassFile: (Uri) -> Unit,
    onCloneCardFromFrontAndBackFrames: ((List<Bitmap>, List<Bitmap>, (ClonedCardData?) -> Unit) -> Unit)? = null
) {
    var step by remember { mutableStateOf(AddCardStep.CAPTURE_FRONT) }
    var frontFrames by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var backFrames by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var scanSummary by remember { mutableStateOf<String?>(null) }

    // Extracted / Editable Real Card Info
    var title by remember { mutableStateOf("") }
    var issuer by remember { mutableStateOf("") }
    var subtitle by remember { mutableStateOf("") }
    var cardNumber by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(PassCategory.LOYALTY_GIFT) }
    var hasChip by remember { mutableStateOf(false) }
    var hasMagstripe by remember { mutableStateOf(false) }
    var shortcutTarget by remember { mutableStateOf(ShortcutTarget.NONE) }

    var barcodeType by remember { mutableStateOf(BarcodeType.NONE) }
    var barcodeValue by remember { mutableStateOf("") }
    var backBarcodeType by remember { mutableStateOf(BarcodeType.NONE) }
    var backBarcodeValue by remember { mutableStateOf("") }

    var field1Label by remember { mutableStateOf("") }
    var field1Value by remember { mutableStateOf("") }
    var field2Label by remember { mutableStateOf("") }
    var field2Value by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var backNotes by remember { mutableStateOf("") }

    var primaryHex by remember { mutableLongStateOf(0xFFC8FF00) }
    var secondaryHex by remember { mutableLongStateOf(0xFF14171F) }
    var accentHex by remember { mutableLongStateOf(0xFF0057FF) }
    var skinStyle by remember { mutableStateOf(HoloSkinStyle.CIRCUIT_PRISM) }
    var colorLayout by remember { mutableStateOf(CardColorLayout.TRI_STRIPE) }
    var styleId by remember { mutableIntStateOf(0) }
    var formFactorIndex by remember { mutableIntStateOf(0) }
    var patternMotif by remember { mutableStateOf(PatternMotif.CIRCUIT_TRACES) }
    var fontStyle by remember { mutableStateOf(CardFontStyle.AUDIOWIDE) }
    var customFrontText by remember { mutableStateOf("") }
    var customBackText by remember { mutableStateOf("") }
    var extractedSymbolData by remember { mutableStateOf("") }
    var extractedSymbolLabel by remember { mutableStateOf("") }
    var symbolPosX by remember { mutableFloatStateOf(0.16f) }
    var symbolPosY by remember { mutableFloatStateOf(0.17f) }
    var symbolScale by remember { mutableFloatStateOf(0.22f) }
    var useCustomSymbol by remember { mutableStateOf(true) }
    var dbMatchedBrand by remember { mutableStateOf("") }
    var dbRibbonStyle by remember { mutableStateOf("") }
    var dbIssuerPlacement by remember { mutableStateOf("") }
    var dbSymbolStyle by remember { mutableStateOf("") }

    // 4-Stage CV / LiteRT / Layered PBR Pipeline Data
    var frontArtworkPath by remember { mutableStateOf("") }
    var backArtworkPath by remember { mutableStateOf("") }
    var frontTextBlocks by remember { mutableStateOf<List<CardTextPlacement>>(emptyList()) }
    var backTextBlocks by remember { mutableStateOf<List<CardTextPlacement>>(emptyList()) }
    var frontAnchors by remember { mutableStateOf<List<CardAnchorBox>>(emptyList()) }
    var backAnchors by remember { mutableStateOf<List<CardAnchorBox>>(emptyList()) }
    var detectedNetwork by remember { mutableStateOf("") }
    var useInpaintedArtwork by remember { mutableStateOf(true) }

    fun recycleBitmapList(list: List<Bitmap>) {
        list.forEach { runCatching { if (!it.isRecycled) it.recycle() } }
    }

    fun recycleBitmaps() {
        recycleBitmapList(frontFrames)
        recycleBitmapList(backFrames)
        frontFrames = emptyList()
        backFrames = emptyList()
    }

    DisposableEffect(Unit) {
        onDispose { recycleBitmaps() }
    }

    val passFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportPassFile(uri)
            recycleBitmaps()
            onClose()
        }
    }

    fun applyClonedData(cloned: ClonedCardData) {
        title = cloned.title
        issuer = cloned.issuer
        subtitle = cloned.subtitle
        cardNumber = cloned.detectedNumber
        category = cloned.suggestedCategory
        hasChip = cloned.hasChip
        hasMagstripe = cloned.hasMagstripe

        barcodeType = cloned.barcodeType
        barcodeValue = cloned.barcodeValue
        backBarcodeType = cloned.backBarcodeType
        backBarcodeValue = cloned.backBarcodeValue

        val extraFields = cloned.fields.entries
            .filterNot {
                it.key.equals("CARD NO", ignoreCase = true) ||
                    it.key.equals("CARD / ID #", ignoreCase = true) ||
                    it.key.equals("MEMBER ID", ignoreCase = true)
            }
            .toList()
        field1Label = extraFields.getOrNull(0)?.key.orEmpty()
        field1Value = extraFields.getOrNull(0)?.value.orEmpty()
        field2Label = extraFields.getOrNull(1)?.key.orEmpty()
        field2Value = extraFields.getOrNull(1)?.value.orEmpty()

        notes = cloned.rawFrontOcrLines.take(8).joinToString("\n")
        backNotes = cloned.rawBackOcrLines.take(10).joinToString("\n")

        primaryHex = cloned.skin.primaryHex
        secondaryHex = cloned.skin.secondaryHex
        accentHex = cloned.skin.accentHex
        skinStyle = cloned.skin.suggestedStyle
        colorLayout = cloned.colorLayout
        styleId = cloned.matchedStyleId
        formFactorIndex = cloned.matchedFormFactorIndex
        patternMotif = cloned.matchedMotif
        fontStyle = cloned.matchedFontStyle
        customFrontText = cloned.customFrontText
        customBackText = cloned.customBackText
        extractedSymbolData = cloned.customSymbolData
        extractedSymbolLabel = cloned.customSymbolLabel
        symbolPosX = cloned.customSymbolPosX
        symbolPosY = cloned.customSymbolPosY
        symbolScale = cloned.customSymbolScale
        useCustomSymbol = cloned.customSymbolData.isNotBlank()
        dbMatchedBrand = cloned.dbMatchedBrand
        dbRibbonStyle = cloned.dbRibbonStyle
        dbIssuerPlacement = cloned.dbIssuerPlacement
        dbSymbolStyle = cloned.dbSymbolStyle
        frontArtworkPath = cloned.frontArtworkPath
        backArtworkPath = cloned.backArtworkPath
        frontTextBlocks = cloned.frontTextBlocks
        backTextBlocks = cloned.backTextBlocks
        frontAnchors = cloned.frontAnchors
        backAnchors = cloned.backAnchors
        detectedNetwork = cloned.detectedNetwork
        useInpaintedArtwork = cloned.useInpaintedArtwork && cloned.frontArtworkPath.isNotBlank()
        scanSummary = cloned.summaryMessage
    }

    fun startAnalysis(fronts: List<Bitmap>, backs: List<Bitmap>) {
        if (fronts.isEmpty()) return
        step = AddCardStep.ANALYZING
        val callback: (ClonedCardData?) -> Unit = { cloned ->
            if (cloned != null) {
                applyClonedData(cloned)
            } else {
                scanSummary = "No text or barcode detected — you can enter card details manually."
            }
            step = AddCardStep.PREVIEW_3D
        }
        if (onCloneCardFromFrontAndBackFrames != null) {
            onCloneCardFromFrontAndBackFrames(fronts, backs, callback)
        } else {
            onCloneCardFromFrontAndBack(fronts.first(), backs.firstOrNull(), callback)
        }
    }

    fun buildCurrentPass(): WalletPass {
        val finalFields = linkedMapOf<String, String>()
        if (cardNumber.isNotBlank()) finalFields["CARD NO"] = cardNumber.trim()
        if (field1Label.isNotBlank() && field1Value.isNotBlank()) {
            finalFields[field1Label.trim()] = field1Value.trim()
        }
        if (field2Label.isNotBlank() && field2Value.isNotBlank()) {
            finalFields[field2Label.trim()] = field2Value.trim()
        }
        val effectiveTitle = title.trim().ifBlank { issuer.trim().ifBlank { "Untitled Card" } }
        val effectiveIssuer = issuer.trim()

        return WalletPass(
            title = effectiveTitle,
            issuer = effectiveIssuer,
            subtitle = subtitle.trim(),
            category = category,
            hasChip = hasChip,
            hasMagstripe = hasMagstripe,
            isNfcEnabled = false, // Never force NFC tokenization / encryption onto scanned physical cards!
            shortcutTarget = if (category == PassCategory.WALLET_SHORTCUT) {
                if (shortcutTarget == ShortcutTarget.NONE) ShortcutTarget.GOOGLE_WALLET else shortcutTarget
            } else ShortcutTarget.NONE,
            barcodeType = if (barcodeValue.isBlank()) BarcodeType.NONE else barcodeType,
            barcodeValue = barcodeValue.trim(),
            backBarcodeType = if (backBarcodeValue.isBlank()) BarcodeType.NONE else backBarcodeType,
            backBarcodeValue = backBarcodeValue.trim(),
            fields = finalFields,
            notes = notes.trim(),
            backNotes = backNotes.trim(),
            primaryHex = primaryHex,
            secondaryHex = secondaryHex,
            accentHex = accentHex,
            skinStyle = skinStyle,
            colorLayout = colorLayout,
            customSymbolData = if (useCustomSymbol) extractedSymbolData else "",
            customSymbolLabel = if (useCustomSymbol) extractedSymbolLabel else "",
            symbolPosX = symbolPosX,
            symbolPosY = symbolPosY,
            symbolScale = symbolScale,
            assetType = AssetType.CARD,
            formFactorIndex = formFactorIndex,
            styleId = styleId,
            patternMotif = patternMotif,
            fontStyle = fontStyle,
            customFrontText = customFrontText.trim(),
            customBackText = customBackText.trim(),
            dbMatchedBrand = dbMatchedBrand,
            dbRibbonStyle = dbRibbonStyle,
            dbIssuerPlacement = dbIssuerPlacement,
            dbSymbolStyle = dbSymbolStyle,
            frontArtworkPath = frontArtworkPath,
            backArtworkPath = backArtworkPath,
            frontTextBlocks = frontTextBlocks,
            backTextBlocks = backTextBlocks,
            frontAnchors = frontAnchors,
            backAnchors = backAnchors,
            detectedNetwork = detectedNetwork,
            useInpaintedArtwork = useInpaintedArtwork && frontArtworkPath.isNotBlank()
        )
    }

    BackHandler(enabled = step != AddCardStep.REVIEW_EDIT) {
        when (step) {
            AddCardStep.CAPTURE_FRONT -> {
                recycleBitmaps()
                onClose()
            }
            AddCardStep.CAPTURE_BACK -> {
                recycleBitmapList(frontFrames)
                frontFrames = emptyList()
                step = AddCardStep.CAPTURE_FRONT
            }
            AddCardStep.ANALYZING -> Unit
            AddCardStep.PREVIEW_3D -> {
                recycleBitmaps()
                step = AddCardStep.CAPTURE_FRONT
            }
            AddCardStep.REVIEW_EDIT -> Unit
        }
    }

    when (step) {
        AddCardStep.CAPTURE_FRONT -> {
            CardCaptureCameraStage(
                isCapturingBack = false,
                onCapturedBitmap = { bmp ->
                    recycleBitmapList(frontFrames)
                    frontFrames = listOf(bmp)
                    step = AddCardStep.CAPTURE_BACK
                },
                onCapturedFrames = { frames ->
                    recycleBitmapList(frontFrames)
                    frontFrames = frames
                    step = AddCardStep.CAPTURE_BACK
                },
                onSkipBack = {},
                onRetakeFront = {},
                onManualEntry = {
                    recycleBitmaps()
                    step = AddCardStep.REVIEW_EDIT
                },
                onImportFile = {
                    passFilePicker.launch(arrayOf("*/*"))
                },
                onCancel = {
                    recycleBitmaps()
                    onClose()
                }
            )
        }

        AddCardStep.CAPTURE_BACK -> {
            CardCaptureCameraStage(
                isCapturingBack = true,
                onCapturedBitmap = { bmp ->
                    recycleBitmapList(backFrames)
                    backFrames = listOf(bmp)
                    if (frontFrames.isNotEmpty()) {
                        startAnalysis(frontFrames, listOf(bmp))
                    } else {
                        step = AddCardStep.CAPTURE_FRONT
                    }
                },
                onCapturedFrames = { frames ->
                    recycleBitmapList(backFrames)
                    backFrames = frames
                    if (frontFrames.isNotEmpty()) {
                        startAnalysis(frontFrames, frames)
                    } else {
                        step = AddCardStep.CAPTURE_FRONT
                    }
                },
                onSkipBack = {
                    if (frontFrames.isNotEmpty()) {
                        startAnalysis(frontFrames, emptyList())
                    } else {
                        step = AddCardStep.CAPTURE_FRONT
                    }
                },
                onRetakeFront = {
                    recycleBitmaps()
                    step = AddCardStep.CAPTURE_FRONT
                },
                onManualEntry = {
                    recycleBitmaps()
                    step = AddCardStep.REVIEW_EDIT
                },
                onImportFile = {
                    passFilePicker.launch(arrayOf("*/*"))
                },
                onCancel = {
                    recycleBitmaps()
                    onClose()
                }
            )
        }

        AddCardStep.ANALYZING -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center
            ) {
                CyberGridBackdrop()
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.padding(32.dp)
                ) {
                    CircularProgressIndicator(
                        color = MarathonVolt,
                        strokeWidth = 4.dp,
                        modifier = Modifier.size(52.dp)
                    )
                    Text(
                        text = "BUILDING 3D PBR CARD MODEL",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Unwarping geometry, locating text/chip/logos with ML Kit & EfficientDet, inpainting clean artwork with MI-GAN & baking PBR maps offline...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        AddCardStep.PREVIEW_3D -> {
            Generated3DCardPreviewStep(
                pass = buildCurrentPass(),
                scanSummary = scanSummary,
                onAccept = { step = AddCardStep.REVIEW_EDIT },
                onRetake = {
                    recycleBitmaps()
                    step = AddCardStep.CAPTURE_FRONT
                },
                onCancel = {
                    recycleBitmaps()
                    onClose()
                }
            )
        }

        AddCardStep.REVIEW_EDIT -> {
            CardReviewAndEditStep(
                previewPass = buildCurrentPass(),
                title = title,
                onTitleChange = { title = it },
                issuer = issuer,
                onIssuerChange = { issuer = it },
                subtitle = subtitle,
                onSubtitleChange = { subtitle = it },
                cardNumber = cardNumber,
                onCardNumberChange = { cardNumber = it },
                category = category,
                onCategoryChange = { category = it },
                hasChip = hasChip,
                onHasChipChange = { hasChip = it },
                hasMagstripe = hasMagstripe,
                onHasMagstripeChange = { hasMagstripe = it },
                barcodeType = barcodeType,
                onBarcodeTypeChange = { barcodeType = it },
                barcodeValue = barcodeValue,
                onBarcodeValueChange = { barcodeValue = it },
                backBarcodeType = backBarcodeType,
                onBackBarcodeTypeChange = { backBarcodeType = it },
                backBarcodeValue = backBarcodeValue,
                onBackBarcodeValueChange = { backBarcodeValue = it },
                field1Label = field1Label,
                onField1LabelChange = { field1Label = it },
                field1Value = field1Value,
                onField1ValueChange = { field1Value = it },
                field2Label = field2Label,
                onField2LabelChange = { field2Label = it },
                field2Value = field2Value,
                onField2ValueChange = { field2Value = it },
                notes = notes,
                onNotesChange = { notes = it },
                backNotes = backNotes,
                onBackNotesChange = { backNotes = it },
                colorLayout = colorLayout,
                styleId = styleId,
                formFactorIndex = formFactorIndex,
                onStyleSelected = { spec ->
                    styleId = spec.id
                    primaryHex = spec.primaryHex
                    secondaryHex = spec.secondaryHex
                    accentHex = spec.accentHex
                    colorLayout = spec.colorLayout
                    patternMotif = spec.motif
                    fontStyle = spec.fontStyle
                },
                onFormFactorChange = { formFactorIndex = it },
                onSelectColorLayout = { colorLayout = it },
                extractedSymbolData = extractedSymbolData,
                extractedSymbolLabel = extractedSymbolLabel,
                useCustomSymbol = useCustomSymbol,
                onUseCustomSymbolChange = { useCustomSymbol = it },
                hasInpaintedArtwork = frontArtworkPath.isNotBlank(),
                useInpaintedArtwork = useInpaintedArtwork,
                onUseInpaintedArtworkChange = { useInpaintedArtwork = it },
                onBackToPreview = { step = AddCardStep.PREVIEW_3D },
                onSave = {
                    onSavePass(buildCurrentPass())
                    recycleBitmaps()
                    onClose()
                },
                onCancel = {
                    recycleBitmaps()
                    onClose()
                }
            )
        }
    }
}

@Composable
private fun Generated3DCardPreviewStep(
    pass: WalletPass,
    scanSummary: String?,
    onAccept: () -> Unit,
    onRetake: () -> Unit,
    onCancel: () -> Unit
) {
    val rotationController = rememberCard3DRotationController()
    val showingBack = rotationController.isShowingBack

    Box(modifier = Modifier.fillMaxSize()) {
        CyberGridBackdrop()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MarathonVolt,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(2.dp, LightInk)
                ) {
                    Text(
                        text = "3D CARD PREVIEW",
                        style = MaterialTheme.typography.labelLarge,
                        color = LightInk,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }

                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.testTag("preview_cancel_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Cancel Adding Card",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Interactive3DCardStage(
                    pass = pass,
                    controller = rotationController,
                    modifier = Modifier
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                        .testTag("preview_3d_card_stage")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (showingBack) "BACK · DRAG TO INSPECT" else "FRONT · DRAG TO INSPECT",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { rotationController.animateFlipFrontBack() },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("preview_flip_button")
                    ) {
                        Icon(Icons.Filled.Flip, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (showingBack) "VIEW FRONT" else "FLIP BACK", style = MaterialTheme.typography.labelMedium)
                    }
                }

                // Visual 3-Color Extracted Swatch Bar + Layout
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(pass.primaryHex, pass.secondaryHex, pass.accentHex).forEach { hex ->
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(2.dp, LightInk, CircleShape)
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(7.dp),
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text(
                            text = pass.colorLayout.displayName.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                val matchedStyleSpec = remember(pass.styleId) {
                    AssetDesignCatalog.styleFor(AssetType.CARD, pass.styleId)
                }
                val matchedFormSpec = remember(pass.formFactorIndex) {
                    AssetDesignCatalog.formFactorFor(AssetType.CARD, pass.formFactorIndex)
                }
                // Only display badges for features ACTUALLY present on this card
                val badges = buildList {
                    add("${matchedStyleSpec.name.uppercase()} (#${pass.styleId + 1})")
                    add(matchedFormSpec.name.uppercase())
                    if (pass.customSymbolData.isNotBlank()) add(pass.customSymbolLabel.ifBlank { "FLAT SYMBOL" }.uppercase())
                    if (pass.hasChip) add("EMV CHIP")
                    if (pass.hasMagstripe) add("MAGSTRIPE")
                    if (pass.barcodeType != BarcodeType.NONE && pass.barcodeValue.isNotBlank()) {
                        add("FRONT ${pass.barcodeType.displayName.uppercase()}")
                    }
                    if (pass.backBarcodeType != BarcodeType.NONE && pass.backBarcodeValue.isNotBlank()) {
                        add("BACK ${pass.backBarcodeType.displayName.uppercase()}")
                    }
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    items(badges) { badge ->
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                if (!scanSummary.isNullOrBlank()) {
                    Text(
                        text = scanSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onRetake,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .testTag("preview_retake_button")
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("RETAKE", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = onAccept,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MarathonVolt,
                        contentColor = LightInk
                    ),
                    modifier = Modifier
                        .weight(1.25f)
                        .height(54.dp)
                        .testTag("preview_accept_button")
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("CONTINUE", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}

@Composable
private fun CardReviewAndEditStep(
    previewPass: WalletPass,
    title: String,
    onTitleChange: (String) -> Unit,
    issuer: String,
    onIssuerChange: (String) -> Unit,
    subtitle: String,
    onSubtitleChange: (String) -> Unit,
    cardNumber: String,
    onCardNumberChange: (String) -> Unit,
    category: PassCategory,
    onCategoryChange: (PassCategory) -> Unit,
    hasChip: Boolean,
    onHasChipChange: (Boolean) -> Unit,
    hasMagstripe: Boolean,
    onHasMagstripeChange: (Boolean) -> Unit,
    barcodeType: BarcodeType,
    onBarcodeTypeChange: (BarcodeType) -> Unit,
    barcodeValue: String,
    onBarcodeValueChange: (String) -> Unit,
    backBarcodeType: BarcodeType,
    onBackBarcodeTypeChange: (BarcodeType) -> Unit,
    backBarcodeValue: String,
    onBackBarcodeValueChange: (String) -> Unit,
    field1Label: String,
    onField1LabelChange: (String) -> Unit,
    field1Value: String,
    onField1ValueChange: (String) -> Unit,
    field2Label: String,
    onField2LabelChange: (String) -> Unit,
    field2Value: String,
    onField2ValueChange: (String) -> Unit,
    notes: String,
    onNotesChange: (String) -> Unit,
    backNotes: String,
    onBackNotesChange: (String) -> Unit,
    colorLayout: CardColorLayout,
    styleId: Int,
    formFactorIndex: Int,
    onStyleSelected: (com.example.data.model.AssetStyleSpec) -> Unit,
    onFormFactorChange: (Int) -> Unit,
    onSelectColorLayout: (CardColorLayout) -> Unit,
    extractedSymbolData: String,
    extractedSymbolLabel: String,
    useCustomSymbol: Boolean,
    onUseCustomSymbolChange: (Boolean) -> Unit,
    hasInpaintedArtwork: Boolean = false,
    useInpaintedArtwork: Boolean = false,
    onUseInpaintedArtworkChange: (Boolean) -> Unit = {},
    onBackToPreview: () -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit
) {
    var activeSubMenu by remember { mutableStateOf<ReviewSubMenu?>(null) }
    val rotationController = rememberCard3DRotationController()
    val showingBack = rotationController.isShowingBack

    BackHandler {
        if (activeSubMenu != null) {
            activeSubMenu = null
        } else {
            onBackToPreview()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        CyberGridBackdrop()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
        ) {
            // Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val sub = activeSubMenu
                if (sub != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(
                            onClick = { activeSubMenu = null },
                            modifier = Modifier.testTag("review_submenu_back")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Review Menu")
                        }
                        Text(
                            text = sub.title.uppercase(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Text(
                        text = "REVIEW CARD",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.testTag("edit_top_cancel_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Cancel Adding Card",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            // Live Compact 3D Preview + Flip
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .padding(horizontal = 16.dp)
            ) {
                Interactive3DCardStage(
                    pass = previewPass,
                    controller = rotationController,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.End
            ) {
                OutlinedButton(
                    onClick = { rotationController.animateFlipFrontBack() },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("edit_flip_preview_button")
                ) {
                    Icon(Icons.Filled.Flip, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (showingBack) "VIEW FRONT" else "VIEW BACK", style = MaterialTheme.typography.labelMedium)
                }
            }

            // Clean Separate-Menu Content Area
            AnimatedContent(
                targetState = activeSubMenu,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "review_submenu_transition",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { sub ->
                when (sub) {
                    null -> {
                        val codesSummary = buildList {
                            if (barcodeType != BarcodeType.NONE && barcodeValue.isNotBlank()) add("Front ${barcodeType.displayName}")
                            if (backBarcodeType != BarcodeType.NONE && backBarcodeValue.isNotBlank()) add("Back ${backBarcodeType.displayName}")
                        }.joinToString(" · ").ifBlank { "None detected" }

                        val hwSummary = buildList {
                            if (hasChip) add("EMV Chip")
                            if (hasMagstripe) add("Magstripe")
                        }.joinToString(" · ").ifBlank { "No chip or magstripe" }

                        val styleSpec = AssetDesignCatalog.styleFor(AssetType.CARD, styleId)
                        val formSpec = AssetDesignCatalog.formFactorFor(AssetType.CARD, formFactorIndex)

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ReviewMenuTile(
                                title = ReviewSubMenu.CARD_INFO.title,
                                subtitle = listOf(issuer, title, cardNumber).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Tap to add card details" },
                                icon = ReviewSubMenu.CARD_INFO.icon,
                                testTag = "review_menu_info",
                                onClick = { activeSubMenu = ReviewSubMenu.CARD_INFO }
                            )
                            ReviewMenuTile(
                                title = ReviewSubMenu.CODES.title,
                                subtitle = codesSummary,
                                icon = ReviewSubMenu.CODES.icon,
                                testTag = "review_menu_codes",
                                onClick = { activeSubMenu = ReviewSubMenu.CODES }
                            )
                            ReviewMenuTile(
                                title = ReviewSubMenu.HARDWARE.title,
                                subtitle = hwSummary,
                                icon = ReviewSubMenu.HARDWARE.icon,
                                testTag = "review_menu_hardware",
                                onClick = { activeSubMenu = ReviewSubMenu.HARDWARE }
                            )
                            ReviewMenuTile(
                                title = ReviewSubMenu.LOOK_SYMBOL.title,
                                subtitle = "#${styleId + 1} ${styleSpec.name} · ${formSpec.name}",
                                icon = ReviewSubMenu.LOOK_SYMBOL.icon,
                                testTag = "review_menu_look",
                                onClick = { activeSubMenu = ReviewSubMenu.LOOK_SYMBOL }
                            )
                        }
                    }

                    ReviewSubMenu.CARD_INFO -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = title,
                                onValueChange = onTitleChange,
                                label = { Text("Card Name / Title") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("edit_title_input")
                            )
                            OutlinedTextField(
                                value = issuer,
                                onValueChange = onIssuerChange,
                                label = { Text("Issuer / Brand") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("edit_issuer_input")
                            )
                            OutlinedTextField(
                                value = cardNumber,
                                onValueChange = onCardNumberChange,
                                label = { Text("Card / Member Number") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("edit_card_number_input")
                            )
                            OutlinedTextField(
                                value = subtitle,
                                onValueChange = onSubtitleChange,
                                label = { Text("Subtitle / Holder / Tier") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("edit_subtitle_input")
                            )

                            Text(
                                text = "CATEGORY",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PassCategory.entries.forEach { cat ->
                                    FilterChip(
                                        selected = category == cat,
                                        onClick = { onCategoryChange(cat) },
                                        label = { Text(cat.shortLabel, style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.height(48.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = field1Label,
                                    onValueChange = onField1LabelChange,
                                    label = { Text("Field 1") },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.45f)
                                )
                                OutlinedTextField(
                                    value = field1Value,
                                    onValueChange = onField1ValueChange,
                                    label = { Text("Value") },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.55f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = field2Label,
                                    onValueChange = onField2LabelChange,
                                    label = { Text("Field 2") },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.45f)
                                )
                                OutlinedTextField(
                                    value = field2Value,
                                    onValueChange = onField2ValueChange,
                                    label = { Text("Value") },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.55f)
                                )
                            }
                            OutlinedTextField(
                                value = notes,
                                onValueChange = onNotesChange,
                                label = { Text("Front Notes") },
                                minLines = 2,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("edit_front_notes_input")
                            )
                            OutlinedTextField(
                                value = backNotes,
                                onValueChange = onBackNotesChange,
                                label = { Text("Back Notes") },
                                minLines = 2,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("edit_back_notes_input")
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }

                    ReviewSubMenu.CODES -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "FRONT QR / BARCODE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                            BarcodeTypePickerRow(
                                selected = barcodeType,
                                onSelect = {
                                    onBarcodeTypeChange(it)
                                    if (it == BarcodeType.NONE) onBarcodeValueChange("")
                                },
                                tagPrefix = "front_bc"
                            )
                            if (barcodeType != BarcodeType.NONE) {
                                OutlinedTextField(
                                    value = barcodeValue,
                                    onValueChange = onBarcodeValueChange,
                                    label = { Text("Front ${barcodeType.displayName} Value") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("edit_front_barcode_input")
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "BACK QR / BARCODE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                            BarcodeTypePickerRow(
                                selected = backBarcodeType,
                                onSelect = {
                                    onBackBarcodeTypeChange(it)
                                    if (it == BarcodeType.NONE) onBackBarcodeValueChange("")
                                },
                                tagPrefix = "back_bc"
                            )
                            if (backBarcodeType != BarcodeType.NONE) {
                                OutlinedTextField(
                                    value = backBarcodeValue,
                                    onValueChange = onBackBarcodeValueChange,
                                    label = { Text("Back ${backBarcodeType.displayName} Value") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("edit_back_barcode_input")
                                )
                            }
                        }
                    }

                    ReviewSubMenu.HARDWARE -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            FeatureToggleRow(
                                label = "Physical Smart Chip on Front",
                                subtitle = "Enable only if your physical card has a metallic EMV chip",
                                checked = hasChip,
                                onCheckedChange = onHasChipChange,
                                tag = "toggle_has_chip"
                            )
                            FeatureToggleRow(
                                label = "Magnetic Stripe on Back",
                                subtitle = "Enable only if your physical card has a dark magstripe",
                                checked = hasMagstripe,
                                onCheckedChange = onHasMagstripeChange,
                                tag = "toggle_has_magstripe"
                            )
                        }
                    }

                    ReviewSubMenu.LOOK_SYMBOL -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (hasInpaintedArtwork) {
                                FeatureToggleRow(
                                    label = "Scanned Card Artwork (MI-GAN)",
                                    subtitle = "Use exact inpainted card background with layered PBR text & decals",
                                    checked = useInpaintedArtwork,
                                    onCheckedChange = onUseInpaintedArtworkChange,
                                    tag = "toggle_inpainted_artwork"
                                )
                            }
                            if (extractedSymbolData.isNotBlank()) {
                                FeatureToggleRow(
                                    label = "Show Flat Card Symbol",
                                    subtitle = extractedSymbolLabel.ifBlank { "Extracted flat card emblem" },
                                    checked = useCustomSymbol,
                                    onCheckedChange = onUseCustomSymbolChange,
                                    tag = "toggle_custom_symbol"
                                )
                            }

                            Text(
                                text = "COLOR LAYOUT",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(CardColorLayout.entries) { layout ->
                                    FilterChip(
                                        selected = colorLayout == layout,
                                        onClick = { onSelectColorLayout(layout) },
                                        label = { Text(layout.displayName, style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.height(48.dp)
                                    )
                                }
                            }

                            Text(
                                text = "3D CARD SHAPE (10)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(AssetDesignCatalog.formFactorsFor(AssetType.CARD)) { ff ->
                                    FilterChip(
                                        selected = formFactorIndex == ff.index,
                                        onClick = { onFormFactorChange(ff.index) },
                                        label = { Text("${ff.index + 1}. ${ff.name}", style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.height(48.dp)
                                    )
                                }
                            }

                            Text(
                                text = "STYLE PRESETS (100)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(AssetDesignCatalog.cardStyles) { spec ->
                                    val selected = styleId == spec.id
                                    Surface(
                                        onClick = { onStyleSelected(spec) },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(
                                            width = if (selected) 2.2.dp else 1.2.dp,
                                            color = if (selected) MarathonVolt else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("edit_card_style_${spec.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(spec.primaryHex))
                                                    .border(1.dp, LightInk, CircleShape)
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(spec.accentHex))
                                                    .border(1.dp, LightInk, CircleShape)
                                            )
                                            Text(
                                                text = "#${spec.id + 1} ${spec.name}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Sticky Bottom Save / Cancel Bar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("edit_cancel_operation_button")
                    ) {
                        Text("CANCEL", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = onSave,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MarathonVolt,
                            contentColor = LightInk
                        ),
                        modifier = Modifier
                            .weight(1.35f)
                            .height(52.dp)
                            .testTag("edit_save_card_button")
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("SAVE CARD", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewMenuTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title.uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun FeatureToggleRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(text = label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag(tag)
            )
        }
    }
}

@Composable
private fun BarcodeTypePickerRow(
    selected: BarcodeType,
    onSelect: (BarcodeType) -> Unit,
    tagPrefix: String
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(BarcodeType.entries) { type ->
            FilterChip(
                selected = selected == type,
                onClick = { onSelect(type) },
                label = { Text(type.displayName, style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("${tagPrefix}_${type.name.lowercase()}")
            )
        }
    }
}
