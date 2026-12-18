package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MonetizationOn
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AssetDesignCatalog
import com.example.data.model.AssetType
import com.example.data.model.CardLanguage
import com.example.data.model.PresetSymbol
import com.example.data.model.WalletPass
import com.example.ui.components.Interactive3DCardStage
import com.example.ui.components.rememberCard3DRotationController
import com.example.ui.theme.LightInk
import com.example.ui.theme.MarathonCyan
import com.example.ui.theme.MarathonVolt
import com.example.util.KeyAssetMode
import com.example.util.KeyGenEngine
import com.example.util.KeyHashAlgorithm
import kotlin.random.Random

private enum class TokenBuilderTab(
    val label: String,
    val icon: ImageVector,
    val testTag: String
) {
    CONTENT("Content", Icons.Filled.EditNote, "keygen_tab_content"),
    DESIGN("Design", Icons.Filled.Palette, "keygen_tab_design"),
    EXTRAS("Extras", Icons.Filled.Tune, "keygen_tab_extras")
}

/**
 * 100% Offline 3D Token & Key Generator.
 *
 * Lets the user save ANY real-world credential — Password/PIN, QR Code/Link, Phrase/Note,
 * Real-World Item/Serial, OR optional Cryptographic Key/Hash — onto compact 3D hardware assets:
 * - Key CHIPS (100 dedicated Chip styles + 10 Chip 3D form factors)
 * - Key TAGS  (100 dedicated Tag styles + 10 Tag 3D form factors)
 * - Key COINS (100 dedicated Coin styles + 10 Coin 3D form factors)
 */
@Composable
fun KeyGenEngineOverlay(
    onDismiss: () -> Unit,
    onSaveKeyAsset: (WalletPass) -> Unit
) {
    BackHandler(onBack = onDismiss)

    var activeTab by remember { mutableStateOf(TokenBuilderTab.CONTENT) }
    var mode by remember { mutableStateOf(KeyAssetMode.PASSWORD) }
    var assetType by remember { mutableStateOf(AssetType.CHIP) }
    var formFactorIndex by remember { mutableIntStateOf(0) }
    var styleId by remember { mutableIntStateOf(0) }

    var title by remember { mutableStateOf("") }
    var labelOrIssuer by remember { mutableStateOf("") }
    var primaryValue by remember { mutableStateOf("") }
    var secondaryDetail by remember { mutableStateOf("") }
    var algorithm by remember { mutableStateOf(KeyHashAlgorithm.SHA_256) }

    var language by remember { mutableStateOf(CardLanguage.ENGLISH) }
    var presetSymbolId by remember { mutableStateOf(PresetSymbol.KEY_BIT.id) }
    var customFrontText by remember { mutableStateOf("") }
    var customBackText by remember { mutableStateOf("") }
    var enableQr by remember { mutableStateOf(false) }
    var enableNfc by remember { mutableStateOf(false) }

    var selectedFamily by remember { mutableStateOf("ALL") }
    var styleSearch by remember { mutableStateOf("") }

    val formFactors = remember(assetType) { AssetDesignCatalog.formFactorsFor(assetType) }
    val stylesCatalog = remember(assetType) { AssetDesignCatalog.stylesFor(assetType) }
    val families = remember(stylesCatalog) { listOf("ALL") + stylesCatalog.map { it.family }.distinct() }
    val filteredStyles = remember(stylesCatalog, selectedFamily, styleSearch) {
        stylesCatalog.filter { spec ->
            val famOk = selectedFamily == "ALL" || spec.family == selectedFamily
            val q = styleSearch.trim()
            val qOk = q.isBlank() || spec.name.contains(q, ignoreCase = true) || spec.family.contains(q, ignoreCase = true)
            famOk && qOk
        }
    }

    val liveDigest = remember(mode, primaryValue, secondaryDetail, algorithm) {
        if (mode == KeyAssetMode.CRYPTO_KEY) {
            KeyGenEngine.computeDigest(primaryValue, secondaryDetail, algorithm)
        } else null
    }

    val effectiveQrEnabled = mode == KeyAssetMode.QR_CODE || enableQr
    val previewPass = remember(
        mode, title, labelOrIssuer, primaryValue, secondaryDetail, algorithm,
        assetType, formFactorIndex, styleId, language,
        presetSymbolId, customFrontText, customBackText, effectiveQrEnabled, enableNfc
    ) {
        KeyGenEngine.buildTokenAssetPass(
            mode = mode,
            title = title,
            labelOrIssuer = labelOrIssuer,
            primaryValue = primaryValue,
            secondaryDetail = secondaryDetail,
            algorithm = algorithm,
            assetType = assetType,
            formFactorIndex = formFactorIndex,
            styleId = styleId,
            language = language,
            presetSymbolId = presetSymbolId,
            customFrontText = customFrontText,
            customBackText = customBackText,
            enableQr = effectiveQrEnabled,
            enableNfc = enableNfc
        )
    }

    val stageController = rememberCard3DRotationController("keygen_stage")

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // Clean Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = MarathonVolt,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.2.dp, LightInk)
                    ) {
                        Text(
                            text = "KEY & TOKEN",
                            style = MaterialTheme.typography.labelMedium,
                            color = LightInk,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    Text(
                        text = "${assetType.shortLabel} · #${styleId + 1}/100",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("keygen_close_button")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close Token Creator")
                }
            }

            // Live 3D Hardware Preview (freely rotatable + tap-to-focus)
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

            // 3-Tab Workspace Switcher (Content · Design · Extras) — eliminates scrolling clutter
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TokenBuilderTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    Surface(
                        onClick = { activeTab = tab },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = if (selected) 1.6.dp else 1.dp,
                            color = if (selected) LightInk else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag(tab.testTag)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = tab.label.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Focused Tab Content
            AnimatedContent(
                targetState = activeTab,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "keygen_tab_transition",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { tab ->
                when (tab) {
                    TokenBuilderTab.CONTENT -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // 3D Asset Body Selector: CHIP / TAG / COIN
                            Text(
                                text = "3D HARDWARE FORMAT",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(
                                    Triple(AssetType.CHIP, "CHIP", Icons.Filled.Memory),
                                    Triple(AssetType.TAG, "TAG", Icons.Filled.Tag),
                                    Triple(AssetType.COIN, "COIN", Icons.Filled.MonetizationOn)
                                ).forEach { (type, label, icon) ->
                                    val selected = assetType == type
                                    Surface(
                                        onClick = {
                                            if (assetType != type) {
                                                assetType = type
                                                formFactorIndex = 0
                                                styleId = 0
                                                selectedFamily = "ALL"
                                                styleSearch = ""
                                            }
                                        },
                                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) MarathonVolt else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("keygen_type_${type.name.lowercase()}")
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxSize(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            Icon(
                                                imageVector = icon,
                                                contentDescription = label,
                                                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }

                            // Payload Mode Selector — Crypto Key is OPTIONAL!
                            Text(
                                text = "WHAT ARE YOU SAVING?",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(
                                    KeyAssetMode.PASSWORD to Icons.Filled.Lock,
                                    KeyAssetMode.QR_CODE to Icons.Filled.QrCode2,
                                    KeyAssetMode.PHRASE to Icons.Filled.EditNote,
                                    KeyAssetMode.REAL_ITEM to Icons.AutoMirrored.Filled.Label,
                                    KeyAssetMode.CRYPTO_KEY to Icons.Filled.Key
                                ).forEach { (m, icon) ->
                                    val selected = mode == m
                                    Surface(
                                        onClick = {
                                            mode = m
                                            if (m == KeyAssetMode.QR_CODE) {
                                                enableQr = true
                                            }
                                            if (m == KeyAssetMode.CRYPTO_KEY && primaryValue.isBlank()) {
                                                primaryValue = KeyGenEngine.generateRandomSecret(16)
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) MarathonCyan.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(
                                            width = if (selected) 1.8.dp else 1.dp,
                                            color = if (selected) MarathonCyan else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("keygen_mode_${m.name.lowercase()}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = icon,
                                                contentDescription = null,
                                                tint = if (selected) MarathonCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = m.shortLabel.uppercase(),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                            }

                            // Mode-Specific Clean Input Form
                            val titleLabel = when (mode) {
                                KeyAssetMode.PASSWORD -> "Name (e.g. Home Wi-Fi, Door PIN)"
                                KeyAssetMode.QR_CODE -> "QR Name (e.g. Website, Guest Wi-Fi)"
                                KeyAssetMode.PHRASE -> "Phrase Title (e.g. Gate Code, Backup)"
                                KeyAssetMode.REAL_ITEM -> "Item Name (e.g. Bike Serial, Key Fob)"
                                KeyAssetMode.CRYPTO_KEY -> "Key Name"
                            }
                            val issuerLabel = when (mode) {
                                KeyAssetMode.PASSWORD -> "Account / Username (optional)"
                                KeyAssetMode.QR_CODE -> "Label / Category (optional)"
                                KeyAssetMode.PHRASE -> "Category / Tag (optional)"
                                KeyAssetMode.REAL_ITEM -> "Location / Owner (optional)"
                                KeyAssetMode.CRYPTO_KEY -> "Domain / Issuer"
                            }
                            val valueLabel = when (mode) {
                                KeyAssetMode.PASSWORD -> "Password, PIN, or Combo"
                                KeyAssetMode.QR_CODE -> "QR Content, URL, or Text"
                                KeyAssetMode.PHRASE -> "Saved Phrase or Note"
                                KeyAssetMode.REAL_ITEM -> "Serial Number, Tag ID, or Code"
                                KeyAssetMode.CRYPTO_KEY -> "Secret Key / Input"
                            }

                            OutlinedTextField(
                                value = title,
                                onValueChange = { if (it.length <= 28) title = it },
                                label = { Text(titleLabel) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("keygen_title_input")
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = primaryValue,
                                    onValueChange = { primaryValue = it },
                                    label = { Text(valueLabel) },
                                    singleLine = mode != KeyAssetMode.PHRASE && mode != KeyAssetMode.QR_CODE,
                                    maxLines = if (mode == KeyAssetMode.PHRASE || mode == KeyAssetMode.QR_CODE) 3 else 1,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("keygen_secret_input")
                                )
                                if (mode == KeyAssetMode.PASSWORD || mode == KeyAssetMode.CRYPTO_KEY) {
                                    OutlinedButton(
                                        onClick = {
                                            primaryValue = if (mode == KeyAssetMode.PASSWORD) {
                                                KeyGenEngine.generateReadablePassword(14)
                                            } else {
                                                KeyGenEngine.generateRandomSecret(20)
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .height(54.dp)
                                            .testTag("keygen_random_secret")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Casino,
                                            contentDescription = if (mode == KeyAssetMode.PASSWORD) "Generate Password" else "Generate Random Secret",
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = labelOrIssuer,
                                onValueChange = { if (it.length <= 26) labelOrIssuer = it },
                                label = { Text(issuerLabel) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("keygen_issuer_input")
                            )

                            // Optional Extra / Salt Field
                            val detailLabel = when (mode) {
                                KeyAssetMode.PASSWORD -> "Hint or Note (optional)"
                                KeyAssetMode.QR_CODE -> "Short Description (optional)"
                                KeyAssetMode.PHRASE -> "Context / Extra Note (optional)"
                                KeyAssetMode.REAL_ITEM -> "Extra Detail (optional)"
                                KeyAssetMode.CRYPTO_KEY -> "Optional Salt / Context (HMAC & PBKDF2)"
                            }
                            OutlinedTextField(
                                value = secondaryDetail,
                                onValueChange = { secondaryDetail = it },
                                label = { Text(detailLabel) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("keygen_salt_input")
                            )

                            // Cryptographic controls ONLY appear when user chooses Crypto Key mode!
                            if (mode == KeyAssetMode.CRYPTO_KEY) {
                                Text(
                                    text = "HASH / KEY DERIVATION",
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
                                    KeyHashAlgorithm.entries.forEach { alg ->
                                        FilterChip(
                                            selected = algorithm == alg,
                                            onClick = { algorithm = alg },
                                            label = { Text(alg.shortCode, style = MaterialTheme.typography.labelSmall) },
                                            modifier = Modifier.height(48.dp)
                                        )
                                    }
                                }

                                if (liveDigest != null) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "${algorithm.displayName.uppercase()} OUTPUT",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                            Text(
                                                text = liveDigest.fullHashHex.chunked(32).take(2).joinToString("\n"),
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                }
                            } else if (mode != KeyAssetMode.QR_CODE) {
                                // Handy inline toggle so users can also put a scannable QR on any Password / Phrase / Item
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Show 3D Scannable QR on Front", style = MaterialTheme.typography.labelMedium)
                                    Switch(checked = enableQr, onCheckedChange = { enableQr = it })
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }

                    TokenBuilderTab.DESIGN -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "10 ${assetType.displayName.uppercase()} 3D SHAPES",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(formFactors, key = { it.index }) { form ->
                                    val selected = formFactorIndex == form.index
                                    Surface(
                                        onClick = { formFactorIndex = form.index },
                                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) MarathonVolt else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier
                                            .width(148.dp)
                                            .testTag("keygen_form_${form.index}")
                                    ) {
                                        Column(modifier = Modifier.padding(11.dp)) {
                                            Text(
                                                text = "${form.index + 1}. ${form.name}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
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
                            }

                            Text(
                                text = "100 ${assetType.displayName.uppercase()} STYLES (${filteredStyles.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = styleSearch,
                                    onValueChange = { styleSearch = it },
                                    placeholder = { Text("Search ${assetType.shortLabel.lowercase()} styles...") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = { styleId = Random.nextInt(100) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .height(52.dp)
                                        .testTag("keygen_shuffle_style")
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

                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(filteredStyles, key = { it.id }) { spec ->
                                    val selected = styleId == spec.id
                                    Surface(
                                        onClick = { styleId = spec.id },
                                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) MarathonVolt else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier
                                            .width(128.dp)
                                            .testTag("keygen_style_${spec.id}")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Box(modifier = Modifier.size(20.dp).clip(CircleShape).background(Color(spec.primaryHex)).border(1.dp, Color.Black.copy(alpha = 0.35f), CircleShape))
                                                Box(modifier = Modifier.size(20.dp).clip(CircleShape).background(Color(spec.secondaryHex)).border(1.dp, Color.Black.copy(alpha = 0.35f), CircleShape))
                                                Box(modifier = Modifier.size(20.dp).clip(CircleShape).background(Color(spec.accentHex)).border(1.dp, Color.Black.copy(alpha = 0.35f), CircleShape))
                                            }
                                            Text(
                                                text = "#${spec.id + 1} ${spec.name}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }

                    TokenBuilderTab.EXTRAS -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "CENTER EMBLEM (WHEN QR IS OFF)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = presetSymbolId.isBlank(),
                                    onClick = { presetSymbolId = "" },
                                    label = { Text("None", style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.height(48.dp)
                                )
                                PresetSymbol.entries.forEach { sym ->
                                    FilterChip(
                                        selected = presetSymbolId == sym.id,
                                        onClick = { presetSymbolId = sym.id },
                                        label = { Text(sym.displayName, style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.height(48.dp)
                                    )
                                }
                            }

                            Text(
                                text = "LANGUAGE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CardLanguage.entries.forEach { lang ->
                                    FilterChip(
                                        selected = language == lang,
                                        onClick = { language = lang },
                                        label = { Text(lang.nativeName, style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.height(48.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = customFrontText,
                                    onValueChange = { if (it.length <= 20) customFrontText = it },
                                    label = { Text("Front Engraving") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = customBackText,
                                    onValueChange = { if (it.length <= 24) customBackText = it },
                                    label = { Text("Back Engraving") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            if (mode != KeyAssetMode.QR_CODE) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Embed 3D Scannable QR", style = MaterialTheme.typography.labelMedium)
                                    Switch(checked = enableQr, onCheckedChange = { enableQr = it })
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Enable NFC Contactless Token", style = MaterialTheme.typography.labelMedium)
                                Switch(checked = enableNfc, onCheckedChange = { enableNfc = it })
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Save / Cancel Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("keygen_cancel_button")
                ) {
                    Text("CANCEL", style = MaterialTheme.typography.labelLarge)
                }
                Button(
                    onClick = { onSaveKeyAsset(previewPass) },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.8.dp, LightInk),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MarathonVolt,
                        contentColor = LightInk
                    ),
                    modifier = Modifier
                        .weight(1.4f)
                        .height(50.dp)
                        .testTag("keygen_mint_button")
                ) {
                    Icon(
                        imageVector = if (mode == KeyAssetMode.QR_CODE) Icons.Filled.QrCode2 else Icons.Filled.Key,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "SAVE ${assetType.shortLabel}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
