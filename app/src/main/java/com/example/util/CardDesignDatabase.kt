package com.example.util

import android.content.Context
import android.graphics.Color
import com.example.data.model.BarcodeType
import com.example.data.model.CardColorLayout
import com.example.data.model.CardFontStyle
import com.example.data.model.PassCategory
import com.example.data.model.PatternMotif
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream
import kotlin.math.sqrt

/**
 * Compact design, style, symbol & placement record from the bundled 100,000-card offline database.
 */
data class CardDesignRecord(
    val id: Int,
    val brand: String,
    val variant: String,
    val category: PassCategory,
    val primaryHex: Long,
    val secondaryHex: Long,
    val accentHex: Long,
    val colorLayout: CardColorLayout,
    val styleId: Int,
    val motif: PatternMotif,
    val fontStyle: CardFontStyle,
    val formFactorIndex: Int,
    val logoAnchor: String,
    val logoNormX: Float,
    val logoNormY: Float,
    val logoNormScale: Float,
    val symbolStyle: String,
    val ribbonStyle: String,
    val issuerPlacement: String,
    val expectedBarcodeType: BarcodeType,
    val hasChipDefault: Boolean,
    val hasMagstripeDefault: Boolean
)

data class CardDesignMatch(
    val record: CardDesignRecord,
    val confidence: Float,
    val isBrandMatch: Boolean,
    val matchedLabel: String
)

/**
 * 100% Offline 100,000-Card Design, Style, Symbol & Placement Database Engine.
 *
 * Loads `assets/card_design_db_100k.gz` (100,000 indexed global card profiles covering auto clubs,
 * banks, credit unions, retail/grocery/warehouse loyalty, airlines, hotels, transit, gyms, health
 * insurance, universities, libraries, civic IDs, and access badges) into a compact in-memory index
 * with sub-5ms query lookup to guide card design, layout, ribbon graphics, symbol styling, and
 * true corner logo/issuer placement.
 */
object CardDesignDatabase {

    private const val ASSET_NAME = "card_design_db_100k.gz"

    // Compact parallel / list storage for all 100,000 profiles
    @Volatile
    private var loaded: Boolean = false

    private val lock = Any()
    private val records = ArrayList<CardDesignRecord>(100_000)

    // Inverted token index: lowercase keyword -> list of record indices (0-based in `records`)
    private val tokenIndex = HashMap<String, IntArray>(16_384)
    // Unique brand/alias phrases -> representative first indices for ultra-fast phrase matching
    private val aliasPhrases = HashMap<String, IntArray>(4_096)
    // Category-partitioned archetype representatives (unique brand+layout+palette templates) for Tier 2 color fallback
    private val categoryArchetypes = HashMap<PassCategory, List<CardDesignRecord>>()

    val totalEntryCount: Int
        get() = records.size

    fun isLoaded(): Boolean = loaded

    fun ensureLoaded(context: Context?): Boolean {
        if (loaded) return true
        val ctx = context ?: return false
        return runCatching {
            ctx.assets.open(ASSET_NAME).use { stream ->
                loadFromStream(stream)
            }
        }.getOrDefault(false)
    }

    /**
     * Loads the gzipped 100,000-card database from any [InputStream] (used both on Android from
     * AssetManager and directly in JVM unit tests).
     */
    fun loadFromStream(gzippedStream: InputStream): Boolean {
        synchronized(lock) {
            if (loaded && records.isNotEmpty()) return true
            records.clear()
            tokenIndex.clear()
            aliasPhrases.clear()
            categoryArchetypes.clear()

            val tempTokenBuckets = HashMap<String, MutableList<Int>>(8_192)
            val tempPhraseBuckets = HashMap<String, MutableList<Int>>(4_096)
            val seenArchetypes = HashSet<String>(4_096)
            val tempArchByCat = HashMap<PassCategory, MutableList<CardDesignRecord>>()

            // Intern repeated enum/string values to minimize heap footprint across 100,000 entries
            val brandIntern = HashMap<String, String>(2_048)
            val strIntern = HashMap<String, String>(256)
            fun internStr(s: String): String = strIntern.getOrPut(s) { s }
            fun internBrand(s: String): String = brandIntern.getOrPut(s) { s }

            GZIPInputStream(gzippedStream, 32 * 1024).use { gz ->
                BufferedReader(InputStreamReader(gz, Charsets.UTF_8), 64 * 1024).use { br ->
                    var line = br.readLine()
                    while (line != null) {
                        val trimmed = line.trim()
                        if (trimmed.isNotEmpty()) {
                            val rec = parseRecordLine(trimmed, ::internBrand, ::internStr)
                            if (rec != null) {
                                val idx = records.size
                                records.add(rec)

                                // Index brand tokens + variant tokens + aliases
                                val p3Start = findNthPipe(trimmed, 3)
                                val p4End = if (p3Start >= 0) trimmed.indexOf('|', p3Start + 1) else -1
                                val aliasesRaw = if (p3Start >= 0 && p4End > p3Start) {
                                    trimmed.substring(p3Start + 1, p4End)
                                } else ""

                                indexRecordTokens(idx, rec.brand, rec.variant, aliasesRaw, tempTokenBuckets, tempPhraseBuckets)

                                // Collect unique visual archetype templates per category for instant Tier 2 fallback
                                val archKey = "${rec.brand}|${rec.colorLayout.name}|${rec.primaryHex}|${rec.secondaryHex}|${rec.ribbonStyle}|${rec.symbolStyle}"
                                if (seenArchetypes.add(archKey)) {
                                    tempArchByCat.getOrPut(rec.category) { mutableListOf() }.add(rec)
                                }
                            }
                        }
                        line = br.readLine()
                    }
                }
            }

            for ((k, list) in tempTokenBuckets) {
                tokenIndex[k] = list.toIntArray()
            }
            for ((k, list) in tempPhraseBuckets) {
                aliasPhrases[k] = list.toIntArray()
            }
            for ((cat, list) in tempArchByCat) {
                categoryArchetypes[cat] = list
            }

            loaded = records.isNotEmpty()
            return loaded
        }
    }

    /**
     * Queries the 100,000-card database using real front + back OCR text, detected issuer/title/subtitle,
     * classified category, and photographed 3-color palette.
     *
     * Tier 1: Exact brand / alias / regional-club / tier match (high confidence, guides logo anchor,
     *         ribbon graphic, issuer placement, symbol style, layout & motif).
     * Tier 2: Category + perceptual color-harmony archetype match across the 100k DB so even unknown
     *         local or custom cards receive well-proportioned layout, placement & symbol styling.
     */
    fun matchCardDesign(
        frontTexts: List<String>,
        backTexts: List<String>,
        issuer: String,
        title: String,
        subtitle: String,
        category: PassCategory,
        primaryHex: Long,
        secondaryHex: Long,
        accentHex: Long
    ): CardDesignMatch? {
        if (!loaded || records.isEmpty()) return null

        val allLines = buildList {
            if (issuer.isNotBlank()) add(issuer)
            if (title.isNotBlank()) add(title)
            if (subtitle.isNotBlank()) add(subtitle)
            addAll(frontTexts)
            addAll(backTexts)
        }
        val combinedRaw = allLines.joinToString(" ").lowercase()
        val combinedClean = combinedRaw.replace(Regex("[^a-z0-9./\\s-]"), " ").replace(Regex("\\s+"), " ").trim()
        val queryTokens = tokenizeQuery(combinedClean)
        val issuerLower = issuer.lowercase().trim()
        val subtitleLower = subtitle.lowercase().trim()

        // --- TIER 1: Brand / Alias / Regional Variant Scoring ---
        val candidateScores = HashMap<Int, Float>(128)

        // 1A. Phrase matches (e.g., "hudson valley", "emergency road service", "aaa.com", "chase sapphire")
        for ((phrase, indices) in aliasPhrases) {
            if (phrase.length >= 4 && combinedClean.contains(phrase)) {
                val boost = if (phrase.contains(" ") || phrase.contains(".")) 18f else 11f
                val limit = indices.size.coerceAtMost(48)
                for (i in 0 until limit) {
                    val idx = indices[i]
                    candidateScores[idx] = (candidateScores[idx] ?: 0f) + boost
                }
            }
        }

        // 1B. Token matches against inverted index
        for (tok in queryTokens) {
            if (tok.length < 2 || tok in STOP_WORDS) continue
            val bucket = tokenIndex[tok] ?: continue
            // IDF-like weighting: rare brand/region tokens score much higher than common tier words
            val idfWeight = when {
                bucket.size <= 16 -> 16f
                bucket.size <= 80 -> 12f
                bucket.size <= 350 -> 8f
                bucket.size <= 1200 -> 4.5f
                else -> 1.5f
            }
            val limit = bucket.size.coerceAtMost(96)
            for (i in 0 until limit) {
                val idx = bucket[i]
                candidateScores[idx] = (candidateScores[idx] ?: 0f) + idfWeight
            }
        }

        if (candidateScores.isNotEmpty()) {
            var bestIdx = -1
            var bestScore = -1f

            // Re-rank top candidates with exact brand, variant, regional & palette alignment
            val topCandidates = candidateScores.entries
                .sortedByDescending { it.value }
                .take(80)

            for ((idx, baseScore) in topCandidates) {
                val rec = records[idx]
                var score = baseScore
                val brandLower = rec.brand.lowercase()
                val variantLower = rec.variant.lowercase()

                // Direct brand token presence in OCR or issuer
                val brandWordHit = containsWholePhrase(combinedClean, brandLower)
                if (brandWordHit) score += 26f
                if (issuerLower.isNotBlank() && (issuerLower.contains(brandLower) || brandLower.contains(issuerLower))) {
                    score += 14f
                }

                // Exact variant / regional sub-club words (e.g. "Hudson", "Valley", "Plus", "Sapphire", "Gold")
                val variantTokens = variantLower.split(" ").filter { it.length >= 3 && it !in STOP_WORDS }
                var matchedVariantWords = 0
                for (vt in variantTokens) {
                    if (vt in queryTokens || combinedClean.contains(vt)) {
                        matchedVariantWords++
                        score += if (vt in TIER_WORDS) 7f else 13f
                    }
                }
                if (variantTokens.isNotEmpty() && matchedVariantWords == variantTokens.size) {
                    score += 16f
                }
                if (subtitleLower.isNotBlank() && variantLower.contains(subtitleLower)) {
                    score += 9f
                }

                // Category agreement bonus
                if (rec.category == category) score += 6f

                // Palette harmony agreement (smaller color distance -> higher confidence)
                val pDist = perceptualColorDist(primaryHex, rec.primaryHex)
                val sDist = perceptualColorDist(secondaryHex, rec.secondaryHex)
                val aDist = perceptualColorDist(accentHex, rec.accentHex)
                val colorScore = ((380f - pDist).coerceAtLeast(0f) / 380f) * 6f +
                    ((380f - sDist).coerceAtLeast(0f) / 380f) * 4f +
                    ((380f - aDist).coerceAtLeast(0f) / 380f) * 3f
                score += colorScore

                if (score > bestScore) {
                    bestScore = score
                    bestIdx = idx
                }
            }

            if (bestIdx >= 0 && bestScore >= 28f) {
                val win = records[bestIdx]
                val conf = ((bestScore - 18f) / 68f).coerceIn(0.45f, 0.99f)
                return CardDesignMatch(
                    record = win,
                    confidence = conf,
                    isBrandMatch = true,
                    matchedLabel = "${win.brand} ${win.variant}".trim()
                )
            }
        }

        // --- TIER 2: Category + Perceptual Color Archetype Match from 100k DB ---
        val pool = categoryArchetypes[category].orEmpty().ifEmpty {
            categoryArchetypes.values.flatten()
        }
        if (pool.isEmpty()) return null

        var bestArch: CardDesignRecord? = null
        var bestDist = Float.MAX_VALUE
        for (rec in pool) {
            val dP = perceptualColorDist(primaryHex, rec.primaryHex) * 1.45f
            val dS = perceptualColorDist(secondaryHex, rec.secondaryHex) * 1.0f
            val dA = perceptualColorDist(accentHex, rec.accentHex) * 0.75f
            val totalD = dP + dS + dA
            if (totalD < bestDist) {
                bestDist = totalD
                bestArch = rec
            }
        }

        val winner = bestArch ?: return null
        val conf = (1f - (bestDist / 1200f)).coerceIn(0.25f, 0.72f)
        return CardDesignMatch(
            record = winner,
            confidence = conf,
            isBrandMatch = false,
            matchedLabel = "${winner.category.shortLabel} Archetype"
        )
    }

    // ======================== FAST PARSING & INDEXING HELPERS ========================

    private fun parseRecordLine(
        line: String,
        internBrand: (String) -> String,
        internStr: (String) -> String
    ): CardDesignRecord? {
        val parts = line.split('|')
        if (parts.size < 23) return null
        val id = parts[0].toIntOrNull() ?: return null
        val brand = internBrand(parts[1])
        val variant = parts[2]
        val cat = parseCategory(parts[4])
        val pHex = parseRgbHex(parts[5])
        val sHex = parseRgbHex(parts[6])
        val aHex = parseRgbHex(parts[7])
        val layout = parseLayout(parts[8])
        val styleId = parts[9].toIntOrNull()?.coerceIn(0, 99) ?: 0
        val motif = parseMotif(parts[10])
        val font = parseFont(parts[11])
        val form = parts[12].toIntOrNull()?.coerceIn(0, 9) ?: 0
        val logoAnchor = internStr(parts[13])
        val logoX = parts[14].toFloatOrNull()?.coerceIn(0.08f, 0.92f) ?: 0.16f
        val logoY = parts[15].toFloatOrNull()?.coerceIn(0.09f, 0.89f) ?: 0.17f
        val logoScale = parts[16].toFloatOrNull()?.coerceIn(0.14f, 0.34f) ?: 0.22f
        val symStyle = internStr(parts[17])
        val ribbon = internStr(parts[18])
        val issuerPos = internStr(parts[19])
        val bcType = parseBarcodeType(parts[20])
        val chip = parts[21] == "1"
        val mag = parts[22] == "1"

        return CardDesignRecord(
            id = id,
            brand = brand,
            variant = variant,
            category = cat,
            primaryHex = pHex,
            secondaryHex = sHex,
            accentHex = aHex,
            colorLayout = layout,
            styleId = styleId,
            motif = motif,
            fontStyle = font,
            formFactorIndex = form,
            logoAnchor = logoAnchor,
            logoNormX = logoX,
            logoNormY = logoY,
            logoNormScale = logoScale,
            symbolStyle = symStyle,
            ribbonStyle = ribbon,
            issuerPlacement = issuerPos,
            expectedBarcodeType = bcType,
            hasChipDefault = chip,
            hasMagstripeDefault = mag
        )
    }

    private fun indexRecordTokens(
        idx: Int,
        brand: String,
        variant: String,
        aliasesRaw: String,
        tokenBuckets: HashMap<String, MutableList<Int>>,
        phraseBuckets: HashMap<String, MutableList<Int>>
    ) {
        fun addToken(tok: String) {
            if (tok.length < 2 || tok in STOP_WORDS) return
            val b = tokenBuckets.getOrPut(tok) { ArrayList(8) }
            // Cap ultra-common generic bucket sizes to keep index fast & memory lean while covering key variants
            if (b.size < 120) b.add(idx)
        }

        fun addPhrase(p: String) {
            val clean = p.trim().lowercase()
            if (clean.length < 3 || clean in STOP_WORDS) return
            val b = phraseBuckets.getOrPut(clean) { ArrayList(6) }
            if (b.size < 64) b.add(idx)
        }

        val brandClean = brand.lowercase().replace(Regex("[^a-z0-9./\\s-]"), " ").trim()
        if (brandClean.isNotEmpty()) {
            addPhrase(brandClean)
            for (t in brandClean.split(Regex("\\s+"))) addToken(t)
        }

        val varClean = variant.lowercase().replace(Regex("[^a-z0-9./\\s-]"), " ").trim()
        if (varClean.isNotEmpty()) {
            val vParts = varClean.split(Regex("\\s+"))
            // Index multi-word regional names (e.g., "hudson valley") as a fast phrase
            if (vParts.size >= 2) {
                addPhrase("${vParts[0]} ${vParts[1]}")
            }
            for (t in vParts) addToken(t)
        }

        if (aliasesRaw.isNotEmpty()) {
            for (alias in aliasesRaw.split(',')) {
                val aClean = alias.trim().lowercase()
                if (aClean.isEmpty()) continue
                addPhrase(aClean)
                for (t in aClean.split(Regex("\\s+"))) addToken(t)
            }
        }
    }

    private fun tokenizeQuery(cleanLower: String): Set<String> {
        if (cleanLower.isBlank()) return emptySet()
        val out = HashSet<String>(32)
        for (raw in cleanLower.split(' ')) {
            val t = raw.trim('.', '-', '/')
            if (t.length >= 2) {
                out.add(t)
                if (t.contains('.')) {
                    val host = t.substringBefore('.')
                    if (host.length >= 2) out.add(host)
                }
            }
        }
        return out
    }

    private fun containsWholePhrase(haystack: String, needle: String): Boolean {
        if (needle.isBlank()) return false
        var pos = haystack.indexOf(needle)
        while (pos >= 0) {
            val leftOk = pos == 0 || !haystack[pos - 1].isLetterOrDigit()
            val end = pos + needle.length
            val rightOk = end >= haystack.length || !haystack[end].isLetterOrDigit()
            if (leftOk && rightOk) return true
            pos = haystack.indexOf(needle, pos + 1)
        }
        return false
    }

    private fun findNthPipe(s: String, n: Int): Int {
        var count = 0
        for (i in s.indices) {
            if (s[i] == '|') {
                count++
                if (count == n) return i
            }
        }
        return -1
    }

    private fun parseRgbHex(hex: String): Long {
        val clean = hex.trim().removePrefix("#")
        val rgb = clean.toLongOrNull(16) ?: 0x161922L
        return 0xFF000000L or (rgb and 0x00FFFFFFL)
    }

    private fun parseCategory(s: String): PassCategory = when (s) {
        "BOARDING_PASS" -> PassCategory.BOARDING_PASS
        "EVENT_TICKET" -> PassCategory.EVENT_TICKET
        "TRANSIT_ACCESS" -> PassCategory.TRANSIT_ACCESS
        "PERSONAL_INFO" -> PassCategory.PERSONAL_INFO
        "CONTACTLESS_TOKEN" -> PassCategory.CONTACTLESS_TOKEN
        "WALLET_SHORTCUT" -> PassCategory.WALLET_SHORTCUT
        else -> PassCategory.LOYALTY_GIFT
    }

    private fun parseLayout(s: String): CardColorLayout = when (s) {
        "TRI_STRIPE" -> CardColorLayout.TRI_STRIPE
        "DIAGONAL_SLASH" -> CardColorLayout.DIAGONAL_SLASH
        "HORIZONTAL_SPLIT" -> CardColorLayout.HORIZONTAL_SPLIT
        "VERTICAL_SPLIT" -> CardColorLayout.VERTICAL_SPLIT
        "FRAMED_INSET" -> CardColorLayout.FRAMED_INSET
        else -> CardColorLayout.SOLID_BAND
    }

    private fun parseMotif(s: String): PatternMotif = when (s) {
        "CIRCUIT_TRACES" -> PatternMotif.CIRCUIT_TRACES
        "TACTICAL_GRID" -> PatternMotif.TACTICAL_GRID
        "LASER_SCAN" -> PatternMotif.LASER_SCAN
        "CONCENTRIC_WAVE" -> PatternMotif.CONCENTRIC_WAVE
        "CARBON_HEX" -> PatternMotif.CARBON_HEX
        "GUILLOCHE_ROSETTE" -> PatternMotif.GUILLOCHE_ROSETTE
        "TOPO_CONTOURS" -> PatternMotif.TOPO_CONTOURS
        "HAZARD_CHEVRON" -> PatternMotif.HAZARD_CHEVRON
        "STARBURST_RADIAL" -> PatternMotif.STARBURST_RADIAL
        "DOT_MATRIX" -> PatternMotif.DOT_MATRIX
        "BRUSHED_METAL" -> PatternMotif.BRUSHED_METAL
        else -> PatternMotif.MINIMAL_CLEAN
    }

    private fun parseFont(s: String): CardFontStyle = when (s) {
        "ORBITRON_CYBER" -> CardFontStyle.ORBITRON_CYBER
        "JETBRAINS_MONO" -> CardFontStyle.JETBRAINS_MONO
        "SPACE_GROTESK" -> CardFontStyle.SPACE_GROTESK
        "CLASSIC_SERIF" -> CardFontStyle.CLASSIC_SERIF
        "BOLD_STENCIL" -> CardFontStyle.BOLD_STENCIL
        "WIDE_MINIMAL" -> CardFontStyle.WIDE_MINIMAL
        "CONDENSED_TECH" -> CardFontStyle.CONDENSED_TECH
        "ITALIC_SIGNATURE" -> CardFontStyle.ITALIC_SIGNATURE
        else -> CardFontStyle.AUDIOWIDE
    }

    private fun parseBarcodeType(s: String): BarcodeType = when (s) {
        "QR_CODE" -> BarcodeType.QR_CODE
        "DATA_MATRIX" -> BarcodeType.DATA_MATRIX
        "AZTEC" -> BarcodeType.AZTEC
        "PDF_417" -> BarcodeType.PDF_417
        "CODE_128" -> BarcodeType.CODE_128
        "EAN_13" -> BarcodeType.EAN_13
        else -> BarcodeType.NONE
    }

    private fun perceptualColorDist(hexA: Long, hexB: Long): Float {
        val a = hexA.toInt()
        val b = hexB.toInt()
        val r1 = ((a shr 16) and 0xFF).toFloat()
        val g1 = ((a shr 8) and 0xFF).toFloat()
        val b1 = (a and 0xFF).toFloat()
        val r2 = ((b shr 16) and 0xFF).toFloat()
        val g2 = ((b shr 8) and 0xFF).toFloat()
        val b2 = (b and 0xFF).toFloat()
        val rMean = (r1 + r2) * 0.5f
        val dr = r1 - r2
        val dg = g1 - g2
        val db = b1 - b2
        return sqrt((2f + rMean / 256f) * dr * dr + 4f * dg * dg + (2f + (255f - rMean) / 256f) * db * db)
    }

    private val TIER_WORDS = setOf(
        "classic", "plus", "premier", "gold", "silver", "platinum", "black", "elite",
        "vip", "pro", "select", "signature", "infinite", "business", "corporate",
        "student", "executive", "rewards", "preferred", "titanium", "reserve", "rv"
    )

    private val STOP_WORDS = setOf(
        "the", "and", "for", "of", "to", "in", "on", "at", "by", "or", "is", "it",
        "card", "member", "membership", "number", "valid", "thru", "since", "year",
        "edition", "series", "pass", "id", "no", "code", "com", "www"
    )
}
