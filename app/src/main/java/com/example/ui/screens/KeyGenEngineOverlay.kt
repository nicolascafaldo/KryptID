package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MonetizationOn
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Tag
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
import com.example.ui.theme.MarathonCobalt
import com.example.ui.theme.MarathonVolt
import com.example.util.KeyGenEngine
import com.example.util.KeyHashAlgorithm
import kotlin.random.Random

/**
 * 100% Offline Cryptographic Key Gen Engine.
 *
 * Mints custom entered keys and cryptographic hashes (SHA-256, SHA-384, SHA-512, HMAC-SHA256,
 * PBKDF2-SHA256, Raw Hex) into compact 3D hardware assets:
 * - Key CHIPS (100 dedicated Chip styles + 10 Chip 3D form factors with metallic IC pins)
 * - Key TAGS  (100 dedicated Tag styles + 10 Tag 3D form factors with machined keyring eyelets)
 * - Key COINS (100 dedicated Coin styles + 10 Coin 3D form factors with milled reeds / collars)
 */
@Composable
fun KeyGenEngineOverlay(
    onDismiss: () -> Unit,
    onSaveKeyAsset: (WalletPass) -> Unit
) {
    BackHandler(onBack = onDismiss)

    var assetType by remember { mutableStateOf(AssetType.CHIP) }
    var formFactorIndex by remember { mutableIntStateOf(0) }
    var styleId by remember { mutableIntStateOf(0) }

    var title by remember { mutableStateOf("VAULT KEY") }
    var issuer by remember { mutableStateOf("LOCAL CIPHER") }
    var rawKeyInput by remember { mutableStateOf(KeyGenEngine.generateRandomSecret(16)) }
    var saltInput by remember { mutableStateOf("") }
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

    val liveDigest = remember(rawKeyInput, saltInput, algorithm) {
        KeyGenEngine.computeDigest(rawKeyInput, saltInput, algorithm)
    }

    val previewPass = remember(
        title, issuer, rawKeyInput, saltInput, algorithm,
        assetType, formFactorIndex, styleId, language,
        presetSymbolId, customFrontText, customBackText, enableQr, enableNfc
    ) {
        KeyGenEngine.buildKeyAssetPass(
            title = title,
            issuer = issuer,
            rawKeyInput = rawKeyInput,
            saltOrContext = saltInput,
            algorithm = algorithm,
            assetType = assetType,
            formFactorIndex = formFactorIndex,
            styleId = styleId,
            language = language,
            presetSymbolId = presetSymbolId,
            customFrontText = customFrontText,
            customBackText = customBackText,
            enableQr = enableQr,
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
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            // Top Bar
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
                        color = MarathonCobalt,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.5.dp, LightInk)
                    ) {
                        Text(
                            text = "KEY GEN ENGINE",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    Text(
                        text = "${assetType.displayName} · #${styleId + 1}/100",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("keygen_close_button")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Cancel Key Generation")
                }
            }

            // Live 3D Hardware Preview of the Chip / Tag / Coin
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
            ) {
                Interactive3DCardStage(
                    pass = previewPass,
                    controller = stageController,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Asset Type Switcher: CHIP / TAG / COIN (each has its OWN 100 styles & 10 form factors!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    Triple(AssetType.CHIP, "KEY CHIP", Icons.Filled.Memory),
                    Triple(AssetType.TAG, "KEY TAG", Icons.Filled.Tag),
                    Triple(AssetType.COIN, "KEY COIN", Icons.Filled.MonetizationOn)
                ).forEach { (type, label, icon) ->
                    val selected = assetType == type
                    Surface(
                        color = if (selected) MarathonVolt else MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            width = if (selected) 2.2.dp else 1.2.dp,
                            color = if (selected) LightInk else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                if (assetType != type) {
                                    assetType = type
                                    formFactorIndex = 0
                                    styleId = 0
                                    selectedFamily = "ALL"
                                    styleSearch = ""
                                }
                            }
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
                                tint = if (selected) LightInk else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) LightInk else MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }

            // Scrollable Key & Design Controls
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Key Secret & Hash Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { if (it.length <= 24) title = it },
                        label = { Text("Key Name") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("keygen_title_input")
                    )
                    OutlinedTextField(
                        value = issuer,
                        onValueChange = { if (it.length <= 20) issuer = it },
                        label = { Text("Domain / Issuer") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("keygen_issuer_input")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = rawKeyInput,
                        onValueChange = { rawKeyInput = it },
                        label = { Text("Custom Secret Key / Phrase / Hex") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("keygen_secret_input")
                    )
                    OutlinedButton(
                        onClick = { rawKeyInput = KeyGenEngine.generateRandomSecret(20) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .height(54.dp)
                            .testTag("keygen_random_secret")
                    ) {
                        Icon(Icons.Filled.Casino, contentDescription = "Generate Random Secret", modifier = Modifier.size(20.dp))
                    }
                }

                OutlinedTextField(
                    value = saltInput,
                    onValueChange = { saltInput = it },
                    label = { Text("Optional Salt / Context (HMAC & PBKDF2)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("keygen_salt_input")
                )

                // Hash Algorithm Selector
                Text(
                    text = "HASH / KEY DERIVATION ALGORITHM",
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
                            label = { Text(alg.shortCode, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                // Live Hash Digest Readout
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "${algorithm.displayName.uppercase()} OUTPUT",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = liveDigest.fullHashHex.chunked(32).take(2).joinToString("\n"),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // 10 Dedicated 3D Form Factors for the active Key Type
                Text(
                    text = "10 ${assetType.displayName.uppercase()} 3D FORM FACTORS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.Bold
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(formFactors, key = { it.index }) { form ->
                        val selected = formFactorIndex == form.index
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                width = if (selected) 2.2.dp else 1.2.dp,
                                color = if (selected) MarathonVolt else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .width(142.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { formFactorIndex = form.index }
                                .testTag("keygen_form_${form.index}")
                        ) {
                            Column(modifier = Modifier.padding(9.dp)) {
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

                // 100 Dedicated Styles & Themes for the active Key Type
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = styleSearch,
                        onValueChange = { styleSearch = it },
                        placeholder = { Text("Search 100 ${assetType.displayName} styles...") },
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
                            label = { Text(fam, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Text(
                    text = "${assetType.displayName.uppercase()} STYLES (${filteredStyles.size} / 100)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.Bold
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(filteredStyles, key = { it.id }) { spec ->
                        val selected = styleId == spec.id
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                width = if (selected) 2.2.dp else 1.2.dp,
                                color = if (selected) MarathonVolt else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .width(124.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { styleId = spec.id }
                                .testTag("keygen_style_${spec.id}")
                        ) {
                            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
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

                // 3D Preset Emblem Symbol + Language
                Text(
                    text = "3D EMBOSSED EMBLEM",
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
                    PresetSymbol.entries.forEach { sym ->
                        FilterChip(
                            selected = presetSymbolId == sym.id,
                            onClick = { presetSymbolId = sym.id },
                            label = { Text(sym.displayName, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Text(
                    text = "LANGUAGE",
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
                    CardLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = language == lang,
                            onClick = { language = lang },
                            label = { Text(lang.nativeName, style = MaterialTheme.typography.labelSmall) }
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Embed 3D Raised Hash QR", style = MaterialTheme.typography.labelMedium)
                    Switch(checked = enableQr, onCheckedChange = { enableQr = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Enable NFC Contactless Key Token", style = MaterialTheme.typography.labelMedium)
                    Switch(checked = enableNfc, onCheckedChange = { enableNfc = it })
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
                    border = BorderStroke(2.dp, LightInk),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MarathonVolt,
                        contentColor = LightInk
                    ),
                    modifier = Modifier
                        .weight(1.4f)
                        .height(50.dp)
                        .testTag("keygen_mint_button")
                ) {
                    Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("MINT ${assetType.shortLabel}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}
