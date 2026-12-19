package com.example.data.model

import com.squareup.moshi.JsonClass
import java.util.UUID

enum class HudThemePreset(val displayName: String, val tagline: String) {
    SYNTH_FUSION("Synth Fusion", "Obsidian · Acid Volt · Laser Cyan · Magenta"),
    MARATHON_TACTICAL("Marathon Tactical", "Carbon · Acid Volt · Hazard Red"),
    EDGERUNNERS_NEON("Edgerunners Neon", "Night Void · Cyber Yellow · Hot Magenta"),
    TRON_GRID("Tron Grid", "Pitch Black · Electric Cyan · Ice White")
}

enum class PassCategory(
    val displayName: String,
    val shortLabel: String,
    val supportsNfcDefault: Boolean
) {
    WALLET_SHORTCUT("Wallet Shortcut", "Pay Bridge", false),
    CONTACTLESS_TOKEN("Contactless Token", "NFC Token", true),
    TRANSIT_ACCESS("Transit & Access", "Transit/Key", true),
    BOARDING_PASS("Boarding Pass", "Flight", false),
    EVENT_TICKET("Event Ticket", "Ticket", false),
    LOYALTY_GIFT("Loyalty & Gift", "Loyalty", false),
    PERSONAL_INFO("Personal Info", "Personal", false)
}

enum class BarcodeType(val displayName: String) {
    QR_CODE("QR Code"),
    DATA_MATRIX("Data Matrix"),
    AZTEC("Aztec"),
    PDF_417("PDF417"),
    CODE_128("Code 128"),
    EAN_13("EAN-13"),
    NONE("No Barcode");

    val is2DSquare: Boolean
        get() = this == QR_CODE || this == DATA_MATRIX || this == AZTEC
}

enum class HoloSkinStyle(val displayName: String) {
    CIRCUIT_PRISM("Circuit Prism"),
    MARATHON_GRID("Tactical Grid"),
    NEON_WAVE("Cyber Wave"),
    TRON_LASER("Tron Laser"),
    CARBON_HEX("Carbon Hex")
}

enum class CardColorLayout(val displayName: String) {
    TRI_STRIPE("Tri-Color Bands"),
    DIAGONAL_SLASH("Diagonal Slash"),
    HORIZONTAL_SPLIT("Top / Bottom Split"),
    VERTICAL_SPLIT("Left / Right Split"),
    FRAMED_INSET("Framed Block"),
    SOLID_BAND("Base + Accent Band")
}

enum class ShortcutTarget(val displayName: String) {
    NONE("None"),
    GOOGLE_WALLET("Google Wallet"),
    SAMSUNG_WALLET("Samsung Wallet"),
    NFC_SETTINGS("Android NFC Settings")
}

enum class AnchorKind {
    EMV_CHIP,
    CONTACTLESS,
    NETWORK_LOGO,
    BARCODE_2D,
    BARCODE_1D
}

@JsonClass(generateAdapter = true)
data class CardTextPlacement(
    val text: String,
    val role: String = "INFO", // ISSUER, NUMBER, HOLDER, DATE, FIELD, NOTE, TIER
    val normX: Float,
    val normY: Float,
    val normW: Float,
    val normH: Float,
    val isEmbossed: Boolean = false,
    val isMetallicInk: Boolean = false,
    val colorHex: Long = 0xFF0E1118
)

@JsonClass(generateAdapter = true)
data class CardAnchorBox(
    val kind: AnchorKind,
    val label: String = "",
    val normX: Float,
    val normY: Float,
    val normW: Float,
    val normH: Float
)

@JsonClass(generateAdapter = true)
data class WalletPass(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val issuer: String,
    val subtitle: String = "",
    val category: PassCategory,
    val assetType: AssetType = AssetType.CARD,
    val formFactorIndex: Int = 0,
    val styleId: Int = 0,
    val patternMotif: PatternMotif = PatternMotif.TACTICAL_GRID,
    val fontStyle: CardFontStyle = CardFontStyle.AUDIOWIDE,
    val language: CardLanguage = CardLanguage.ENGLISH,
    val presetSymbolId: String = "",
    val customFrontText: String = "",
    val customBackText: String = "",
    val frontFreehandData: String = "",
    val backFreehandData: String = "",
    val keyAlgorithm: String = "",
    val keyHashHex: String = "",
    val isPinned: Boolean = false,
    val hasChip: Boolean = false,
    val hasMagstripe: Boolean = false,
    val isNfcEnabled: Boolean = false,
    val virtualTokenId: String = "",
    val hceAid: String = "F04B5259505401",
    val hceSecretHex: String = "",
    val atc: Int = 1,
    val ndefPayload: String = "",
    val barcodeType: BarcodeType = BarcodeType.NONE,
    val barcodeValue: String = "",
    val backBarcodeType: BarcodeType = BarcodeType.NONE,
    val backBarcodeValue: String = "",
    val backNotes: String = "",
    val fields: Map<String, String> = emptyMap(),
    val primaryHex: Long = 0xFFC8FF00,
    val secondaryHex: Long = 0xFFB0EE00,
    val accentHex: Long = 0xFF0B0D12,
    val skinStyle: HoloSkinStyle = HoloSkinStyle.MARATHON_GRID,
    val colorLayout: CardColorLayout = CardColorLayout.TRI_STRIPE,
    val customSymbolData: String = "",
    val customSymbolLabel: String = "",
    val symbolPosX: Float = 0.80f,
    val symbolPosY: Float = 0.24f,
    val symbolScale: Float = 0.20f,
    val shortcutTarget: ShortcutTarget = ShortcutTarget.NONE,
    val isDefaultTapShortcut: Boolean = false,
    val notes: String = "",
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
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

enum class TapLogDirection(val displayName: String) {
    HCE_EMULATED("NFC Emulated"),
    TERMINAL_VERIFIED("Terminal Verified"),
    TAG_SCANNED("NFC Tag Read"),
    BARCODE_SCANNED("Barcode Scanned"),
    WALLET_HANDOFF("Wallet Handoff"),
    LOOPBACK_TEST("Loopback Test")
}

@JsonClass(generateAdapter = true)
data class TapLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestamp: Long = System.currentTimeMillis(),
    val direction: TapLogDirection,
    val passTitle: String,
    val summary: String,
    val cryptogramPreview: String = "",
    val atc: Int = 0,
    val statusWord: String = "90 00",
    val apduTrace: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class VaultBackupPayload(
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val passes: List<WalletPass>,
    val logs: List<TapLogEntry>
)

@JsonClass(generateAdapter = true)
data class EncryptedBackupEnvelope(
    val format: String = "kryptvault-v1",
    val saltBase64: String,
    val ciphertext: String
)
