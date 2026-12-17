package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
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
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.model.BarcodeType
import com.example.data.model.HoloSkinStyle
import com.example.data.model.PassCategory
import com.example.data.model.ShortcutTarget
import com.example.data.model.WalletPass
import com.example.nfc.KryptHceProtocol
import com.example.security.VaultCryptoEngine
import com.example.ui.components.ChamferedHudPanel
import com.example.ui.components.CyberGridBackdrop
import com.example.ui.components.HoloPassCard
import com.example.ui.theme.LightInk
import com.example.util.BarcodeEngine
import com.example.util.ClonedCardData
import com.example.util.DecodedBarcode
import java.util.concurrent.Executors

private data class SkinPresetColor(
    val label: String,
    val primary: Long,
    val secondary: Long,
    val accent: Long
)

private val SKIN_PRESETS = listOf(
    SkinPresetColor("Acid Volt", 0xFFC8FF00, 0xFFB0EE00, 0xFF0B0D12),
    SkinPresetColor("Signal Red", 0xFFFF3B00, 0xFFFF5E1A, 0xFFC8FF00),
    SkinPresetColor("Hyper Cobalt", 0xFF0057FF, 0xFF2974FF, 0xFFC8FF00),
    SkinPresetColor("Arctic Chalk", 0xFFF3F6FA, 0xFFE2E8F2, 0xFF0057FF),
    SkinPresetColor("Laser Cyan", 0xFF00ECFF, 0xFF00C4FF, 0xFF0B0D12)
)

@Composable
fun AddPassAndScannerOverlay(
    onClose: () -> Unit,
    onSavePass: (WalletPass) -> Unit,
    onDecodeBarcodeFromPhoto: (Uri, (DecodedBarcode?) -> Unit) -> Unit,
    onCloneCardFromPhoto: (Uri, (ClonedCardData?) -> Unit) -> Unit,
    onCloneCardFromBitmap: (Bitmap, (ClonedCardData?) -> Unit) -> Unit,
    onImportPassFile: (Uri) -> Unit
) {
    val context = LocalContext.current

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Clone Photo, 1 = Manual / NFC, 2 = Live Scan & Import
    var showCameraCapture by remember { mutableStateOf(false) }
    var isAnalyzingPhoto by remember { mutableStateOf(false) }

    BackHandler {
        if (showCameraCapture) {
            showCameraCapture = false
        } else {
            onClose()
        }
    }

    // Shared form state populated directly by real OCR + QR/Barcode + Color cloning or manual input
    var category by remember { mutableStateOf(PassCategory.LOYALTY_GIFT) }
    var title by remember { mutableStateOf("") }
    var issuer by remember { mutableStateOf("") }
    var subtitle by remember { mutableStateOf("") }
    var cardNumber by remember { mutableStateOf("") }
    var barcodeType by remember { mutableStateOf(BarcodeType.NONE) }
    var barcodeValue by remember { mutableStateOf("") }
    var isNfcEnabled by remember { mutableStateOf(false) }
    var isPinned by remember { mutableStateOf(true) }
    var field1Label by remember { mutableStateOf("CARD / ID #") }
    var field1Value by remember { mutableStateOf("") }
    var field2Label by remember { mutableStateOf("INFO") }
    var field2Value by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    var primaryHex by remember { mutableLongStateOf(0xFFC8FF00) }
    var secondaryHex by remember { mutableLongStateOf(0xFFB0EE00) }
    var accentHex by remember { mutableLongStateOf(0xFF0B0D12) }
    var skinStyle by remember { mutableStateOf(HoloSkinStyle.MARATHON_GRID) }
    var shortcutTarget by remember { mutableStateOf(ShortcutTarget.GOOGLE_WALLET) }
    var isDefaultTapShortcut by remember { mutableStateOf(true) }
    var cloneStatusBanner by remember { mutableStateOf<String?>(null) }

    fun applyClonedData(cloned: ClonedCardData) {
        primaryHex = cloned.skin.primaryHex
        secondaryHex = cloned.skin.secondaryHex
        accentHex = cloned.skin.accentHex
        skinStyle = cloned.skin.suggestedStyle
        category = cloned.suggestedCategory
        if (cloned.title.isNotBlank()) title = cloned.title
        if (cloned.issuer.isNotBlank()) issuer = cloned.issuer
        if (cloned.subtitle.isNotBlank()) subtitle = cloned.subtitle
        if (cloned.detectedNumber.isNotBlank()) cardNumber = cloned.detectedNumber
        if (cloned.barcodeType != BarcodeType.NONE && cloned.barcodeValue.isNotBlank()) {
            barcodeType = cloned.barcodeType
            barcodeValue = cloned.barcodeValue
        }
        val entries = cloned.fields.entries.toList()
        if (entries.isNotEmpty()) {
            field1Label = entries[0].key
            field1Value = entries[0].value
        }
        if (entries.size >= 2) {
            field2Label = entries[1].key
            field2Value = entries[1].value
        }
        if (cloned.rawOcrLines.isNotEmpty()) {
            notes = cloned.rawOcrLines.joinToString("\n")
        }
        cloneStatusBanner = cloned.summaryMessage
    }

    // Proper runtime CAMERA permission launcher before opening in-app CameraX capture
    val cameraPermissionForClone = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showCameraCapture = true
        } else {
            cloneStatusBanner = "Camera permission is needed to take a photo, or use Pick Photo instead."
        }
    }

    // Zero-permission Photo Picker for cloning a card from an existing photo
    val clonePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            isAnalyzingPhoto = true
            cloneStatusBanner = "Reading card text, numbers, QR/barcodes & colors..."
            onCloneCardFromPhoto(uri) { cloned ->
                isAnalyzingPhoto = false
                if (cloned != null) {
                    applyClonedData(cloned)
                } else {
                    cloneStatusBanner = "Could not load selected image. Please try another photo."
                }
            }
        }
    }

    val barcodePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            isAnalyzingPhoto = true
            onCloneCardFromPhoto(uri) { cloned ->
                isAnalyzingPhoto = false
                if (cloned != null) {
                    applyClonedData(cloned)
                    selectedTab = 0
                } else {
                    onDecodeBarcodeFromPhoto(uri) { decoded ->
                        if (decoded != null) {
                            barcodeType = decoded.type
                            barcodeValue = decoded.rawValue
                            if (title.isBlank()) title = "Scanned ${decoded.type.displayName}"
                            if (issuer.isBlank()) issuer = "OPTICAL CAPTURE"
                            cloneStatusBanner = "Decoded ${decoded.type.displayName}: ${decoded.rawValue.take(28)}"
                            selectedTab = 0
                        } else {
                            cloneStatusBanner = "No barcode or text found in selected photo."
                        }
                    }
                }
            }
        }
    }

    val passFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportPassFile(uri)
            onClose()
        }
    }

    val previewPass = WalletPass(
        title = title.ifBlank { "Cloned Card" },
        issuer = issuer.ifBlank { "KRYPTID VAULT" },
        subtitle = subtitle.ifBlank { category.displayName },
        category = category,
        isPinned = isPinned,
        isNfcEnabled = isNfcEnabled,
        virtualTokenId = cardNumber.ifBlank { if (isNfcEnabled) "KRP-AUTO-GEN" else "" },
        barcodeType = barcodeType,
        barcodeValue = barcodeValue,
        fields = buildMap {
            if (category == PassCategory.WALLET_SHORTCUT) {
                put("TARGET", shortcutTarget.displayName.uppercase())
                put("MODE", if (isDefaultTapShortcut) "DEFAULT TAP" else "QUICK LAUNCH")
            } else {
                if (field1Label.isNotBlank() && field1Value.isNotBlank()) put(field1Label, field1Value)
                if (field2Label.isNotBlank() && field2Value.isNotBlank()) put(field2Label, field2Value)
            }
        },
        primaryHex = primaryHex,
        secondaryHex = secondaryHex,
        accentHex = accentHex,
        skinStyle = skinStyle,
        shortcutTarget = if (category == PassCategory.WALLET_SHORTCUT) shortcutTarget else ShortcutTarget.NONE,
        isDefaultTapShortcut = isDefaultTapShortcut,
        notes = notes
    )

    fun saveCurrentCard() {
        val cleanTitle = title.trim().ifBlank { issuer.trim().ifBlank { "Cloned Pass" } }
        val cleanIssuer = issuer.trim().ifBlank { category.shortLabel.uppercase() }
        val cleanNumber = cardNumber.trim()
        val finalFields = buildMap {
            if (category == PassCategory.WALLET_SHORTCUT) {
                put("TARGET", shortcutTarget.displayName.uppercase())
                put("MODE", if (isDefaultTapShortcut) "DEFAULT TAP" else "QUICK LAUNCH")
            }
            if (field1Label.isNotBlank() && field1Value.isNotBlank()) {
                put(field1Label.trim().uppercase(), field1Value.trim())
            } else if (cleanNumber.isNotBlank()) {
                put("CARD / ID #", cleanNumber)
            }
            if (field2Label.isNotBlank() && field2Value.isNotBlank()) {
                put(field2Label.trim().uppercase(), field2Value.trim())
            }
        }
        val finalPass = WalletPass(
            title = cleanTitle,
            issuer = cleanIssuer,
            subtitle = subtitle.trim().ifBlank { category.displayName },
            category = category,
            isPinned = isPinned,
            isNfcEnabled = isNfcEnabled,
            virtualTokenId = cleanNumber.ifBlank {
                if (isNfcEnabled) VaultCryptoEngine.generateVirtualTokenId() else ""
            },
            hceAid = if (category == PassCategory.TRANSIT_ACCESS) {
                KryptHceProtocol.AID_TRANSIT_ACCESS
            } else {
                KryptHceProtocol.AID_CONTACTLESS_TOKEN
            },
            hceSecretHex = if (isNfcEnabled) VaultCryptoEngine.generateRandomHex(32) else "",
            atc = 1,
            ndefPayload = if (isNfcEnabled) "kryptid://pass/${cleanTitle.lowercase().replace(" ", "-")}" else "",
            barcodeType = barcodeType,
            barcodeValue = barcodeValue.trim(),
            fields = finalFields,
            primaryHex = primaryHex,
            secondaryHex = secondaryHex,
            accentHex = accentHex,
            skinStyle = skinStyle,
            shortcutTarget = if (category == PassCategory.WALLET_SHORTCUT) shortcutTarget else ShortcutTarget.NONE,
            isDefaultTapShortcut = isDefaultTapShortcut,
            notes = notes.trim()
        )
        onSavePass(finalPass)
        onClose()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        CyberGridBackdrop()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("close_add_hub_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "CLONE & ADD CARD",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "On-device OCR · QR/Barcode · NFC · .pkpass",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("CLONE PHOTO", style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.testTag("tab_clone_photo")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("MANUAL / NFC", style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.testTag("tab_manual_create")
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("LIVE SCAN", style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.testTag("tab_live_scan")
                )
            }

            when (selectedTab) {
                // --- TAB 0: PHOTO CARD CLONER (REAL OCR + QR/BARCODE + COLORS) ---
                0 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        HoloPassCard(pass = previewPass)

                        // Crash-free CameraX Capture & Photo Picker Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.CAMERA
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        showCameraCapture = true
                                    } else {
                                        cameraPermissionForClone.launch(Manifest.permission.CAMERA)
                                    }
                                },
                                enabled = !isAnalyzingPhoto,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(2.dp, LightInk),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .testTag("holo_snap_camera_button")
                            ) {
                                Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("TAKE PHOTO", style = MaterialTheme.typography.labelLarge)
                            }
                            OutlinedButton(
                                onClick = {
                                    clonePhotoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                enabled = !isAnalyzingPhoto,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .testTag("holo_pick_photo_button")
                            ) {
                                Icon(
                                    Icons.Filled.PhotoLibrary,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    "PICK PHOTO",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }
                        }

                        if (isAnalyzingPhoto) {
                            ChamferedHudPanel(borderColor = MaterialTheme.colorScheme.primary) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.5.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Extracting real card text, numbers, QR/barcode & colors on-device...",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        } else if (cloneStatusBanner != null) {
                            ChamferedHudPanel(
                                borderColor = MaterialTheme.colorScheme.primary,
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = cloneStatusBanner!!,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        // Real Editable Cloned Card Fields
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Card Title / Holder Name") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pass_title_input")
                        )

                        OutlinedTextField(
                            value = issuer,
                            onValueChange = { issuer = it },
                            label = { Text("Issuer / Brand / Venue") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pass_issuer_input")
                        )

                        OutlinedTextField(
                            value = cardNumber,
                            onValueChange = { cardNumber = it },
                            label = { Text("Embossed Card / Member / Pass Number") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pass_number_input")
                        )

                        // Detected / Editable QR & Barcode Section
                        Text(
                            text = "QR CODE / BARCODE",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(BarcodeType.entries) { bt ->
                                FilterChip(
                                    selected = barcodeType == bt,
                                    onClick = { barcodeType = bt },
                                    label = { Text(bt.displayName) }
                                )
                            }
                        }
                        if (barcodeType != BarcodeType.NONE) {
                            OutlinedTextField(
                                value = barcodeValue,
                                onValueChange = { barcodeValue = it },
                                label = { Text("QR / Barcode Data") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pass_barcode_value_input")
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = field1Label,
                                onValueChange = { field1Label = it },
                                label = { Text("Detail 1 Label") },
                                singleLine = true,
                                modifier = Modifier.weight(0.45f)
                            )
                            OutlinedTextField(
                                value = field1Value,
                                onValueChange = { field1Value = it },
                                label = { Text("Detail 1 Value") },
                                singleLine = true,
                                modifier = Modifier.weight(0.55f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = field2Label,
                                onValueChange = { field2Label = it },
                                label = { Text("Detail 2 Label") },
                                singleLine = true,
                                modifier = Modifier.weight(0.45f)
                            )
                            OutlinedTextField(
                                value = field2Value,
                                onValueChange = { field2Value = it },
                                label = { Text("Detail 2 Value") },
                                singleLine = true,
                                modifier = Modifier.weight(0.55f)
                            )
                        }

                        OutlinedTextField(
                            value = notes,
                            onValueChange = { notes = it },
                            label = { Text("Recognized Card Text / Notes") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )

                        HoloStylePickerSection(
                            selectedStyle = skinStyle,
                            onSelectStyle = { skinStyle = it },
                            selectedAccent = accentHex,
                            onSelectPreset = { p ->
                                primaryHex = p.primary
                                secondaryHex = p.secondary
                                accentHex = p.accent
                            }
                        )

                        Button(
                            onClick = { saveCurrentCard() },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(2.dp, LightInk),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("save_pass_button")
                        ) {
                            Text("SAVE CLONED CARD TO VAULT", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                // --- TAB 1: MANUAL / NFC TOKEN / SYSTEM PAY BRIDGE ---
                1 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        HoloPassCard(pass = previewPass)

                        Text(
                            text = "CARD CATEGORY",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(PassCategory.entries) { cat ->
                                FilterChip(
                                    selected = category == cat,
                                    onClick = {
                                        category = cat
                                        isNfcEnabled = cat.supportsNfcDefault
                                    },
                                    label = { Text(cat.shortLabel) }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Card Title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = issuer,
                            onValueChange = { issuer = it },
                            label = { Text("Issuer / Brand") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = cardNumber,
                            onValueChange = { cardNumber = it },
                            label = { Text("Card / Member / Token Number") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = subtitle,
                            onValueChange = { subtitle = it },
                            label = { Text("Subtitle (Optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (category == PassCategory.WALLET_SHORTCUT) {
                            Text(
                                text = "SYSTEM WALLET TARGET",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(listOf(ShortcutTarget.GOOGLE_WALLET, ShortcutTarget.SAMSUNG_WALLET, ShortcutTarget.NFC_SETTINGS)) { target ->
                                    FilterChip(
                                        selected = shortcutTarget == target,
                                        onClick = { shortcutTarget = target },
                                        label = { Text(target.displayName) }
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Default Background Tap Card", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Tap phone directly while kryptID stays on screen",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(checked = isDefaultTapShortcut, onCheckedChange = { isDefaultTapShortcut = it })
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Enable Real NFC HCE Token", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Generate local HMAC-SHA256 ISO-DEP key for contactless taps",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(checked = isNfcEnabled, onCheckedChange = { isNfcEnabled = it })
                            }
                        }

                        HoloStylePickerSection(
                            selectedStyle = skinStyle,
                            onSelectStyle = { skinStyle = it },
                            selectedAccent = accentHex,
                            onSelectPreset = { p ->
                                primaryHex = p.primary
                                secondaryHex = p.secondary
                                accentHex = p.accent
                            }
                        )

                        Button(
                            onClick = { saveCurrentCard() },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(2.dp, LightInk),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("save_holo_shortcut_button")
                        ) {
                            Text("SAVE TO ENCRYPTED VAULT", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                // --- TAB 2: LIVE CAMERAX BARCODE STREAM & .PKPASS FILE IMPORT ---
                2 -> {
                    LiveCameraScanAndImportTab(
                        onBarcodeDecoded = { decoded ->
                            barcodeType = decoded.type
                            barcodeValue = decoded.rawValue
                            if (cardNumber.isBlank() && decoded.rawValue.length <= 28 && !decoded.rawValue.startsWith("http", true)) {
                                cardNumber = decoded.rawValue
                            }
                            if (title.isBlank()) title = "Scanned ${decoded.type.displayName}"
                            if (issuer.isBlank()) issuer = "OPTICAL SCAN"
                            category = PassCategory.LOYALTY_GIFT
                            cloneStatusBanner = "Locked onto ${decoded.type.displayName}: ${decoded.rawValue.take(32)}"
                            selectedTab = 0
                        },
                        onPickBarcodePhoto = {
                            barcodePhotoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onImportFile = {
                            passFilePicker.launch(arrayOf("*/*"))
                        }
                    )
                }
            }
        }

        // Full-Screen Crash-Free In-App CameraX Card Photo Capture Overlay
        if (showCameraCapture) {
            CardPhotoCaptureOverlay(
                onClose = { showCameraCapture = false },
                onPhotoCaptured = { capturedBitmap ->
                    showCameraCapture = false
                    isAnalyzingPhoto = true
                    cloneStatusBanner = "Reading card text, numbers, QR/barcodes & colors..."
                    onCloneCardFromBitmap(capturedBitmap) { cloned ->
                        isAnalyzingPhoto = false
                        runCatching { capturedBitmap.recycle() }
                        if (cloned != null) {
                            applyClonedData(cloned)
                        } else {
                            cloneStatusBanner = "Photo captured, but could not analyze. Try better lighting."
                        }
                    }
                },
                onCaptureError = { msg ->
                    showCameraCapture = false
                    cloneStatusBanner = msg
                }
            )
        }
    }
}

/**
 * Full-resolution in-app CameraX ImageCapture viewfinder for photographing physical cards.
 * Uses CameraX directly inside the app so it never throws SecurityException on ACTION_IMAGE_CAPTURE,
 * never backgrounds the app, and captures sharp full-resolution photos for OCR + QR scanning.
 */
@Composable
private fun CardPhotoCaptureOverlay(
    onClose: () -> Unit,
    onPhotoCaptured: (Bitmap) -> Unit,
    onCaptureError: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var isTaking by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { executor.shutdown() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener(
                    {
                        runCatching {
                            val cameraProvider = cameraProviderFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val capture = ImageCapture.Builder()
                                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                .build()
                            imageCapture = capture
                            cameraProvider.unbindAll()
                            val selector = if (cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                                CameraSelector.DEFAULT_BACK_CAMERA
                            } else {
                                CameraSelector.DEFAULT_FRONT_CAMERA
                            }
                            cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                        }.onFailure { err ->
                            onCaptureError("Camera unavailable: ${err.message ?: "Use Pick Photo instead"}")
                        }
                    },
                    ContextCompat.getMainExecutor(ctx)
                )
                previewView
            }
        )

        // Top close bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
            ) {
                Text(
                    text = "ALIGN CARD INSIDE FRAME",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }

            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                    .testTag("close_camera_capture_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close Camera",
                    tint = Color.White
                )
            }
        }

        // Card-aspect alignment reticle in center
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(0.86f)
                .height(215.dp)
                .border(
                    width = 2.6.dp,
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(16.dp)
                )
        )

        // Bottom Capture Shutter Button
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = {
                    val capture = imageCapture
                    if (capture == null) {
                        onCaptureError("Camera still initializing. Try again.")
                        return@Button
                    }
                    isTaking = true
                    capture.takePicture(
                        executor,
                        object : ImageCapture.OnImageCapturedCallback() {
                            override fun onCaptureSuccess(image: ImageProxy) {
                                val rotatedBitmap = try {
                                    val raw = image.toBitmap()
                                    val rotation = image.imageInfo.rotationDegrees
                                    if (rotation != 0) {
                                        val m = Matrix().apply { postRotate(rotation.toFloat()) }
                                        val rotated = Bitmap.createBitmap(
                                            raw, 0, 0, raw.width, raw.height, m, true
                                        )
                                        if (rotated !== raw) raw.recycle()
                                        rotated
                                    } else {
                                        raw
                                    }
                                } catch (e: Exception) {
                                    null
                                } finally {
                                    image.close()
                                }

                                ContextCompat.getMainExecutor(context).execute {
                                    isTaking = false
                                    if (rotatedBitmap != null) {
                                        onPhotoCaptured(rotatedBitmap)
                                    } else {
                                        onCaptureError("Could not process captured frame. Please retry.")
                                    }
                                }
                            }

                            override fun onError(exception: ImageCaptureException) {
                                ContextCompat.getMainExecutor(context).execute {
                                    isTaking = false
                                    onCaptureError("Capture failed: ${exception.message ?: "Retry or use Pick Photo"}")
                                }
                            }
                        }
                    )
                },
                enabled = !isTaking,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(2.dp, LightInk),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .testTag("capture_card_shutter_button")
            ) {
                if (isTaking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("CAPTURING...", style = MaterialTheme.typography.labelLarge)
                } else {
                    Icon(Icons.Filled.CameraAlt, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("CAPTURE & CLONE CARD", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun HoloStylePickerSection(
    selectedStyle: HoloSkinStyle,
    onSelectStyle: (HoloSkinStyle) -> Unit,
    selectedAccent: Long,
    onSelectPreset: (SkinPresetColor) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "CARD PATTERN",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.secondary
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(HoloSkinStyle.entries) { style ->
                FilterChip(
                    selected = selectedStyle == style,
                    onClick = { onSelectStyle(style) },
                    label = { Text(style.displayName) }
                )
            }
        }
        Text(
            text = "QUICK MARATHON COLORS",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.secondary
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(SKIN_PRESETS) { preset ->
                val active = selectedAccent == preset.accent
                Surface(
                    onClick = { onSelectPreset(preset) },
                    shape = RoundedCornerShape(10.dp),
                    color = Color(preset.primary),
                    border = BorderStroke(
                        width = if (active) 2.4.dp else 1.5.dp,
                        color = LightInk
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .background(Color(preset.accent), RoundedCornerShape(3.dp))
                        )
                        val chipBg = Color(preset.primary)
                        val chipInk = if (
                            (chipBg.red * 0.299f + chipBg.green * 0.587f + chipBg.blue * 0.114f) > 0.55f
                        ) LightInk else Color.White
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = chipInk,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveCameraScanAndImportTab(
    onBarcodeDecoded: (DecodedBarcode) -> Unit,
    onPickBarcodePhoto: () -> Unit,
    onImportFile: () -> Unit
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "LIVE QR & BARCODE SCANNER",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )

        if (hasCameraPermission) {
            CameraXBarcodePreview(
                onBarcodeDecoded = onBarcodeDecoded,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(270.dp)
            )
        } else {
            ChamferedHudPanel(borderColor = MaterialTheme.colorScheme.outline) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.QrCodeScanner,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = "Allow camera access to scan live QR, Aztec, PDF417 boarding passes, or store barcodes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(2.dp, LightInk),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("grant_camera_button")
                    ) {
                        Text("ENABLE CAMERA SCANNER", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        ChamferedHudPanel(borderColor = MaterialTheme.colorScheme.outline) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "PHOTO & PASS FILE IMPORT",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
                OutlinedButton(
                    onClick = onPickBarcodePhoto,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("pick_barcode_photo_button")
                ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.onBackground)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("CLONE FROM PHOTO / SCREENSHOT", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onBackground)
                }

                OutlinedButton(
                    onClick = onImportFile,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("import_pkpass_button")
                ) {
                    Icon(Icons.Filled.FileOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("IMPORT .PKPASS OR .JSON PASS FILE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun CameraXBarcodePreview(
    onBarcodeDecoded: (DecodedBarcode) -> Unit,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    var alreadyDecoded by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { executor.shutdown() }
    }

    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color.Black)
            .border(2.dp, MaterialTheme.colorScheme.primary, shape)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener(
                    {
                        runCatching {
                            val cameraProvider = cameraProviderFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            @Suppress("DEPRECATION")
                            val analysis = ImageAnalysis.Builder()
                                .setTargetResolution(Size(960, 720))
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()

                            analysis.setAnalyzer(executor) { imageProxy ->
                                try {
                                    if (!alreadyDecoded) {
                                        val plane = imageProxy.planes.firstOrNull()
                                        if (plane != null) {
                                            val buf = plane.buffer
                                            val bytes = ByteArray(buf.remaining())
                                            buf.get(bytes)
                                            val decoded = BarcodeEngine.decodeBarcodeFromYuv(
                                                bytes,
                                                imageProxy.width,
                                                imageProxy.height
                                            )
                                            if (decoded != null) {
                                                alreadyDecoded = true
                                                ContextCompat.getMainExecutor(ctx).execute {
                                                    onBarcodeDecoded(decoded)
                                                }
                                            }
                                        }
                                    }
                                } finally {
                                    imageProxy.close()
                                }
                            }

                            cameraProvider.unbindAll()
                            val selector = if (cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                                CameraSelector.DEFAULT_BACK_CAMERA
                            } else {
                                CameraSelector.DEFAULT_FRONT_CAMERA
                            }
                            cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                        }
                    },
                    ContextCompat.getMainExecutor(ctx)
                )
                previewView
            }
        )

        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(width = 210.dp, height = 140.dp)
                .border(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
        )
        Surface(
            color = Color.Black.copy(alpha = 0.72f),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(10.dp)
        ) {
            Text(
                text = "ALIGN QR · AZTEC · PDF417 · BARCODE",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}
