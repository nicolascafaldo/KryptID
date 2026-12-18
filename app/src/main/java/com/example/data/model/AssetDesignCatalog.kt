package com.example.data.model

/**
 * Physical 3D asset category: full-size Card or compact Key Gen hardware (Chip, Tag, Coin).
 */
enum class AssetType(val displayName: String, val shortLabel: String) {
    CARD("Card", "CARD"),
    CHIP("Key Chip", "CHIP"),
    TAG("Key Tag", "TAG"),
    COIN("Key Coin", "COIN")
}

/**
 * Typography / text styles for raised 3D embossed lettering & numbering (Audiowide stock default).
 */
enum class CardFontStyle(val displayName: String) {
    AUDIOWIDE("Audiowide"),
    ORBITRON_CYBER("Cyber Display"),
    JETBRAINS_MONO("Terminal Mono"),
    SPACE_GROTESK("Modern Sans"),
    CLASSIC_SERIF("Classic Serif"),
    BOLD_STENCIL("Heavy Stencil"),
    WIDE_MINIMAL("Wide Minimal"),
    CONDENSED_TECH("Condensed Tech"),
    ITALIC_SIGNATURE("Italic Script")
}

/**
 * 12 supported languages for localized card/key stamps, face labels, and badges.
 */
enum class CardLanguage(
    val displayName: String,
    val nativeName: String,
    val frontWord: String,
    val backWord: String,
    val keyWord: String,
    val verifiedWord: String
) {
    ENGLISH("English", "EN", "FRONT", "BACK", "KEY", "VERIFIED"),
    SPANISH("Spanish", "ES", "FRENTE", "REVERSO", "CLAVE", "VERIFICADO"),
    FRENCH("French", "FR", "RECTO", "VERSO", "CLÉ", "VÉRIFIÉ"),
    GERMAN("German", "DE", "VORNE", "RÜCKSEITE", "SCHLÜSSEL", "GEPRÜFT"),
    JAPANESE("Japanese", "日本語", "表面", "裏面", "鍵", "認証済"),
    KOREAN("Korean", "한국어", "앞면", "뒷면", "키", "인증됨"),
    CHINESE("Chinese", "中文", "正面", "背面", "密钥", "已验证"),
    ARABIC("Arabic", "العربية", "أمام", "خلف", "مفتاح", "موثق"),
    RUSSIAN("Russian", "RU", "ЛИЦО", "ОБОРОТ", "КЛЮЧ", "ПРОВЕРЕНО"),
    GREEK("Greek", "EL", "ΟΨΗ", "ΠΙΣΩ", "ΚΛΕΙΔΙ", "ΕΓΚΥΡΟ"),
    PORTUGUESE("Portuguese", "PT", "FRENTE", "VERSO", "CHAVE", "VERIFICADO"),
    ITALIAN("Italian", "IT", "FRONTE", "RETRO", "CHIAVE", "VERIFICATO")
}

/**
 * 12 distinct procedural surface motifs rendered onto 3D textures + normal maps.
 */
enum class PatternMotif(val displayName: String) {
    CIRCUIT_TRACES("Circuit Traces"),
    TACTICAL_GRID("Tactical Grid"),
    LASER_SCAN("Laser Scanlines"),
    CONCENTRIC_WAVE("Concentric Wave"),
    CARBON_HEX("Carbon Hex"),
    GUILLOCHE_ROSETTE("Guilloche Rosette"),
    TOPO_CONTOURS("Topo Contours"),
    HAZARD_CHEVRON("Hazard Chevron"),
    STARBURST_RADIAL("Starburst Radial"),
    DOT_MATRIX("Dot Matrix"),
    BRUSHED_METAL("Brushed Metal"),
    MINIMAL_CLEAN("Minimal Matte")
}

/**
 * Border & bevel framing architectures used across the 100-style catalogs.
 */
enum class BorderStyle(val displayName: String) {
    SINGLE_GROOVE("Inset Groove"),
    DOUBLE_FRAME("Double Frame"),
    CORNER_BRACKETS("Corner Brackets"),
    TICK_RULER("Tactical Ticks"),
    CLEAN_EDGE("Clean Rim")
}

/**
 * Descriptor for one physical 3D shape / form factor (10 per AssetType = 40 total 3D shapes).
 */
data class FormFactorSpec(
    val index: Int,
    val assetType: AssetType,
    val name: String,
    val subtitle: String,
    val halfWidth: Float,
    val halfHeight: Float,
    val halfDepth: Float
)

/**
 * Descriptor for one complete visual Style & Theme (100 distinct styles per AssetType = 400 total!).
 */
data class AssetStyleSpec(
    val id: Int, // 0..99
    val assetType: AssetType,
    val name: String,
    val family: String,
    val primaryHex: Long,
    val secondaryHex: Long,
    val accentHex: Long,
    val colorLayout: CardColorLayout,
    val motif: PatternMotif,
    val borderStyle: BorderStyle,
    val fontStyle: CardFontStyle,
    val specularStrength: Float,
    val shininess: Float
)

/**
 * Built-in 3D embossed preset emblem symbols selectable in the Card Editor & Key Gen Engine.
 */
enum class PresetSymbol(val id: String, val displayName: String) {
    NONE("", "None"),
    CROWN("crown", "Crown"),
    SHIELD("shield", "Shield"),
    BOLT("bolt", "Lightning"),
    STAR("star", "Star"),
    DIAMOND("diamond", "Diamond"),
    HEX_CORE("hex_core", "Hex Core"),
    KEY_BIT("key_bit", "Vault Key"),
    EYE("eye", "Sentinel Eye"),
    INFINITY("infinity", "Infinity"),
    COMPASS("compass", "Compass"),
    FLAME("flame", "Flame"),
    ATOM("atom", "Atom"),
    TARGET("target", "Crosshair"),
    PYRAMID("pyramid", "Pyramid"),
    GLOBE("globe", "Globe"),
    CHIP_SIGIL("chip_sigil", "Silicon"),
    LOCK_SIGIL("lock_sigil", "Padlock"),
    WAVE_CREST("wave_crest", "Wave Crest"),
    WING("wing", "Apex Wing"),
    CRESCENT("crescent", "Eclipse"),
    ANCHOR("anchor", "Anchor"),
    HELIX("helix", "Helix"),
    LOTUS("lotus", "Lotus"),
    TERMINAL("terminal", "Terminal")
}

/**
 * Master procedural catalog providing:
 * - 10 distinct 3D Form Factors for Cards, 10 for Chips, 10 for Tags, 10 for Coins (40 3D asset shapes)
 * - 100 distinct named Styles & Themes for Cards
 * - 100 dedicated named Styles & Themes for Chips
 * - 100 dedicated named Styles & Themes for Tags
 * - 100 dedicated named Styles & Themes for Coins
 */
object AssetDesignCatalog {

    // ======================== 40 DISTINCT 3D FORM FACTORS ========================

    val cardFormFactors: List<FormFactorSpec> = listOf(
        FormFactorSpec(0, AssetType.CARD, "ISO Classic Slab", "Standard 1.586:1 beveled card", 0.793f, 0.500f, 0.044f),
        FormFactorSpec(1, AssetType.CARD, "Octa Tactical", "45° armored chamfer corners", 0.793f, 0.500f, 0.048f),
        FormFactorSpec(2, AssetType.CARD, "Cyber Notched", "Asymmetric notched data blade", 0.793f, 0.500f, 0.046f),
        FormFactorSpec(3, AssetType.CARD, "Vertical Badge", "Portrait ID with lanyard slot", 0.500f, 0.760f, 0.044f),
        FormFactorSpec(4, AssetType.CARD, "Slim Alloy Blade", "Ultra-wide thin metal card", 0.855f, 0.455f, 0.030f),
        FormFactorSpec(5, AssetType.CARD, "Armored Vault", "Heavy dual-bevel thick plate", 0.785f, 0.505f, 0.068f),
        FormFactorSpec(6, AssetType.CARD, "Hex Shield Card", "Elongated hexagonal crest", 0.820f, 0.490f, 0.046f),
        FormFactorSpec(7, AssetType.CARD, "Aero Capsule", "Full-radius pill ends", 0.810f, 0.470f, 0.044f),
        FormFactorSpec(8, AssetType.CARD, "Stepped Keycard", "Industrial shoulder keycard", 0.805f, 0.495f, 0.046f),
        FormFactorSpec(9, AssetType.CARD, "Square Smart Pass", "Compact wide-square slab", 0.640f, 0.570f, 0.048f)
    )

    val chipFormFactors: List<FormFactorSpec> = listOf(
        FormFactorSpec(0, AssetType.CHIP, "QFN Micro Package", "Square IC with 3D side pins", 0.460f, 0.460f, 0.066f),
        FormFactorSpec(1, AssetType.CHIP, "Octa Silicon Die", "8-sided beveled silicon die", 0.470f, 0.470f, 0.064f),
        FormFactorSpec(2, AssetType.CHIP, "Wafer Core Module", "Rounded ceramic wafer tile", 0.455f, 0.455f, 0.058f),
        FormFactorSpec(3, AssetType.CHIP, "DIP Security IC", "Wide dual-inline pinned chip", 0.560f, 0.370f, 0.064f),
        FormFactorSpec(4, AssetType.CHIP, "Hex Neural Core", "6-sided processor module", 0.490f, 0.465f, 0.066f),
        FormFactorSpec(5, AssetType.CHIP, "Diamond Quantum", "4-point diamond crypto die", 0.495f, 0.495f, 0.062f),
        FormFactorSpec(6, AssetType.CHIP, "Shielded Enclave", "Armored thick vault chip", 0.460f, 0.495f, 0.078f),
        FormFactorSpec(7, AssetType.CHIP, "Nano-SIM Blade", "Notched corner SIM module", 0.520f, 0.390f, 0.050f),
        FormFactorSpec(8, AssetType.CHIP, "Stepped Embedded", "Dual-tier notched silicon", 0.500f, 0.440f, 0.068f),
        FormFactorSpec(9, AssetType.CHIP, "Bio-Chip Capsule", "Pill-shaped transceiver core", 0.540f, 0.340f, 0.060f)
    )

    val tagFormFactors: List<FormFactorSpec> = listOf(
        FormFactorSpec(0, AssetType.TAG, "Military Dog-Tag", "Rounded slab + keyring eyelet", 0.390f, 0.590f, 0.048f),
        FormFactorSpec(1, AssetType.TAG, "Teardrop RFID Fob", "Tapered transit keyfob", 0.410f, 0.570f, 0.058f),
        FormFactorSpec(2, AssetType.TAG, "Hex Keyfob", "6-sided tactical fob + ring", 0.430f, 0.540f, 0.056f),
        FormFactorSpec(3, AssetType.TAG, "Heraldic Shield", "Pointed crest security tag", 0.420f, 0.580f, 0.054f),
        FormFactorSpec(4, AssetType.TAG, "Capsule Keyfob", "Pill transit tag + eyelet", 0.360f, 0.600f, 0.060f),
        FormFactorSpec(5, AssetType.TAG, "Beveled Luggage", "Chamfered corner access tag", 0.400f, 0.580f, 0.052f),
        FormFactorSpec(6, AssetType.TAG, "Diamond Pendant", "Faceted diamond key tag", 0.460f, 0.570f, 0.054f),
        FormFactorSpec(7, AssetType.TAG, "Carabiner Clip Tab", "Wide-shoulder clip fob", 0.440f, 0.560f, 0.058f),
        FormFactorSpec(8, AssetType.TAG, "Chevron Marker", "Directional arrow access tag", 0.430f, 0.570f, 0.052f),
        FormFactorSpec(9, AssetType.TAG, "Octa Vault Tag", "Octagonal armored key tag", 0.430f, 0.550f, 0.062f)
    )

    val coinFormFactors: List<FormFactorSpec> = listOf(
        FormFactorSpec(0, AssetType.COIN, "Sovereign Round", "Classic 24-reed milled coin", 0.510f, 0.510f, 0.066f),
        FormFactorSpec(1, AssetType.COIN, "Heavy Bullion", "Extra-thick double-rim mint", 0.510f, 0.510f, 0.088f),
        FormFactorSpec(2, AssetType.COIN, "Octagon Medallion", "8-sided sovereign token", 0.515f, 0.515f, 0.068f),
        FormFactorSpec(3, AssetType.COIN, "Decagon Mint", "10-sided geometric coin", 0.515f, 0.515f, 0.066f),
        FormFactorSpec(4, AssetType.COIN, "Dodecagon Crest", "12-sided imperial coin", 0.515f, 0.515f, 0.066f),
        FormFactorSpec(5, AssetType.COIN, "Scalloped Collector", "12-lobe fluted edge coin", 0.520f, 0.520f, 0.064f),
        FormFactorSpec(6, AssetType.COIN, "Hex Vault Token", "6-sided heavy crypto token", 0.520f, 0.500f, 0.072f),
        FormFactorSpec(7, AssetType.COIN, "Square Mint Coin", "Rounded-square imperial mint", 0.480f, 0.480f, 0.068f),
        FormFactorSpec(8, AssetType.COIN, "Cog Gear Token", "16-tooth mechanical gear coin", 0.525f, 0.525f, 0.070f),
        FormFactorSpec(9, AssetType.COIN, "Imperial Ring Mint", "High-relief milled token coin", 0.510f, 0.510f, 0.074f)
    )

    fun formFactorsFor(type: AssetType): List<FormFactorSpec> = when (type) {
        AssetType.CARD -> cardFormFactors
        AssetType.CHIP -> chipFormFactors
        AssetType.TAG -> tagFormFactors
        AssetType.COIN -> coinFormFactors
    }

    fun formFactorFor(type: AssetType, index: Int): FormFactorSpec {
        val list = formFactorsFor(type)
        return list[index.coerceIn(0, list.lastIndex)]
    }

    // ======================== 400 DISTINCT NAMED STYLES (100 PER TYPE) ========================

    val cardStyles: List<AssetStyleSpec> by lazy { buildCatalogFor(AssetType.CARD) }
    val chipStyles: List<AssetStyleSpec> by lazy { buildCatalogFor(AssetType.CHIP) }
    val tagStyles: List<AssetStyleSpec> by lazy { buildCatalogFor(AssetType.TAG) }
    val coinStyles: List<AssetStyleSpec> by lazy { buildCatalogFor(AssetType.COIN) }

    fun stylesFor(type: AssetType): List<AssetStyleSpec> = when (type) {
        AssetType.CARD -> cardStyles
        AssetType.CHIP -> chipStyles
        AssetType.TAG -> tagStyles
        AssetType.COIN -> coinStyles
    }

    fun styleFor(type: AssetType, styleId: Int): AssetStyleSpec {
        val list = stylesFor(type)
        return list[styleId.coerceIn(0, list.lastIndex)]
    }

    private data class FamilySeed(
        val family: String,
        val prefixes: List<String>,
        val palettes: List<Triple<Long, Long, Long>>,
        val motifs: List<PatternMotif>,
        val layouts: List<CardColorLayout>,
        val borders: List<BorderStyle>,
        val fonts: List<CardFontStyle>,
        val specular: Float,
        val shininess: Float
    )

    private fun buildCatalogFor(type: AssetType): List<AssetStyleSpec> {
        val families = when (type) {
            AssetType.CARD -> cardFamilySeeds()
            AssetType.CHIP -> chipFamilySeeds()
            AssetType.TAG -> tagFamilySeeds()
            AssetType.COIN -> coinFamilySeeds()
        }
        val out = ArrayList<AssetStyleSpec>(100)
        var id = 0
        for (fam in families) {
            for (i in 0 until 10) {
                val pal = fam.palettes[i % fam.palettes.size]
                val name = fam.prefixes[i % fam.prefixes.size]
                out.add(
                    AssetStyleSpec(
                        id = id,
                        assetType = type,
                        name = name,
                        family = fam.family,
                        primaryHex = pal.first,
                        secondaryHex = pal.second,
                        accentHex = pal.third,
                        colorLayout = fam.layouts[i % fam.layouts.size],
                        motif = fam.motifs[i % fam.motifs.size],
                        borderStyle = fam.borders[i % fam.borders.size],
                        fontStyle = fam.fonts[i % fam.fonts.size],
                        specularStrength = (fam.specular + ((i % 3) - 1) * 0.06f).coerceIn(0.22f, 0.98f),
                        shininess = (fam.shininess + ((i % 4) - 1) * 8f).coerceIn(18f, 112f)
                    )
                )
                id++
            }
        }
        return out
    }

    private fun cardFamilySeeds(): List<FamilySeed> = listOf(
        FamilySeed(
            family = "Marathon Tactical",
            prefixes = listOf("Acid Volt", "Hazard Vermilion", "Arctic Signal", "Stealth Lime", "Cobalt Runner", "Solar Strike", "Graphite Vector", "Laser Relay", "Tactical Chalk", "Zero-G Telemetry"),
            palettes = listOf(
                Triple(0xFFC8FF00, 0xFF14171F, 0xFF0057FF),
                Triple(0xFFFF3B00, 0xFF14171F, 0xFFC8FF00),
                Triple(0xFFF3F6FA, 0xFF14171F, 0xFFFF3B00),
                Triple(0xFF14171F, 0xFF282E3A, 0xFFC8FF00),
                Triple(0xFF0057FF, 0xFF0B0D12, 0xFF00ECFF),
                Triple(0xFFFFD000, 0xFF14171F, 0xFFFF3B00),
                Triple(0xFF1E242E, 0xFF0B0D12, 0xFF00ECFF),
                Triple(0xFF00ECFF, 0xFF0B132B, 0xFFC8FF00),
                Triple(0xFFE8EEF5, 0xFF232B38, 0xFF0057FF),
                Triple(0xFF101820, 0xFF0057FF, 0xFFFFD000)
            ),
            motifs = listOf(PatternMotif.TACTICAL_GRID, PatternMotif.HAZARD_CHEVRON, PatternMotif.CIRCUIT_TRACES, PatternMotif.DOT_MATRIX),
            layouts = listOf(CardColorLayout.TRI_STRIPE, CardColorLayout.DIAGONAL_SLASH, CardColorLayout.SOLID_BAND, CardColorLayout.VERTICAL_SPLIT),
            borders = listOf(BorderStyle.TICK_RULER, BorderStyle.CORNER_BRACKETS, BorderStyle.SINGLE_GROOVE),
            fonts = listOf(CardFontStyle.AUDIOWIDE),
            specular = 0.48f, shininess = 38f
        ),
        FamilySeed(
            family = "Luxury Metal",
            prefixes = listOf("Obsidian Titanium", "Brushed Champagne", "Satin Rose Alloy", "Platinum Reserve", "Gunmetal Forge", "Aurum Black", "Silver Ingot", "Bronze Sovereign", "Palladium Mirror", "Tungsten Noir"),
            palettes = listOf(
                Triple(0xFF111318, 0xFF272B36, 0xFFD4AF37),
                Triple(0xFFD8C39E, 0xFF2B261E, 0xFFFFFFFF),
                Triple(0xFFD49A89, 0xFF2A1D1B, 0xFFFFE5DC),
                Triple(0xFFD5DBE3, 0xFF475160, 0xFF0B0D12),
                Triple(0xFF2F3540, 0xFF171A21, 0xFFC0CAD8),
                Triple(0xFF0D0E12, 0xFFD4AF37, 0xFFFFF3C4),
                Triple(0xFFC8CFD8, 0xFF7A8594, 0xFF181C24),
                Triple(0xFF7B5333, 0xFF2E1E12, 0xFFE6B980),
                Triple(0xFFE4E8EE, 0xFF8C97A8, 0xFF222831),
                Triple(0xFF1A1C20, 0xFF393E46, 0xFFE0A800)
            ),
            motifs = listOf(PatternMotif.BRUSHED_METAL, PatternMotif.GUILLOCHE_ROSETTE, PatternMotif.MINIMAL_CLEAN),
            layouts = listOf(CardColorLayout.SOLID_BAND, CardColorLayout.FRAMED_INSET, CardColorLayout.HORIZONTAL_SPLIT),
            borders = listOf(BorderStyle.DOUBLE_FRAME, BorderStyle.CLEAN_EDGE, BorderStyle.SINGLE_GROOVE),
            fonts = listOf(CardFontStyle.AUDIOWIDE),
            specular = 0.86f, shininess = 88f
        ),
        FamilySeed(
            family = "Cyber Grid",
            prefixes = listOf("Tron Circuit", "Hyper Magenta", "Electric Indigo", "Neon Mint", "Ultraviolet Core", "Matrix Emerald", "Plasma Coral", "Synth Sunset", "Arc Reactor", "Quantum Pulse"),
            palettes = listOf(
                Triple(0xFF09121F, 0xFF0E2942, 0xFF00F0FF),
                Triple(0xFF180824, 0xFF470B5E, 0xFFFF00C8),
                Triple(0xFF0D0E36, 0xFF25288C, 0xFF5CE1E6),
                Triple(0xFF06231C, 0xFF0E5242, 0xFF00FFA3),
                Triple(0xFF1B0B3B, 0xFF4A1896, 0xFFBE7BFF),
                Triple(0xFF051A0C, 0xFF0B3D1A, 0xFF39FF14),
                Triple(0xFF230B14, 0xFF6B1432, 0xFFFF4D6D),
                Triple(0xFF1F0A2E, 0xFFFF2A85, 0xFFFFC800),
                Triple(0xFF081C2E, 0xFF0077B6, 0xFF90E0EF),
                Triple(0xFF110B29, 0xFF3B1D8F, 0xFF00F5D4)
            ),
            motifs = listOf(PatternMotif.CIRCUIT_TRACES, PatternMotif.LASER_SCAN, PatternMotif.CARBON_HEX, PatternMotif.CONCENTRIC_WAVE),
            layouts = listOf(CardColorLayout.DIAGONAL_SLASH, CardColorLayout.TRI_STRIPE, CardColorLayout.VERTICAL_SPLIT),
            borders = listOf(BorderStyle.CORNER_BRACKETS, BorderStyle.TICK_RULER),
            fonts = listOf(CardFontStyle.AUDIOWIDE),
            specular = 0.72f, shininess = 66f
        ),
        FamilySeed(
            family = "Bauhaus Graphic",
            prefixes = listOf("Swiss Primary", "De Stijl Block", "Mondrian Cut", "Zurich Editorial", "Constructivist Red", "Ochre Studio", "Cobalt Poster", "Kandinsky Arc", "Dieter Minimal", "Gallery White"),
            palettes = listOf(
                Triple(0xFFF6F4EE, 0xFFE63946, 0xFF1D3557),
                Triple(0xFFFFFFFF, 0xFF0057FF, 0xFFFFD000),
                Triple(0xFFFAF8F2, 0xFF111111, 0xFFE63946),
                Triple(0xFFEAE6DF, 0xFF264653, 0xFFE76F51),
                Triple(0xFFD62828, 0xFF141414, 0xFFF7E7CE),
                Triple(0xFFE9C46A, 0xFF264653, 0xFFE76F51),
                Triple(0xFF0047AB, 0xFFF4F1EA, 0xFFFF5A36),
                Triple(0xFFF2ECE1, 0xFF2B2D42, 0xFFEF233C),
                Triple(0xFFE5E7EB, 0xFF1F2937, 0xFFF97316),
                Triple(0xFFFFFFFF, 0xFFE5E7EB, 0xFF111827)
            ),
            motifs = listOf(PatternMotif.MINIMAL_CLEAN, PatternMotif.DOT_MATRIX, PatternMotif.TACTICAL_GRID),
            layouts = listOf(CardColorLayout.VERTICAL_SPLIT, CardColorLayout.HORIZONTAL_SPLIT, CardColorLayout.FRAMED_INSET, CardColorLayout.TRI_STRIPE),
            borders = listOf(BorderStyle.CLEAN_EDGE, BorderStyle.SINGLE_GROOVE, BorderStyle.DOUBLE_FRAME),
            fonts = listOf(CardFontStyle.AUDIOWIDE),
            specular = 0.34f, shininess = 24f
        ),
        FamilySeed(
            family = "Mineral & Gem",
            prefixes = listOf("Emerald Meridian", "Sapphire Deep", "Ruby Facet", "Amethyst Prism", "Jade Imperial", "Turquoise Oasis", "Onyx Obsidian", "Amber Fossil", "Opal Pearl", "Garnet Velvet"),
            palettes = listOf(
                Triple(0xFF046A38, 0xFF023E20, 0xFF7CFFB2),
                Triple(0xFF0F2C67, 0xFF081A40, 0xFF66B2FF),
                Triple(0xFF8B0029, 0xFF4A0016, 0xFFFF8FA3),
                Triple(0xFF5B2C83, 0xFF2F144A, 0xFFE0AAFF),
                Triple(0xFF008F7A, 0xFF004D40, 0xFFA7FFEB),
                Triple(0xFF0096A6, 0xFF00535E, 0xFFFFE066),
                Triple(0xFF141619, 0xFF2C313A, 0xFFE5E7EB),
                Triple(0xFFB45309, 0xFF5C2804, 0xFFFDE68A),
                Triple(0xFFEDE9FE, 0xFFC4B5FD, 0xFF4C1D95),
                Triple(0xFF6D1D3A, 0xFF330A1A, 0xFFF9A8D4)
            ),
            motifs = listOf(PatternMotif.TOPO_CONTOURS, PatternMotif.GUILLOCHE_ROSETTE, PatternMotif.STARBURST_RADIAL),
            layouts = listOf(CardColorLayout.DIAGONAL_SLASH, CardColorLayout.FRAMED_INSET, CardColorLayout.SOLID_BAND),
            borders = listOf(BorderStyle.DOUBLE_FRAME, BorderStyle.SINGLE_GROOVE),
            fonts = listOf(CardFontStyle.AUDIOWIDE),
            specular = 0.78f, shininess = 74f
        ),
        FamilySeed(
            family = "Brutalist Industrial",
            prefixes = listOf("Concrete Slab", "Caution Stripe", "Cargo Steel", "Olive Ordnance", "Bunker Slate", "Foundry Rust", "Tarmac Grit", "Rail Yard", "Kevlar Weave", "Reactor Core"),
            palettes = listOf(
                Triple(0xFF8A8D8F, 0xFF2B2D2F, 0xFFFFD000),
                Triple(0xFFFFC300, 0xFF141414, 0xFFFFFFFF),
                Triple(0xFF4B5563, 0xFF1F2937, 0xFFFF5722),
                Triple(0xFF4A5D23, 0xFF1E260E, 0xFFE6C229),
                Triple(0xFF334155, 0xFF0F172A, 0xFF38BDF8),
                Triple(0xFF9A3412, 0xFF29120A, 0xFFFDBA74),
                Triple(0xFF262626, 0xFF121212, 0xFFFACC15),
                Triple(0xFF52525B, 0xFF18181B, 0xFFFB7185),
                Triple(0xFF1F2421, 0xFF3A443E, 0xFF9EF01A),
                Triple(0xFF27272A, 0xFFDC2626, 0xFFFEF08A)
            ),
            motifs = listOf(PatternMotif.HAZARD_CHEVRON, PatternMotif.CARBON_HEX, PatternMotif.BRUSHED_METAL, PatternMotif.TACTICAL_GRID),
            layouts = listOf(CardColorLayout.HORIZONTAL_SPLIT, CardColorLayout.SOLID_BAND, CardColorLayout.TRI_STRIPE),
            borders = listOf(BorderStyle.TICK_RULER, BorderStyle.CORNER_BRACKETS),
            fonts = listOf(CardFontStyle.AUDIOWIDE),
            specular = 0.42f, shininess = 30f
        ),
        FamilySeed(
            family = "Neo-Tokyo Arcade",
            prefixes = listOf("Shibuya Neon", "Akiba Cartridge", "Sakura Glitch", "Kitsune Crimson", "Mecha Cobalt", "Vapor Peach", "Outrun Chrome", "Famicom Gold", "Kyoto Matcha", "Pixel Cyan"),
            palettes = listOf(
                Triple(0xFF190A2E, 0xFFFF007F, 0xFF00F0FF),
                Triple(0xFF22223B, 0xFF4A4E69, 0xFFF2E9E4),
                Triple(0xFFFFB7C5, 0xFF2B193D, 0xFF00E5FF),
                Triple(0xFFD90429, 0xFF1B1B1E, 0xFFFFF8F0),
                Triple(0xFF1B3B6F, 0xFF065A82, 0xFFFFD166),
                Triple(0xFFFF9E80, 0xFF311B92, 0xFF80D8FF),
                Triple(0xFF120458, 0xFFFF124F, 0xFF00F0FF),
                Triple(0xFF7B0D1E, 0xFFE0C068, 0xFFFDF0D5),
                Triple(0xFF6B8E23, 0xFF283618, 0xFFFEFAE0),
                Triple(0xFF00B4D8, 0xFF03045E, 0xFFFFBE0B)
            ),
            motifs = listOf(PatternMotif.LASER_SCAN, PatternMotif.DOT_MATRIX, PatternMotif.STARBURST_RADIAL, PatternMotif.CONCENTRIC_WAVE),
            layouts = listOf(CardColorLayout.DIAGONAL_SLASH, CardColorLayout.TRI_STRIPE, CardColorLayout.HORIZONTAL_SPLIT),
            borders = listOf(BorderStyle.CORNER_BRACKETS, BorderStyle.DOUBLE_FRAME),
            fonts = listOf(CardFontStyle.AUDIOWIDE),
            specular = 0.64f, shininess = 54f
        ),
        FamilySeed(
            family = "Horizon & Transit",
            prefixes = listOf("Metro Express", "Alpine Rail", "Nordic Ferry", "Aero Boarding", "Bullet Line", "Coastal Pass", "Sunset Express", "Skyline Gate", "Harbor Blue", "Solstice Transit"),
            palettes = listOf(
                Triple(0xFF0077B6, 0xFF023E8A, 0xFFFFB703),
                Triple(0xFFF1FAEE, 0xFF1D3557, 0xFFE63946),
                Triple(0xFF2A9D8F, 0xFF264653, 0xFFE9C46A),
                Triple(0xFF0B3954, 0xFF087E8B, 0xFFFF5A5F),
                Triple(0xFFEDF2F4, 0xFF2B2D42, 0xFF0096C7),
                Triple(0xFF00A896, 0xFF05668D, 0xFFF0F3BD),
                Triple(0xFFF77F00, 0xFF003049, 0xFFEAE2B7),
                Triple(0xFF14213D, 0xFFFCA311, 0xFFFFFFFF),
                Triple(0xFF005F73, 0xFF0A9396, 0xFFEE9B00),
                Triple(0xFFBB3E03, 0xFF001219, 0xFF94D2BD)
            ),
            motifs = listOf(PatternMotif.TOPO_CONTOURS, PatternMotif.CONCENTRIC_WAVE, PatternMotif.TACTICAL_GRID),
            layouts = listOf(CardColorLayout.HORIZONTAL_SPLIT, CardColorLayout.VERTICAL_SPLIT, CardColorLayout.TRI_STRIPE),
            borders = listOf(BorderStyle.SINGLE_GROOVE, BorderStyle.TICK_RULER),
            fonts = listOf(CardFontStyle.AUDIOWIDE),
            specular = 0.50f, shininess = 40f
        ),
        FamilySeed(
            family = "Holographic Prism",
            prefixes = listOf("Iridescent Sky", "Aurora Veil", "Chroma Mint", "Prismatic Rose", "Solar Flare", "Glacier Sheen", "Nebula Violet", "Borealis Teal", "Spectrum Gold", "Crystal Quartz"),
            palettes = listOf(
                Triple(0xFFA8DADC, 0xFF457B9D, 0xFFFF6B6B),
                Triple(0xFF72EFDD, 0xFF5E60CE, 0xFFFFE66D),
                Triple(0xFFB7F4D8, 0xFF2EC4B6, 0xFF011627),
                Triple(0xFFFFCAD4, 0xFF9D8189, 0xFF5E548E),
                Triple(0xFFFFD166, 0xFFEF476F, 0xFF073B4C),
                Triple(0xFFCAF0F8, 0xFF0077B6, 0xFF03045E),
                Triple(0xFFC77DFF, 0xFF3C096C, 0xFF00F5D4),
                Triple(0xFF48CAE4, 0xFF023E8A, 0xFF80FFDB),
                Triple(0xFFFFEA00, 0xFF00BBF9, 0xFFF15BB5),
                Triple(0xFFE0FBFC, 0xFF3D5A80, 0xFFEE6C4D)
            ),
            motifs = listOf(PatternMotif.STARBURST_RADIAL, PatternMotif.CONCENTRIC_WAVE, PatternMotif.GUILLOCHE_ROSETTE),
            layouts = listOf(CardColorLayout.DIAGONAL_SLASH, CardColorLayout.TRI_STRIPE, CardColorLayout.FRAMED_INSET),
            borders = listOf(BorderStyle.CLEAN_EDGE, BorderStyle.DOUBLE_FRAME),
            fonts = listOf(CardFontStyle.AUDIOWIDE),
            specular = 0.90f, shininess = 92f
        ),
        FamilySeed(
            family = "Monochrome Archive",
            prefixes = listOf("Paper Ink", "Carbon Matte", "Slate Blueprint", "Ivory Seal", "Pitch Obsidian", "Fog Minimal", "Graphite Mono", "Bone Type", "Shadow Ledger", "Chalk Zero"),
            palettes = listOf(
                Triple(0xFFF8F9FA, 0xFF212529, 0xFF000000),
                Triple(0xFF16181D, 0xFF2B2F3A, 0xFFFFFFFF),
                Triple(0xFF1B2A4A, 0xFF0E172B, 0xFFD6E4FF),
                Triple(0xFFF5F1E6, 0xFF3B352C, 0xFF1A1713),
                Triple(0xFF090A0D, 0xFF1C1F26, 0xFFC8CED8),
                Triple(0xFFDDE2E8, 0xFF5C6673, 0xFF14181F),
                Triple(0xFF2B303A, 0xFF16191F, 0xFFE2E8F0),
                Triple(0xFFEDEAE2, 0xFF292524, 0xFF78716C),
                Triple(0xFF18181B, 0xFF3F3F46, 0xFFF4F4F5),
                Triple(0xFFFFFFFF, 0xFF111111, 0xFF52525B)
            ),
            motifs = listOf(PatternMotif.MINIMAL_CLEAN, PatternMotif.TACTICAL_GRID, PatternMotif.BRUSHED_METAL, PatternMotif.DOT_MATRIX),
            layouts = listOf(CardColorLayout.FRAMED_INSET, CardColorLayout.SOLID_BAND, CardColorLayout.VERTICAL_SPLIT),
            borders = listOf(BorderStyle.DOUBLE_FRAME, BorderStyle.SINGLE_GROOVE, BorderStyle.CLEAN_EDGE),
            fonts = listOf(CardFontStyle.AUDIOWIDE),
            specular = 0.40f, shininess = 34f
        )
    )

    private fun chipFamilySeeds(): List<FamilySeed> {
        // 100 dedicated Chip-native styles (silicon, PCB, ceramic, gold lithography, quantum cryo, etc.)
        val chipFamilies = listOf(
            "Gold Lithography" to listOf("Fab 24K", "Contact Array", "Bondwire Gold", "Silicon Aurum", "Mask Etch", "Wafer Gold", "Core Bus", "Die Crown", "Micro Relay", "Gold Oxide"),
            "Obsidian Silicon" to listOf("Dark Die", "Monolith IC", "Carbon Gate", "Stealth Core", "Pitch Wafer", "Black Ceramic", "Noir Enclave", "Shadow Logic", "Void Cache", "Kevlar IC"),
            "PCB Emerald" to listOf("Solder Mask", "FR4 Classic", "Copper Via", "Logic Green", "Board Trace", "Signal Bus", "Matrix PCB", "Verdant Gate", "Circuit Leaf", "Fab Green"),
            "Quantum Cryo" to listOf("Helium Blue", "Qubit Frost", "Superconduct", "Cryo Array", "Kelvin Zero", "Ice Lattice", "Cobalt QPU", "Subzero Die", "Arctic Gate", "Ion Trap"),
            "Ceramic Military" to listOf("Mil-Spec Tan", "Alumina White", "Bunker IC", "Ordnance Grey", "Tactical Ceramic", "Rad-Hard", "Satellite Die", "Avionics Core", "Armored Tile", "Sand Ceramic"),
            "Plasma Core" to listOf("Crimson Bus", "Thermal Red", "Fusion Gate", "Overclock", "Laser Etch", "Magma Die", "Hazard IC", "Reactor Core", "Ruby Wafer", "Scarlet Pin"),
            "Titanium Fab" to listOf("Brushed Alloy", "Silver Litho", "Chrome Wafer", "Steel Shield", "Machined IC", "Nickel Cap", "Zinc Plate", "Mirror Die", "Alloy Cache", "Platinum Pin"),
            "UV Photomask" to listOf("Extreme UV", "Violet Mask", "Indigo Etch", "Photon Gate", "Amethyst Die", "Optical Bus", "Spectra IC", "Laser Violet", "Prism Core", "Deep UV"),
            "Copper Trace" to listOf("Raw Copper", "Bronze Bus", "Amber Oxide", "Thermal Sink", "Coil Core", "Heatsink IC", "Rust Wafer", "Brass Pin", "Smelter Die", "Kiln Ceramic"),
            "Volt Synth" to listOf("Acid Logic", "Neon Trace", "Cyan Pulse", "Volt Gate", "Synth Cache", "Cyber Pin", "Hyper Clock", "Turbo Bus", "Flash Array", "Zero Latency")
        )
        val baseCards = cardFamilySeeds()
        return chipFamilies.mapIndexed { idx, (famName, names) ->
            val src = baseCards[(idx * 3 + 2) % baseCards.size]
            src.copy(
                family = famName,
                prefixes = names,
                motifs = listOf(PatternMotif.CIRCUIT_TRACES, PatternMotif.CARBON_HEX, PatternMotif.DOT_MATRIX, PatternMotif.TACTICAL_GRID),
                borders = listOf(BorderStyle.CORNER_BRACKETS, BorderStyle.TICK_RULER, BorderStyle.DOUBLE_FRAME),
                fonts = listOf(CardFontStyle.AUDIOWIDE),
                specular = (src.specular + 0.14f).coerceAtMost(0.95f),
                shininess = (src.shininess + 18f).coerceAtMost(108f)
            )
        }
    }

    private fun tagFamilySeeds(): List<FamilySeed> {
        // 100 dedicated Key Tag / Fob-native styles
        val tagFamilies = listOf(
            "Anodized Alloy" to listOf("Cobalt Fob", "Crimson Alloy", "Emerald Anode", "Obsidian Fob", "Gold Anode", "Violet Alloy", "Gunmetal Tag", "Copper Anode", "Teal Alloy", "Silver Fob"),
            "Enamel Transit" to listOf("Metro Pass", "Express Red", "Line Blue", "Harbor Mint", "Signal Amber", "Subway Chalk", "Commuter Teal", "Rail Crimson", "Station Slate", "Gate Volt"),
            "Tactical Polymer" to listOf("Ranger Olive", "Coyote Sand", "Stealth Black", "Hazard Yellow", "Rescue Orange", "Arctic Frost", "Tarmac Grey", "Kevlar Green", "Signal Red", "Night Navy"),
            "Neon Keyfob" to listOf("Acid Tag", "Cyber Pink", "Laser Cyan", "Electric Lime", "Plasma Purple", "Solar Yellow", "Hyper Coral", "Mint Glow", "Indigo Flash", "Volt Ring"),
            "Brushed Steel" to listOf("Dog-Tag Raw", "Satin Steel", "Mirror Chrome", "Titanium Matte", "Iron Forged", "Pewter Seal", "Nickel Cut", "Tungsten Tab", "Zinc Brushed", "Platinum Tag"),
            "Ceramic Matte" to listOf("Chalk White", "Basalt Black", "Clay Terracotta", "Sage Matte", "Porcelain Blue", "Sandstone", "Mist Grey", "Charcoal Clay", "Ivory Smooth", "Slate Matte"),
            "Retro Arcade Fob" to listOf("Token Red", "Cartridge Grey", "16-Bit Blue", "Joystick Gold", "Pixel Lime", "CRT Violet", "Synth Coral", "Neon Indigo", "Coin-Op Cyan", "Arcade Black"),
            "Holographic Tag" to listOf("Prism Veil", "Aurora Fob", "Opal Sheen", "Borealis Tag", "Quartz Glow", "Iridescent Sky", "Crystal Mint", "Nebula Fob", "Spectrum Tab", "Glacier Fob"),
            "Leather & Brass" to listOf("Saddle Tan", "Espresso Tag", "Burgundy Seal", "Forest Saddle", "Navy Stitch", "Oxblood Fob", "Cognac Brass", "Charcoal Hide", "Camel Tag", "Mahogany Fob"),
            "Bio-Tech Marker" to listOf("Lab White", "Hazard Bio", "Cryo Tag", "Helix Cyan", "Genome Volt", "Sterile Slate", "Pulse Crimson", "Clinical Blue", "Vial Emerald", "Iso Carbon")
        )
        val baseCards = cardFamilySeeds()
        return tagFamilies.mapIndexed { idx, (famName, names) ->
            val src = baseCards[(idx * 7 + 1) % baseCards.size]
            src.copy(
                family = famName,
                prefixes = names,
                motifs = listOf(PatternMotif.HAZARD_CHEVRON, PatternMotif.TOPO_CONTOURS, PatternMotif.BRUSHED_METAL, PatternMotif.TACTICAL_GRID),
                borders = listOf(BorderStyle.SINGLE_GROOVE, BorderStyle.TICK_RULER, BorderStyle.CLEAN_EDGE),
                fonts = listOf(CardFontStyle.AUDIOWIDE),
                specular = (src.specular + 0.08f).coerceAtMost(0.92f),
                shininess = (src.shininess + 10f).coerceAtMost(98f)
            )
        }
    }

    private fun coinFamilySeeds(): List<FamilySeed> {
        // 100 dedicated Coin / Sovereign Mint-native styles
        val coinFamilies = listOf(
            "24K Bullion" to listOf("Sovereign Gold", "Imperial Mint", "Sunburst Bullion", "Crown Proof", "Aurum Reserve", "Double Eagle", "Gilded Seal", "Karat Proof", "Midas Ring", "Royal Ingot"),
            "Platinum Proof" to listOf("Mirror Proof", "Silver Dollar", "Palladium Mint", "Sterling Crest", "Lunar Silver", "Arctic Bullion", "Rhodium Shine", "Chrome Sovereign", "Mercury Proof", "Nickel Mint"),
            "Obsidian Mint" to listOf("Black Proof", "Stealth Bullion", "Carbon Coin", "Shadow Sovereign", "Onyx Seal", "Night Mint", "Noir Token", "Pitch Medallion", "Basalt Coin", "Void Proof"),
            "Cyber Mint" to listOf("Hash Coin", "Block Token", "Volt Sovereign", "Cyan Ledger", "Zero-Knowledge", "Quantum Mint", "Node Proof", "Cipher Coin", "Chain Seal", "Key Token"),
            "Copper & Bronze" to listOf("Raw Copper", "Aged Bronze", "Verdigris Coin", "Centurion Mint", "Spartan Shield", "Smelter Proof", "Brass Sovereign", "Amber Patina", "Forge Medallion", "Kiln Token"),
            "Emerald Enamel" to listOf("Jade Mint", "Imperial Green", "Emerald Seal", "Forest Proof", "Malachite Coin", "Clover Sovereign", "Viridian Mint", "Moss Bullion", "Beryl Token", "Pine Crest"),
            "Crimson Seal" to listOf("Wax Seal", "Ruby Sovereign", "Garnet Mint", "Imperial Red", "Scarlet Proof", "Carmine Crest", "Bloodstone Coin", "Vermilion Mint", "Coral Proof", "Burgundy Seal"),
            "Cobalt Sovereign" to listOf("Royal Mint", "Sapphire Proof", "Lapis Coin", "Admiral Seal", "Deep Sea Mint", "Indigo Bullion", "Azure Crest", "Cobalt Proof", "Marine Token", "Starlight Mint"),
            "Prismatic Chrome" to listOf("Holo Mint", "Rainbow Proof", "Aurora Coin", "Spectrum Seal", "Opal Medallion", "Borealis Token", "Quartz Mint", "Crystal Proof", "Prism Sovereign", "Nebula Coin"),
            "Ancient Relic" to listOf("Athenian Drachma", "Roman Denarius", "Byzantine Solidus", "Templar Seal", "Nordic Rune", "Mayan Sun", "Imperial Jade", "Pharaoh Gold", "Relic Stone", "Vault Heirloom")
        )
        val baseCards = cardFamilySeeds()
        return coinFamilies.mapIndexed { idx, (famName, names) ->
            val src = baseCards[(idx * 5 + 4) % baseCards.size]
            src.copy(
                family = famName,
                prefixes = names,
                motifs = listOf(PatternMotif.GUILLOCHE_ROSETTE, PatternMotif.STARBURST_RADIAL, PatternMotif.CONCENTRIC_WAVE, PatternMotif.BRUSHED_METAL),
                borders = listOf(BorderStyle.DOUBLE_FRAME, BorderStyle.TICK_RULER, BorderStyle.SINGLE_GROOVE),
                fonts = listOf(CardFontStyle.AUDIOWIDE),
                specular = (src.specular + 0.18f).coerceAtMost(0.98f),
                shininess = (src.shininess + 24f).coerceAtMost(112f)
            )
        }
    }
}
