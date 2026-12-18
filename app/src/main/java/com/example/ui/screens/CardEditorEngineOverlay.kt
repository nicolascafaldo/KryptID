package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AssetDesignCatalog
import com.example.data.model.AssetType
import com.example.data.model.CardColorLayout
import com.example.data.model.CardFontStyle
import com.example.data.model.CardLanguage
import com.example.data.model.PassCategory
import com.example.data.model.PatternMotif
import com.example.data.model.PresetSymbol
import com.example.data.model.WalletPass
import com.example.graphics3d.Quat3D
import com.example.ui.components.Interactive3DCardStage
import com.example.ui.components.rememberCard3DRotationController
import com.example.ui.theme.LightInk
import com.example.ui.theme.MarathonCobalt
import com.example.ui.theme.MarathonVolt
import com.example.util.FreehandCodec
import com.example.util.FreehandStroke
import kotlin.math.abs
import kotlin.random.Random

private enum class EditorSubMenu(
    val title: String,
    val icon: ImageVector
) {
    STYLE_THEME("Style & Theme", Icons.Filled.Palette),
    COLORS_LAYOUT("Colors & Layout", Icons.Filled.ColorLens),
    FORM_FACTOR("3D Shape", Icons.Filled.Style),
    PATTERN_MOTIF("Surface Pattern", Icons.Filled.GridOn),
    SYMBOL_PLACEMENT("Flat Symbol", Icons.Filled.Star),
    FONT_LANGUAGE("Font & Language", Icons.Filled.TextFields),
    CUSTOM_TEXT("Custom Writing", Icons.Filled.EditNote),
    FREEHAND_DRAW("Freehand Draw", Icons.Filled.Brush),
    HARDWARE_TYPE("Hardware & Type", Icons.Filled.Category)
}

private data class SymbolPositionPreset(
    val label: String,
    val x: Float,
    val y: Float
)

private val SYMBOL_POSITIONS = listOf(
    SymbolPositionPreset("Top-Right", 0.82f, 0.24f),
    SymbolPositionPreset("Top-Left", 0.18f, 0.24f),
    SymbolPositionPreset("Mid-Right", 0.80f, 0.44f),
    SymbolPositionPreset("Center", 0.50f, 0.42f),
    SymbolPositionPreset("Bottom-Right", 0.82f, 0.72f)
)

private val EDITOR_SWATCHES = listOf(
    0xFF14171FL, 0xFF282E3AL, 0xFFF3F6FAL, 0xFFD4AF37L,
    0xFFC8FF00L, 0xFFFF3B00L, 0xFF0057FFL, 0xFF00ECFFL,
    0xFFFFD000L, 0xFF046A38L, 0xFF8B0029L, 0xFF5B2C83L,
    0xFF008F7AL, 0xFFD49A89L, 0xFF0F2C67L, 0xFFB45309L
)

/**
 * Clean, Uncluttered Card & Asset Editor Engine with Dedicated Separate Sub-Menus.
 *
 * Presents a tidy Hub Menu where each visual aspect opens its own focused workspace
 * beneath the live freely-rotatable 3D model preview.
 * Base captured card info stays strictly untouched and accurate to the physical card.
 */
@Composable
fun CardEditorEngineOverlay(
    pass: WalletPass,
    onDismiss: () -> Unit,
    onSaveCustomized: (WalletPass) -> Unit
) {
    var activeMenu by remember { mutableStateOf<EditorSubMenu?>(null) }

    BackHandler {
        if (activeMenu != null) {
            activeMenu = null
        } else {
            onDismiss()
        }
    }

    // Editable visual & hardware state (base captured card info remains untouched)
    var styleId by remember(pass.id) { mutableIntStateOf(pass.styleId) }
    var primaryHex by remember(pass.id) { mutableLongStateOf(pass.primaryHex) }
    var secondaryHex by remember(pass.id) { mutableLongStateOf(pass.secondaryHex) }
    var accentHex by remember(pass.id) { mutableLongStateOf(pass.accentHex) }
    var colorLayout by remember(pass.id) { mutableStateOf(pass.colorLayout) }
    var patternMotif by remember(pass.id) { mutableStateOf(pass.patternMotif) }
    var formFactorIndex by remember(pass.id) { mutableIntStateOf(pass.formFactorIndex) }
    var category by remember(pass.id) { mutableStateOf(pass.category) }
    var hasChip by remember(pass.id) { mutableStateOf(pass.hasChip) }
    var hasMagstripe by remember(pass.id) { mutableStateOf(pass.hasMagstripe) }

    var language by remember(pass.id) { mutableStateOf(pass.language) }
    var fontStyle by remember(pass.id) { mutableStateOf(pass.fontStyle) }
    var customFrontText by remember(pass.id) { mutableStateOf(pass.customFrontText) }
    var customBackText by remember(pass.id) { mutableStateOf(pass.customBackText) }

    var presetSymbolId by remember(pass.id) { mutableStateOf(pass.presetSymbolId) }
    var useExtractedSymbol by remember(pass.id) {
        mutableStateOf(pass.presetSymbolId.isBlank() && pass.customSymbolData.isNotBlank())
    }
    var symbolPosX by remember(pass.id) { mutableFloatStateOf(pass.symbolPosX) }
    var symbolPosY by remember(pass.id) { mutableFloatStateOf(pass.symbolPosY) }
    var symbolScale by remember(pass.id) { mutableFloatStateOf(pass.symbolScale) }

    var frontStrokes by remember(pass.id) { mutableStateOf(FreehandCodec.decode(pass.frontFreehandData)) }
    var backStrokes by remember(pass.id) { mutableStateOf(FreehandCodec.decode(pass.backFreehandData)) }
    var drawingOnBack by remember { mutableStateOf(false) }
    var brushWidthNorm by remember { mutableFloatStateOf(0.018f) }
    var drawUseAccent by remember { mutableStateOf(false) }

    // Style browsing filters
    val stylesCatalog = remember(pass.assetType) { AssetDesignCatalog.stylesFor(pass.assetType) }
    val families = remember(stylesCatalog) { listOf("ALL") + stylesCatalog.map { it.family }.distinct() }
    var selectedFamily by remember { mutableStateOf("ALL") }
    var styleSearch by remember { mutableStateOf("") }

    val filteredStyles = remember(stylesCatalog, selectedFamily, styleSearch) {
        stylesCatalog.filter { spec ->
            val famOk = selectedFamily == "ALL" || spec.family == selectedFamily
            val q = styleSearch.trim()
            val qOk = q.isBlank() || spec.name.contains(q, ignoreCase = true) || spec.family.contains(q, ignoreCase = true)
            famOk && qOk
        }
    }

    val formFactors = remember(pass.assetType) { AssetDesignCatalog.formFactorsFor(pass.assetType) }
    val currentStyleSpec = remember(pass.assetType, styleId) { AssetDesignCatalog.styleFor(pass.assetType, styleId) }
    val currentFormSpec = remember(pass.assetType, formFactorIndex) { AssetDesignCatalog.formFactorFor(pass.assetType, formFactorIndex) }

    val previewPass = remember(
        pass, styleId, primaryHex, secondaryHex, accentHex, colorLayout, patternMotif,
        formFactorIndex, category, hasChip, hasMagstripe,
        language, fontStyle, customFrontText, customBackText,
        presetSymbolId, useExtractedSymbol, symbolPosX, symbolPosY, symbolScale,
        frontStrokes, backStrokes
    ) {
        pass.copy(
            category = category,
            formFactorIndex = formFactorIndex,
            styleId = styleId,
            primaryHex = primaryHex,
            secondaryHex = secondaryHex,
            accentHex = accentHex,
            colorLayout = colorLayout,
            patternMotif = patternMotif,
            fontStyle = fontStyle,
            language = language,
            presetSymbolId = if (useExtractedSymbol) "" else presetSymbolId,
            customSymbolData = if (useExtractedSymbol) pass.customSymbolData else if (presetSymbolId.isBlank()) "" else pass.customSymbolData,
            symbolPosX = symbolPosX,
            symbolPosY = symbolPosY,
            symbolScale = symbolScale,
            customFrontText = customFrontText.trim(),
            customBackText = customBackText.trim(),
            frontFreehandData = FreehandCodec.encode(frontStrokes),
            backFreehandData = FreehandCodec.encode(backStrokes),
            hasChip = if (pass.assetType == AssetType.CARD) hasChip else false,
            hasMagstripe = if (pass.assetType == AssetType.CARD) hasMagstripe else false
        )
    }

    val stageController = rememberCard3DRotationController("editor_${pass.id}")

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // Top Studio Header — cleanly swaps between Hub Header and Sub-Menu Back Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val currentSub = activeMenu
                if (currentSub != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(
                            onClick = { activeMenu = null },
                            modifier = Modifier.testTag("editor_submenu_back")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "All Editor Menus"
                            )
                        }
                        Text(
                            text = currentSub.title.uppercase(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = MarathonVolt,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.5.dp, LightInk)
                        ) {
                            Text(
                                text = "${pass.assetType.shortLabel} STUDIO",
                                style = MaterialTheme.typography.labelMedium,
                                color = LightInk,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                        Text(
                            text = pass.title.ifBlank { pass.issuer }.uppercase(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("editor_close_button")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close Editor")
                }
            }

            // Live 3D Hardware Model Preview (freely rotatable + tap-to-focus)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(196.dp)
            ) {
                Interactive3DCardStage(
                    pass = previewPass,
                    controller = stageController,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Dedicated Separate Menu Area
            AnimatedContent(
                targetState = activeMenu,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "editor_menu_transition",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { menu ->
                when (menu) {
                    null -> {
                        // CLEAN HUB MENU: One clean card per customizable item
                        val symbolSummary = when {
                            useExtractedSymbol && pass.customSymbolData.isNotBlank() -> pass.customSymbolLabel.ifBlank { "Card Emblem" }
                            presetSymbolId.isNotBlank() -> PresetSymbol.entries.firstOrNull { it.id == presetSymbolId }?.displayName ?: "Preset"
                            else -> "None"
                        }
                        val strokeCount = frontStrokes.size + backStrokes.size
                        val customTextSummary = listOf(customFrontText, customBackText)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                            .ifBlank { "None" }

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Subtle locked base-info strip
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "CHOOSE AN ITEM TO CUSTOMIZE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            EditorHubTile(
                                title = EditorSubMenu.STYLE_THEME.title,
                                subtitle = "#${styleId + 1} ${currentStyleSpec.name} · ${currentStyleSpec.family}",
                                icon = EditorSubMenu.STYLE_THEME.icon,
                                previewColors = listOf(primaryHex, secondaryHex, accentHex),
                                testTag = "hub_style_theme",
                                onClick = { activeMenu = EditorSubMenu.STYLE_THEME }
                            )
                            EditorHubTile(
                                title = EditorSubMenu.COLORS_LAYOUT.title,
                                subtitle = colorLayout.displayName,
                                icon = EditorSubMenu.COLORS_LAYOUT.icon,
                                previewColors = listOf(primaryHex, secondaryHex, accentHex),
                                testTag = "hub_colors_layout",
                                onClick = { activeMenu = EditorSubMenu.COLORS_LAYOUT }
                            )
                            EditorHubTile(
                                title = EditorSubMenu.FORM_FACTOR.title,
                                subtitle = "${formFactorIndex + 1}. ${currentFormSpec.name}",
                                icon = EditorSubMenu.FORM_FACTOR.icon,
                                testTag = "hub_form_factor",
                                onClick = { activeMenu = EditorSubMenu.FORM_FACTOR }
                            )
                            EditorHubTile(
                                title = EditorSubMenu.PATTERN_MOTIF.title,
                                subtitle = patternMotif.displayName,
                                icon = EditorSubMenu.PATTERN_MOTIF.icon,
                                testTag = "hub_pattern_motif",
                                onClick = { activeMenu = EditorSubMenu.PATTERN_MOTIF }
                            )
                            EditorHubTile(
                                title = EditorSubMenu.SYMBOL_PLACEMENT.title,
                                subtitle = symbolSummary,
                                icon = EditorSubMenu.SYMBOL_PLACEMENT.icon,
                                testTag = "hub_symbol_placement",
                                onClick = { activeMenu = EditorSubMenu.SYMBOL_PLACEMENT }
                            )
                            EditorHubTile(
                                title = EditorSubMenu.FONT_LANGUAGE.title,
                                subtitle = "${fontStyle.displayName} · ${language.displayName}",
                                icon = EditorSubMenu.FONT_LANGUAGE.icon,
                                testTag = "hub_font_language",
                                onClick = { activeMenu = EditorSubMenu.FONT_LANGUAGE }
                            )
                            EditorHubTile(
                                title = EditorSubMenu.CUSTOM_TEXT.title,
                                subtitle = customTextSummary,
                                icon = EditorSubMenu.CUSTOM_TEXT.icon,
                                testTag = "hub_custom_text",
                                onClick = { activeMenu = EditorSubMenu.CUSTOM_TEXT }
                            )
                            EditorHubTile(
                                title = EditorSubMenu.FREEHAND_DRAW.title,
                                subtitle = if (strokeCount == 0) "Tap to draw on Front or Back" else "$strokeCount stroke${if (strokeCount == 1) "" else "s"}",
                                icon = EditorSubMenu.FREEHAND_DRAW.icon,
                                testTag = "hub_freehand_draw",
                                onClick = { activeMenu = EditorSubMenu.FREEHAND_DRAW }
                            )
                            EditorHubTile(
                                title = EditorSubMenu.HARDWARE_TYPE.title,
                                subtitle = buildString {
                                    append(category.shortLabel)
                                    if (pass.assetType == AssetType.CARD) {
                                        if (hasChip) append(" · Chip")
                                        if (hasMagstripe) append(" · Magstripe")
                                    }
                                },
                                icon = EditorSubMenu.HARDWARE_TYPE.icon,
                                testTag = "hub_hardware_type",
                                onClick = { activeMenu = EditorSubMenu.HARDWARE_TYPE }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }

                    EditorSubMenu.STYLE_THEME -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = styleSearch,
                                    onValueChange = { styleSearch = it },
                                    placeholder = { Text("Search 100 styles...") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("editor_style_search")
                                )
                                OutlinedButton(
                                    onClick = {
                                        val pick = stylesCatalog[Random.nextInt(stylesCatalog.size)]
                                        styleId = pick.id
                                        primaryHex = pick.primaryHex
                                        secondaryHex = pick.secondaryHex
                                        accentHex = pick.accentHex
                                        colorLayout = pick.colorLayout
                                        patternMotif = pick.motif
                                        fontStyle = pick.fontStyle
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .height(52.dp)
                                        .testTag("editor_shuffle_style")
                                ) {
                                    Icon(Icons.Filled.Shuffle, contentDescription = "Random Style", modifier = Modifier.size(18.dp))
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                families.forEach { fam ->
                                    FilterChip(
                                        selected = selectedFamily == fam,
                                        onClick = { selectedFamily = fam },
                                        label = { Text(fam, style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.height(48.dp)
                                    )
                                }
                            }

                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                items(filteredStyles, key = { it.id }) { spec ->
                                    val isSelected = styleId == spec.id
                                    Surface(
                                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(
                                            width = if (isSelected) 2.2.dp else 1.2.dp,
                                            color = if (isSelected) MarathonVolt else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                styleId = spec.id
                                                primaryHex = spec.primaryHex
                                                secondaryHex = spec.secondaryHex
                                                accentHex = spec.accentHex
                                                colorLayout = spec.colorLayout
                                                patternMotif = spec.motif
                                                fontStyle = spec.fontStyle
                                            }
                                            .testTag("style_card_${spec.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "#${spec.id + 1}  ${spec.name}",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${spec.family} · ${spec.motif.displayName}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                listOf(spec.primaryHex, spec.secondaryHex, spec.accentHex).forEach { hx ->
                                                    Box(
                                                        modifier = Modifier
                                                            .size(22.dp)
                                                            .clip(CircleShape)
                                                            .background(Color(hx))
                                                            .border(1.2.dp, LightInk.copy(alpha = 0.5f), CircleShape)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    EditorSubMenu.COLORS_LAYOUT -> {
                        var activeSlot by remember { mutableIntStateOf(0) }
                        val activeHex = when (activeSlot) {
                            0 -> primaryHex
                            1 -> secondaryHex
                            else -> accentHex
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = "SELECT COLOR CHANNEL",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(
                                    Triple(0, "PRIMARY", primaryHex),
                                    Triple(1, "SECONDARY", secondaryHex),
                                    Triple(2, "ACCENT", accentHex)
                                ).forEach { (slot, label, hex) ->
                                    val selected = activeSlot == slot
                                    Surface(
                                        onClick = { activeSlot = slot },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(
                                            width = if (selected) 2.2.dp else 1.2.dp,
                                            color = if (selected) MarathonVolt else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(52.dp)
                                            .testTag("editor_color_slot_${slot + 1}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(18.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(hex))
                                                    .border(1.5.dp, LightInk, CircleShape)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }

                            Text(
                                text = "COLOR SWATCHES",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                            EDITOR_SWATCHES.chunked(4).forEach { rowSwatches ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    rowSwatches.forEach { swatch ->
                                        val selected = activeHex == swatch
                                        Box(
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .size(44.dp)
                                                .clip(CircleShape)
                                                .background(Color(swatch))
                                                .border(
                                                    width = if (selected) 3.dp else 1.6.dp,
                                                    color = if (selected) MarathonVolt else LightInk,
                                                    shape = CircleShape
                                                )
                                                .clickable {
                                                    when (activeSlot) {
                                                        0 -> primaryHex = swatch
                                                        1 -> secondaryHex = swatch
                                                        else -> accentHex = swatch
                                                    }
                                                }
                                        )
                                    }
                                }
                            }

                            Text(
                                text = "COLOR BAND GEOMETRY",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                            CardColorLayout.entries.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pair.forEach { l ->
                                        val selected = colorLayout == l
                                        Surface(
                                            onClick = { colorLayout = l },
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(
                                                width = if (selected) 2.dp else 1.2.dp,
                                                color = if (selected) LightInk else MaterialTheme.colorScheme.outlineVariant
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                                Text(
                                                    text = l.displayName,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    EditorSubMenu.FORM_FACTOR -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            formFactors.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pair.forEach { form ->
                                        val selected = formFactorIndex == form.index
                                        Surface(
                                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(
                                                width = if (selected) 2.2.dp else 1.2.dp,
                                                color = if (selected) MarathonVolt else MaterialTheme.colorScheme.outlineVariant
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable { formFactorIndex = form.index }
                                                .testTag("editor_form_${form.index}")
                                        ) {
                                            Column(modifier = Modifier.padding(12.dp)) {
                                                Text(
                                                    text = "${form.index + 1}. ${form.name}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = form.subtitle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    EditorSubMenu.PATTERN_MOTIF -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PatternMotif.entries.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pair.forEach { m ->
                                        val selected = patternMotif == m
                                        Surface(
                                            onClick = { patternMotif = m },
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(
                                                width = if (selected) 2.dp else 1.2.dp,
                                                color = if (selected) LightInk else MaterialTheme.colorScheme.outlineVariant
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(52.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                                Text(
                                                    text = m.displayName,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    EditorSubMenu.SYMBOL_PLACEMENT -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (pass.assetType == AssetType.CARD) {
                                Text(
                                    text = "FLAT SYMBOL PLACEMENT",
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
                                    SYMBOL_POSITIONS.forEach { pos ->
                                        val isClose = abs(symbolPosX - pos.x) < 0.08f && abs(symbolPosY - pos.y) < 0.08f
                                        FilterChip(
                                            selected = isClose,
                                            onClick = {
                                                symbolPosX = pos.x
                                                symbolPosY = pos.y
                                            },
                                            label = { Text(pos.label, style = MaterialTheme.typography.labelSmall) },
                                            modifier = Modifier.height(48.dp)
                                        )
                                    }
                                }

                                Text(
                                    text = "SYMBOL SIZE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf("SMALL" to 0.14f, "MEDIUM" to 0.21f, "LARGE" to 0.29f).forEach { (lbl, sc) ->
                                        val selected = abs(symbolScale - sc) < 0.035f
                                        FilterChip(
                                            selected = selected,
                                            onClick = { symbolScale = sc },
                                            label = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                        )
                                    }
                                }
                            }

                            if (pass.customSymbolData.isNotBlank()) {
                                Surface(
                                    color = if (useExtractedSymbol) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        width = if (useExtractedSymbol) 2.dp else 1.2.dp,
                                        color = if (useExtractedSymbol) MarathonVolt else MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            useExtractedSymbol = true
                                            presetSymbolId = ""
                                        }
                                ) {
                                    Text(
                                        text = "USE PHOTO-EXTRACTED SYMBOL (${pass.customSymbolLabel.ifBlank { "CARD EMBLEM" }.uppercase()})",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            }

                            Text(
                                text = "PRESET SYMBOLS",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                            PresetSymbol.entries.chunked(3).forEach { rowItems ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    rowItems.forEach { sym ->
                                        val selected = !useExtractedSymbol && presetSymbolId == sym.id
                                        Surface(
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(
                                                width = if (selected) 2.dp else 1.2.dp,
                                                color = if (selected) LightInk else MaterialTheme.colorScheme.outlineVariant
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable {
                                                    useExtractedSymbol = false
                                                    presetSymbolId = sym.id
                                                }
                                                .testTag("editor_symbol_${sym.name.lowercase()}")
                                        ) {
                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                                Text(
                                                    text = sym.displayName,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    repeat(3 - rowItems.size) { Spacer(modifier = Modifier.weight(1f)) }
                                }
                            }
                        }
                    }

                    EditorSubMenu.FONT_LANGUAGE -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = "TYPOGRAPHY STYLE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                            CardFontStyle.entries.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pair.forEach { fs ->
                                        val selected = fontStyle == fs
                                        Surface(
                                            onClick = { fontStyle = fs },
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(
                                                width = if (selected) 2.dp else 1.2.dp,
                                                color = if (selected) LightInk else MaterialTheme.colorScheme.outlineVariant
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                                Text(
                                                    text = fs.displayName,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                }
                            }

                            Text(
                                text = "LANGUAGE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                            CardLanguage.entries.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pair.forEach { lang ->
                                        val selected = language == lang
                                        Surface(
                                            onClick = { language = lang },
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(
                                                width = if (selected) 2.dp else 1.2.dp,
                                                color = if (selected) LightInk else MaterialTheme.colorScheme.outlineVariant
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                                Text(
                                                    text = "${lang.nativeName} · ${lang.displayName}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    EditorSubMenu.CUSTOM_TEXT -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            OutlinedTextField(
                                value = customFrontText,
                                onValueChange = { if (it.length <= 28) customFrontText = it },
                                label = { Text("Custom Front Text / Motto") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("editor_custom_front_text")
                            )

                            OutlinedTextField(
                                value = customBackText,
                                onValueChange = { if (it.length <= 36) customBackText = it },
                                label = { Text("Custom Back Text / Signature") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("editor_custom_back_text")
                            )
                        }
                    }

                    EditorSubMenu.FREEHAND_DRAW -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilterChip(
                                    selected = !drawingOnBack,
                                    onClick = {
                                        drawingOnBack = false
                                        stageController.animateToFront()
                                    },
                                    label = { Text("FRONT", style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.height(48.dp)
                                )
                                FilterChip(
                                    selected = drawingOnBack,
                                    onClick = {
                                        drawingOnBack = true
                                        stageController.animateTo(Quat3D.BACK_FACE)
                                    },
                                    label = { Text("BACK", style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.height(48.dp)
                                )
                                FilterChip(
                                    selected = !drawUseAccent,
                                    onClick = { drawUseAccent = false },
                                    label = { Text("INK", style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.height(48.dp)
                                )
                                FilterChip(
                                    selected = drawUseAccent,
                                    onClick = { drawUseAccent = true },
                                    label = { Text("ACCENT", style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.height(48.dp)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                listOf("FINE" to 0.011f, "MED" to 0.018f, "BOLD" to 0.030f).forEach { (lbl, wv) ->
                                    FilterChip(
                                        selected = brushWidthNorm == wv,
                                        onClick = { brushWidthNorm = wv },
                                        label = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.height(48.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.weight(1f))
                                IconButton(
                                    onClick = {
                                        if (drawingOnBack) {
                                            if (backStrokes.isNotEmpty()) backStrokes = backStrokes.dropLast(1)
                                        } else {
                                            if (frontStrokes.isNotEmpty()) frontStrokes = frontStrokes.dropLast(1)
                                        }
                                    },
                                    modifier = Modifier.testTag("editor_draw_undo")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo Stroke")
                                }
                                IconButton(
                                    onClick = {
                                        if (drawingOnBack) backStrokes = emptyList() else frontStrokes = emptyList()
                                    },
                                    modifier = Modifier.testTag("editor_draw_clear")
                                ) {
                                    Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear Drawing")
                                }
                            }

                            val activeStrokes = if (drawingOnBack) backStrokes else frontStrokes
                            var liveStrokePoints by remember(drawingOnBack) { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
                            val padBg = Color(primaryHex)
                            val padInk = Color(
                                if (padBg.red * 0.3f + padBg.green * 0.59f + padBg.blue * 0.11f > 0.38f) 0xFF0B0D12 else 0xFFFFFFFF
                            )
                            val padAccent = Color(accentHex)

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1.586f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(padBg)
                                    .border(2.dp, MarathonCobalt, RoundedCornerShape(14.dp))
                                    .pointerInput(drawingOnBack, brushWidthNorm, drawUseAccent, activeStrokes) {
                                        detectDragGestures(
                                            onDragStart = { start ->
                                                val nx = (start.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                val ny = (start.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                liveStrokePoints = listOf(Pair(nx, ny))
                                            },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                val nx = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                val ny = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                liveStrokePoints = liveStrokePoints + Pair(nx, ny)
                                            },
                                            onDragEnd = {
                                                if (liveStrokePoints.size >= 2) {
                                                    val newStroke = FreehandStroke(
                                                        points = liveStrokePoints,
                                                        strokeWidthNorm = brushWidthNorm,
                                                        useAccentColor = drawUseAccent
                                                    )
                                                    if (drawingOnBack) {
                                                        backStrokes = backStrokes + newStroke
                                                    } else {
                                                        frontStrokes = frontStrokes + newStroke
                                                    }
                                                }
                                                liveStrokePoints = emptyList()
                                            },
                                            onDragCancel = { liveStrokePoints = emptyList() }
                                        )
                                    }
                                    .testTag("editor_freehand_canvas")
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    fun drawStrokeList(pts: List<Pair<Float, Float>>, widthNorm: Float, accentColor: Boolean) {
                                        if (pts.size < 2) return
                                        val path = Path().apply {
                                            moveTo(pts.first().first * size.width, pts.first().second * size.height)
                                            for (i in 1 until pts.size) {
                                                lineTo(pts[i].first * size.width, pts[i].second * size.height)
                                            }
                                        }
                                        drawPath(
                                            path = path,
                                            color = if (accentColor) padAccent else padInk,
                                            style = Stroke(
                                                width = (widthNorm * minOf(size.width, size.height)).coerceIn(4f, 22f),
                                                cap = StrokeCap.Round,
                                                join = StrokeJoin.Round
                                            )
                                        )
                                    }
                                    activeStrokes.forEach { st ->
                                        drawStrokeList(st.points, st.strokeWidthNorm, st.useAccentColor)
                                    }
                                    drawStrokeList(liveStrokePoints, brushWidthNorm, drawUseAccent)
                                }
                            }
                        }
                    }

                    EditorSubMenu.HARDWARE_TYPE -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "CATEGORY",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                            PassCategory.entries.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pair.forEach { cat ->
                                        val selected = category == cat
                                        Surface(
                                            onClick = { category = cat },
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(
                                                width = if (selected) 2.dp else 1.2.dp,
                                                color = if (selected) LightInk else MaterialTheme.colorScheme.outlineVariant
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                                Text(
                                                    text = cat.shortLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                }
                            }

                            if (pass.assetType == AssetType.CARD) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "PHYSICAL HARDWARE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    fontWeight = FontWeight.Bold
                                )
                                EditorToggleRow("EMV Smart Chip on Front", hasChip) { hasChip = it }
                                EditorToggleRow("Magnetic Stripe on Back", hasMagstripe) { hasMagstripe = it }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Sticky Save Action Button
            Button(
                onClick = { onSaveCustomized(previewPass) },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MarathonVolt,
                    contentColor = LightInk
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("editor_save_button")
            ) {
                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "SAVE ${pass.assetType.shortLabel} DESIGN",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}

@Composable
private fun EditorHubTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    previewColors: List<Long> = emptyList(),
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

            if (previewColors.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    previewColors.forEach { hex ->
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(1.dp, LightInk.copy(alpha = 0.5f), CircleShape)
                        )
                    }
                }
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
private fun EditorToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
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
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}
