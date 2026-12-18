package com.example.util

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import androidx.core.graphics.scale
import com.example.data.model.AssetDesignCatalog
import com.example.data.model.AssetStyleSpec
import com.example.data.model.CardColorLayout
import com.example.data.model.CardFontStyle
import com.example.data.model.HoloSkinStyle
import com.example.data.model.PassCategory
import com.example.data.model.PatternMotif
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

data class ExtractedHoloSkin(
    val primaryHex: Long,
    val secondaryHex: Long,
    val accentHex: Long,
    val distinctColorCount: Int = 3,
    val colorLayout: CardColorLayout = CardColorLayout.TRI_STRIPE,
    val suggestedStyle: HoloSkinStyle = HoloSkinStyle.CIRCUIT_PRISM,
    val matchedStyleId: Int = 0,
    val matchedStyleName: String = "Acid Volt",
    val matchedMotif: PatternMotif = PatternMotif.TACTICAL_GRID,
    val matchedFontStyle: CardFontStyle = CardFontStyle.AUDIOWIDE,
    val matchedFormFactorIndex: Int = 0,
    val paletteSummary: String = ""
)

/**
 * 100% On-Device Perceptual Multi-Color K-Means++, Spatial Layout & 100-Style Vision Matcher.
 * Zero servers, zero network calls:
 * - Strictly crops the inner card surface so table/hands outside the border never pollute colors
 * - Discovers up to 3 genuine card colors and preserves them accurately
 * - Measures real spatial color transitions across quadrants/halves/borders so all 6 layouts trigger
 * - Scores ALL 100 card styles across all 10 aesthetic families + picks a fitting 3D form factor
 */
object HoloSkinExtractor {

    private const val SAMPLE_W = 80
    private const val SAMPLE_H = 50
    private const val CLUSTER_K = 10

    private data class ColorCluster(
        var r: Float,
        var g: Float,
        var b: Float,
        var count: Int = 0,
        var sumX: Float = 0f,
        var sumY: Float = 0f,
        var borderCount: Int = 0
    ) {
        val meanX: Float get() = if (count > 0) sumX / count else 0.5f
        val meanY: Float get() = if (count > 0) sumY / count else 0.5f
        val borderRatio: Float get() = if (count > 0) borderCount.toFloat() / count else 0f

        fun toColorInt(): Int = Color.rgb(
            r.toInt().coerceIn(0, 255),
            g.toInt().coerceIn(0, 255),
            b.toInt().coerceIn(0, 255)
        )
    }

    fun extractSkinFromBitmap(
        bitmap: Bitmap,
        category: PassCategory? = null
    ): ExtractedHoloSkin {
        val isPortraitCard = bitmap.height > bitmap.width * 1.12f

        // Strict 6% horizontal / 7% vertical inner safety margin so card edges, rounded corners,
        // bevel shadows, and desk/hand background can NEVER leak into palette extraction!
        val cropX = (bitmap.width * 0.06f).toInt().coerceIn(0, (bitmap.width - 4).coerceAtLeast(0))
        val cropY = (bitmap.height * 0.07f).toInt().coerceIn(0, (bitmap.height - 4).coerceAtLeast(0))
        val cropW = (bitmap.width - cropX * 2).coerceAtLeast(4)
        val cropH = (bitmap.height - cropY * 2).coerceAtLeast(4)

        val cropped = runCatching {
            Bitmap.createBitmap(bitmap, cropX, cropY, cropW, cropH)
        }.getOrElse { bitmap }
        val sample = cropped.scale(SAMPLE_W, SAMPLE_H)
        if (cropped !== bitmap) runCatching { cropped.recycle() }

        val totalPx = SAMPLE_W * SAMPLE_H
        val pixels = IntArray(totalPx)
        sample.getPixels(pixels, 0, SAMPLE_W, 0, 0, SAMPLE_W, SAMPLE_H)
        sample.recycle()

        val rs = FloatArray(totalPx)
        val gs = FloatArray(totalPx)
        val bs = FloatArray(totalPx)
        for (i in 0 until totalPx) {
            val px = pixels[i]
            rs[i] = Color.red(px).toFloat()
            gs[i] = Color.green(px).toFloat()
            bs[i] = Color.blue(px).toFloat()
        }

        // Deterministic K-Means++ initialization (furthest perceptual point seeding)
        val centersR = FloatArray(CLUSTER_K)
        val centersG = FloatArray(CLUSTER_K)
        val centersB = FloatArray(CLUSTER_K)

        val seed0 = (SAMPLE_H / 2) * SAMPLE_W + (SAMPLE_W / 2)
        centersR[0] = rs[seed0]
        centersG[0] = gs[seed0]
        centersB[0] = bs[seed0]

        val minDistSq = FloatArray(totalPx) { Float.MAX_VALUE }
        for (k in 1 until CLUSTER_K) {
            var bestIdx = 0
            var bestDist = -1f
            for (i in 0 until totalPx) {
                val d = perceptualDistSq(
                    rs[i], gs[i], bs[i],
                    centersR[k - 1], centersG[k - 1], centersB[k - 1]
                )
                if (d < minDistSq[i]) minDistSq[i] = d
                if (minDistSq[i] > bestDist) {
                    bestDist = minDistSq[i]
                    bestIdx = i
                }
            }
            centersR[k] = rs[bestIdx]
            centersG[k] = gs[bestIdx]
            centersB[k] = bs[bestIdx]
        }

        val assignments = IntArray(totalPx)
        repeat(10) {
            val sumR = FloatArray(CLUSTER_K)
            val sumG = FloatArray(CLUSTER_K)
            val sumB = FloatArray(CLUSTER_K)
            val counts = IntArray(CLUSTER_K)

            for (i in 0 until totalPx) {
                var bestK = 0
                var bestD = Float.MAX_VALUE
                for (k in 0 until CLUSTER_K) {
                    val d = perceptualDistSq(rs[i], gs[i], bs[i], centersR[k], centersG[k], centersB[k])
                    if (d < bestD) {
                        bestD = d
                        bestK = k
                    }
                }
                assignments[i] = bestK
                sumR[bestK] += rs[i]
                sumG[bestK] += gs[i]
                sumB[bestK] += bs[i]
                counts[bestK]++
            }

            for (k in 0 until CLUSTER_K) {
                if (counts[k] > 0) {
                    centersR[k] = sumR[k] / counts[k]
                    centersG[k] = sumG[k] / counts[k]
                    centersB[k] = sumB[k] / counts[k]
                }
            }
        }

        val rawClusters = Array(CLUSTER_K) { k -> ColorCluster(centersR[k], centersG[k], centersB[k]) }
        for (y in 0 until SAMPLE_H) {
            val ny = y.toFloat() / (SAMPLE_H - 1).coerceAtLeast(1)
            for (x in 0 until SAMPLE_W) {
                val nx = x.toFloat() / (SAMPLE_W - 1).coerceAtLeast(1)
                val idx = y * SAMPLE_W + x
                val c = rawClusters[assignments[idx]]
                c.count++
                c.sumX += nx
                c.sumY += ny
                if (nx < 0.14f || nx > 0.86f || ny < 0.16f || ny > 0.84f) {
                    c.borderCount++
                }
            }
        }

        // Merge perceptually near-duplicate clusters (distance < 40) while preserving vivid small brand accents
        val merged = mutableListOf<ColorCluster>()
        for (c in rawClusters.sortedByDescending { it.count }) {
            if (c.count < 10) continue
            val existing = merged.firstOrNull {
                perceptualDist(it.r, it.g, it.b, c.r, c.g, c.b) < 40f
            }
            if (existing != null) {
                val total = existing.count + c.count
                existing.r = (existing.r * existing.count + c.r * c.count) / total
                existing.g = (existing.g * existing.count + c.g * c.count) / total
                existing.b = (existing.b * existing.count + c.b * c.count) / total
                existing.sumX += c.sumX
                existing.sumY += c.sumY
                existing.borderCount += c.borderCount
                existing.count = total
            } else {
                merged.add(c.copy())
            }
        }

        if (merged.isEmpty()) {
            return ExtractedHoloSkin(
                primaryHex = 0xFFC8FF00,
                secondaryHex = 0xFF0057FF,
                accentHex = 0xFFFF3B00,
                distinctColorCount = 1,
                colorLayout = CardColorLayout.SOLID_BAND,
                suggestedStyle = HoloSkinStyle.MARATHON_GRID,
                matchedStyleId = 0,
                matchedStyleName = "Acid Volt",
                matchedMotif = PatternMotif.TACTICAL_GRID,
                matchedFontStyle = CardFontStyle.AUDIOWIDE,
                matchedFormFactorIndex = if (isPortraitCard) 3 else 0,
                paletteSummary = "Acid Volt · 1 Color"
            )
        }

        val primaryCluster = merged.maxBy { it.count }
        val remaining = merged.filter { it !== primaryCluster }

        val primHsv = FloatArray(3)
        Color.RGBToHSV(primaryCluster.r.toInt(), primaryCluster.g.toInt(), primaryCluster.b.toInt(), primHsv)
        val primIsBright = primHsv[2] > 0.62f
        val primIsDark = primHsv[2] < 0.28f
        val primIsNeutral = primHsv[1] < 0.18f

        val hsvBuf = FloatArray(3)
        fun visualWeight(cluster: ColorCluster, minShare: Float, isAccentSlot: Boolean): Float {
            val share = cluster.count.toFloat() / totalPx
            Color.RGBToHSV(cluster.r.toInt(), cluster.g.toInt(), cluster.b.toInt(), hsvBuf)
            val sat = hsvBuf[1]
            val value = hsvBuf[2]

            // Allow vivid high-chroma brand accents (e.g. crimson red oval/stripe, emerald badge, gold emblem)
            // down to 0.8% surface area so they NEVER get beaten by dull grey lighting/anti-aliasing shadows!
            val effectiveMinShare = if (isAccentSlot && sat >= 0.36f && value >= 0.24f) {
                0.008f
            } else if (!isAccentSlot && sat >= 0.32f && value >= 0.20f) {
                0.020f
            } else {
                minShare
            }
            if (share < effectiveMinShare) return -1f

            val isLikelyTextInk = (primIsBright && sat < 0.18f && value < 0.30f && share < 0.13f)
            val isLikelyWhiteGlare = (primIsDark && sat < 0.10f && value > 0.88f && share < 0.08f)
            // Heavily penalize bland gray lighting/shadow gradients on neutral white/silver/black cards
            val isDullShadowGray = primIsNeutral && sat < 0.18f && value in 0.26f..0.82f
            val penalty = when {
                isLikelyTextInk || isLikelyWhiteGlare -> 0.18f
                isDullShadowGray -> if (isAccentSlot) 0.10f else 0.22f
                else -> 1.0f
            }
            val satWeight = if (isAccentSlot) {
                1f + sat * sat * 5.2f + sat * 1.4f
            } else {
                1f + sat * sat * 2.6f + sat * 0.9f
            }
            return share * satWeight * penalty
        }

        val secondaryCluster = remaining
            .filter { perceptualDist(it.r, it.g, it.b, primaryCluster.r, primaryCluster.g, primaryCluster.b) >= 48f }
            .filter { visualWeight(it, minShare = 0.040f, isAccentSlot = false) > 0f }
            .maxByOrNull { visualWeight(it, minShare = 0.040f, isAccentSlot = false) }

        val accentCluster = remaining
            .filter { it !== secondaryCluster }
            .filter { cand ->
                val distP = perceptualDist(cand.r, cand.g, cand.b, primaryCluster.r, primaryCluster.g, primaryCluster.b)
                val distS = secondaryCluster?.let {
                    perceptualDist(cand.r, cand.g, cand.b, it.r, it.g, it.b)
                } ?: 999f
                distP >= 48f && distS >= 46f
            }
            .filter { visualWeight(it, minShare = 0.018f, isAccentSlot = true) > 0f }
            .maxByOrNull { visualWeight(it, minShare = 0.018f, isAccentSlot = true) }

        val distinctCount = 1 + (if (secondaryCluster != null) 1 else 0) + (if (accentCluster != null) 1 else 0)

        val primaryStylized = refineCardColor(primaryCluster.toColorInt(), isAccent = false)
        val secondaryStylized = if (secondaryCluster != null) {
            harmonizeSecondaryWithPrimary(
                primaryInt = primaryStylized,
                rawSecondaryInt = refineCardColor(secondaryCluster.toColorInt(), isAccent = false)
            )
        } else {
            deriveSecondaryCompanion(primaryStylized)
        }
        val accentStylized = if (accentCluster != null) {
            refineCardColor(accentCluster.toColorInt(), isAccent = true)
        } else {
            deriveAccentCompanion(primaryStylized, secondaryStylized)
        }

        // Measure surface texture / directional energy (horizontal vs vertical vs complex graphic)
        var edgeAccum = 0f
        var horizEdgeAccum = 0f
        var vertEdgeAccum = 0f
        var edgeSamples = 0
        for (y in 1 until SAMPLE_H - 1) {
            for (x in 1 until SAMPLE_W - 1) {
                val i = y * SAMPLE_W + x
                val dx = (abs(rs[i + 1] - rs[i - 1]) + abs(gs[i + 1] - gs[i - 1]) + abs(bs[i + 1] - bs[i - 1])) / 3f
                val dy = (abs(rs[i + SAMPLE_W] - rs[i - SAMPLE_W]) + abs(gs[i + SAMPLE_W] - gs[i - SAMPLE_W]) + abs(bs[i + SAMPLE_W] - bs[i - SAMPLE_W])) / 3f
                horizEdgeAccum += dx
                vertEdgeAccum += dy
                edgeAccum += (dx + dy) * 0.5f
                edgeSamples++
            }
        }
        val textureEnergy = (edgeAccum / edgeSamples.coerceAtLeast(1)) / 36f
        val directionalRatio = (vertEdgeAccum + 0.01f) / (horizEdgeAccum + 0.01f)

        // Classify spatial layout accurately using regional RGB contrast + cluster geometry
        val layout = classifySpatialLayout(
            primary = primaryCluster,
            secondary = secondaryCluster,
            accent = accentCluster,
            rs = rs,
            gs = gs,
            bs = bs,
            totalPx = totalPx,
            assignments = assignments,
            rawClusters = rawClusters
        )

        val matchedSpec = matchBestCardStyleFrom100(
            primaryInt = primaryStylized,
            secondaryInt = secondaryStylized,
            accentInt = accentStylized,
            distinctColorCount = distinctCount,
            layout = layout,
            textureEnergy = textureEnergy,
            directionalRatio = directionalRatio,
            category = category
        )

        val matchedFormFactorIndex = selectFormFactorIndex(
            spec = matchedSpec,
            category = category,
            isPortrait = isPortraitCard,
            textureEnergy = textureEnergy
        )

        val pHex = (primaryStylized.toLong() and 0xFFFFFFFFL) or 0xFF000000L
        val sHex = (secondaryStylized.toLong() and 0xFFFFFFFFL) or 0xFF000000L
        val aHex = (accentStylized.toLong() and 0xFFFFFFFFL) or 0xFF000000L

        val accentHsv = FloatArray(3)
        Color.colorToHSV(accentStylized, accentHsv)
        val style = when (matchedSpec.motif) {
            PatternMotif.CIRCUIT_TRACES -> HoloSkinStyle.CIRCUIT_PRISM
            PatternMotif.CARBON_HEX -> HoloSkinStyle.CARBON_HEX
            PatternMotif.LASER_SCAN -> HoloSkinStyle.TRON_LASER
            PatternMotif.CONCENTRIC_WAVE -> HoloSkinStyle.NEON_WAVE
            else -> when {
                accentHsv[0] in 45f..110f -> HoloSkinStyle.MARATHON_GRID
                accentHsv[0] in 165f..235f -> HoloSkinStyle.TRON_LASER
                accentHsv[0] in 285f..355f -> HoloSkinStyle.NEON_WAVE
                else -> HoloSkinStyle.CIRCUIT_PRISM
            }
        }

        val summary = "${matchedSpec.name} (${matchedSpec.family}) · $distinctCount Color${if (distinctCount == 1) "" else "s"} · ${layout.displayName}"
        return ExtractedHoloSkin(
            primaryHex = pHex,
            secondaryHex = sHex,
            accentHex = aHex,
            distinctColorCount = distinctCount,
            colorLayout = layout,
            suggestedStyle = style,
            matchedStyleId = matchedSpec.id,
            matchedStyleName = matchedSpec.name,
            matchedMotif = matchedSpec.motif,
            matchedFontStyle = matchedSpec.fontStyle,
            matchedFormFactorIndex = matchedFormFactorIndex,
            paletteSummary = summary
        )
    }

    /**
     * Scores ALL 100 card styles across all 10 aesthetic families without degenerate collapse:
     * combines true perceptual RGB distance, circular hue affinity, saturation/luminance family
     * signature, texture energy, directional pattern grain, color layout, and card category synergy.
     */
    private fun matchBestCardStyleFrom100(
        primaryInt: Int,
        secondaryInt: Int,
        accentInt: Int,
        distinctColorCount: Int,
        layout: CardColorLayout,
        textureEnergy: Float,
        directionalRatio: Float,
        category: PassCategory?
    ): AssetStyleSpec {
        val pHsv = FloatArray(3)
        val sHsv = FloatArray(3)
        val aHsv = FloatArray(3)
        Color.colorToHSV(primaryInt, pHsv)
        Color.colorToHSV(secondaryInt, sHsv)
        Color.colorToHSV(accentInt, aHsv)

        val spHsv = FloatArray(3)
        val saHsv = FloatArray(3)

        val isDarkCard = pHsv[2] < 0.30f
        val isBrightWhiteCard = pHsv[1] < 0.16f && pHsv[2] > 0.78f
        val isHighChromaCard = pHsv[1] > 0.52f || aHsv[1] > 0.65f
        val isMetallicNeutral = pHsv[1] < 0.22f && pHsv[2] in 0.24f..0.78f

        return AssetDesignCatalog.cardStyles.minBy { spec ->
            val sp = spec.primaryHex.toInt()
            val ss = spec.secondaryHex.toInt()
            val sa = spec.accentHex.toInt()

            Color.colorToHSV(sp, spHsv)
            Color.colorToHSV(sa, saHsv)

            val dPrim = perceptualDist(
                Color.red(primaryInt).toFloat(), Color.green(primaryInt).toFloat(), Color.blue(primaryInt).toFloat(),
                Color.red(sp).toFloat(), Color.green(sp).toFloat(), Color.blue(sp).toFloat()
            )
            val dSec = perceptualDist(
                Color.red(secondaryInt).toFloat(), Color.green(secondaryInt).toFloat(), Color.blue(secondaryInt).toFloat(),
                Color.red(ss).toFloat(), Color.green(ss).toFloat(), Color.blue(ss).toFloat()
            )
            val dAcc = perceptualDist(
                Color.red(accentInt).toFloat(), Color.green(accentInt).toFloat(), Color.blue(accentInt).toFloat(),
                Color.red(sa).toFloat(), Color.green(sa).toFloat(), Color.blue(sa).toFloat()
            )

            // Circular hue distance for chromatic cards (strongly separates emerald, sapphire, ruby, gold, coral, etc.)
            val primaryHueDelta = if (pHsv[1] > 0.20f && spHsv[1] > 0.20f) {
                circularHueDist(pHsv[0], spHsv[0]) * 0.85f
            } else if ((pHsv[1] > 0.26f) != (spHsv[1] > 0.26f)) {
                58f
            } else {
                0f
            }

            val accentHueDelta = if (aHsv[1] > 0.24f && saHsv[1] > 0.24f) {
                circularHueDist(aHsv[0], saHsv[0]) * 0.45f
            } else {
                0f
            }

            // Lightness polarity match so light cards don't collapse into dark styles or vice versa
            val valueDelta = abs(pHsv[2] - spHsv[2]) * 125f

            // Gentle layout affinity (never dominates color/family identity)
            val layoutPenalty = if (spec.colorLayout == layout) -14f else 10f

            // Surface motif affinity driven by real measured image texture & directional grain
            val motifScore = when {
                textureEnergy < 0.24f -> when (spec.motif) {
                    PatternMotif.MINIMAL_CLEAN, PatternMotif.BRUSHED_METAL -> -18f
                    PatternMotif.DOT_MATRIX, PatternMotif.TOPO_CONTOURS -> -6f
                    else -> 8f
                }
                textureEnergy > 0.62f -> when (spec.motif) {
                    PatternMotif.CIRCUIT_TRACES, PatternMotif.TACTICAL_GRID,
                    PatternMotif.HAZARD_CHEVRON, PatternMotif.GUILLOCHE_ROSETTE,
                    PatternMotif.STARBURST_RADIAL -> -18f
                    else -> 6f
                }
                directionalRatio > 1.28f || directionalRatio < 0.78f -> when (spec.motif) {
                    PatternMotif.LASER_SCAN, PatternMotif.BRUSHED_METAL,
                    PatternMotif.HAZARD_CHEVRON -> -14f
                    else -> 0f
                }
                else -> when (spec.motif) {
                    PatternMotif.CARBON_HEX, PatternMotif.CONCENTRIC_WAVE,
                    PatternMotif.TOPO_CONTOURS, PatternMotif.DOT_MATRIX -> -10f
                    else -> 0f
                }
            }

            // Category & material family synergy across all 10 families
            val familyBonus = computeFamilyAffinity(
                family = spec.family,
                category = category,
                isDark = isDarkCard,
                isBrightWhite = isBrightWhiteCard,
                isHighChroma = isHighChromaCard,
                isMetallicNeutral = isMetallicNeutral,
                distinctColorCount = distinctColorCount
            )

            dPrim * 1.10f +
                dSec * 0.62f +
                dAcc * 0.55f +
                primaryHueDelta +
                accentHueDelta +
                valueDelta +
                layoutPenalty +
                motifScore +
                familyBonus
        }
    }

    private fun computeFamilyAffinity(
        family: String,
        category: PassCategory?,
        isDark: Boolean,
        isBrightWhite: Boolean,
        isHighChroma: Boolean,
        isMetallicNeutral: Boolean,
        distinctColorCount: Int
    ): Float {
        var bonus = 0f
        when (category) {
            PassCategory.TRANSIT_ACCESS -> {
                if (family in listOf("Marathon Tactical", "Cyber Grid", "Brutalist Industrial")) bonus -= 22f
            }
            PassCategory.BOARDING_PASS -> {
                if (family in listOf("Aerospace Telemetry", "Bauhaus Graphic", "Arctic Minimal")) bonus -= 24f
            }
            PassCategory.EVENT_TICKET -> {
                if (family in listOf("Retro Arcade", "Cyber Grid", "Botanical Organic")) bonus -= 22f
            }
            PassCategory.LOYALTY_GIFT -> {
                if (family in listOf("Mineral & Gem", "Botanical Organic", "Bauhaus Graphic", "Retro Arcade")) bonus -= 18f
            }
            PassCategory.PERSONAL_INFO -> {
                if (family in listOf("Luxury Metal", "Arctic Minimal", "Bauhaus Graphic", "Stealth Carbon")) bonus -= 18f
            }
            PassCategory.CONTACTLESS_TOKEN, PassCategory.WALLET_SHORTCUT -> {
                if (family in listOf("Luxury Metal", "Stealth Carbon", "Cyber Grid")) bonus -= 20f
            }
            null -> Unit
        }
        if (isBrightWhite && family in listOf("Bauhaus Graphic", "Arctic Minimal", "Aerospace Telemetry")) bonus -= 16f
        if (isDark && family in listOf("Stealth Carbon", "Luxury Metal", "Cyber Grid")) bonus -= 14f
        if (isMetallicNeutral && family in listOf("Luxury Metal", "Brutalist Industrial", "Aerospace Telemetry")) bonus -= 14f
        if (isHighChroma && distinctColorCount >= 3 && family in listOf("Marathon Tactical", "Retro Arcade", "Bauhaus Graphic", "Mineral & Gem")) bonus -= 14f
        return bonus
    }

    /**
     * Selects one of the 10 distinct 3D card form factors based on physical orientation,
     * card category, and matched style family instead of hardcoding index 0.
     */
    private fun selectFormFactorIndex(
        spec: AssetStyleSpec,
        category: PassCategory?,
        isPortrait: Boolean,
        textureEnergy: Float
    ): Int {
        if (isPortrait) return 3 // Vertical Badge (portrait ID)
        return when (category) {
            PassCategory.TRANSIT_ACCESS -> if (spec.family == "Marathon Tactical") 1 else 8 // Octa Tactical / Stepped Keycard
            PassCategory.BOARDING_PASS -> if (spec.family == "Aerospace Telemetry") 2 else 4 // Cyber Notched / Slim Alloy Blade
            PassCategory.EVENT_TICKET -> if (spec.family == "Retro Arcade") 2 else 7 // Cyber Notched / Aero Capsule
            PassCategory.LOYALTY_GIFT -> when {
                spec.family == "Bauhaus Graphic" -> 0 // ISO Classic Slab
                spec.family == "Mineral & Gem" -> 6 // Hex Shield Card
                else -> 7 // Aero Capsule
            }
            else -> when (spec.family) {
                "Luxury Metal" -> 4 // Slim Alloy Blade
                "Stealth Carbon", "Brutalist Industrial" -> 5 // Armored Vault
                "Cyber Grid" -> 2 // Cyber Notched
                "Marathon Tactical" -> 1 // Octa Tactical
                "Mineral & Gem" -> 6 // Hex Shield Card
                "Aerospace Telemetry" -> 8 // Stepped Keycard
                else -> if (textureEnergy < 0.25f) 0 else 0 // ISO Classic Slab
            }
        }
    }

    private fun circularHueDist(h1: Float, h2: Float): Float {
        val diff = abs(h1 - h2)
        return min(diff, 360f - diff)
    }

    /**
     * Classifies the photographed card's typography/text style using OCR text box aspect ratios,
     * character casing/numeric makeup, and visual card aesthetic.
     */
    fun classifyFontStyle(
        ocrLines: List<String>,
        textBoxes: List<Rect>,
        fallbackStyle: CardFontStyle,
        primaryHex: Long
    ): CardFontStyle {
        if (ocrLines.isEmpty()) return fallbackStyle
        val joined = ocrLines.joinToString(" ")
        val digitRatio = joined.count { it.isDigit() }.toFloat() / joined.length.coerceAtLeast(1)
        val upperRatio = joined.count { it.isUpperCase() }.toFloat() / joined.count { it.isLetter() }.coerceAtLeast(1)
        val lowerRatio = joined.count { it.isLowerCase() }.toFloat() / joined.count { it.isLetter() }.coerceAtLeast(1)

        var aspectSum = 0f
        var aspectCount = 0
        val pairs = minOf(ocrLines.size, textBoxes.size)
        for (i in 0 until pairs) {
            val len = ocrLines[i].length.coerceAtLeast(1)
            val box = textBoxes[i]
            val h = box.height().toFloat()
            val w = box.width().toFloat()
            if (h > 6f && w > 6f) {
                aspectSum += (w / len) / h
                aspectCount++
            }
        }
        val charAspect = if (aspectCount > 0) aspectSum / aspectCount else 0.56f

        val pHsv = FloatArray(3)
        Color.colorToHSV(primaryHex.toInt(), pHsv)
        val isLuxuryDarkOrGold = (pHsv[2] < 0.24f) || (pHsv[0] in 32f..55f && pHsv[1] in 0.2f..0.75f)

        return when {
            digitRatio > 0.42f -> CardFontStyle.JETBRAINS_MONO
            charAspect > 0.72f -> CardFontStyle.WIDE_MINIMAL
            charAspect < 0.44f -> CardFontStyle.CONDENSED_TECH
            lowerRatio > 0.52f && isLuxuryDarkOrGold -> CardFontStyle.ITALIC_SIGNATURE
            lowerRatio > 0.48f -> CardFontStyle.SPACE_GROTESK
            upperRatio > 0.88f && isLuxuryDarkOrGold -> CardFontStyle.CLASSIC_SERIF
            upperRatio > 0.85f && pHsv[1] > 0.55f -> CardFontStyle.BOLD_STENCIL
            else -> fallbackStyle
        }
    }

    private fun refineCardColor(colorInt: Int, isAccent: Boolean): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(colorInt, hsv)
        val hue = hsv[0]
        val sat = hsv[1]
        val value = hsv[2]

        return when {
            value < 0.22f -> {
                hsv[0] = hue
                hsv[1] = (sat * 0.72f).coerceAtMost(0.32f)
                hsv[2] = value.coerceIn(0.10f, 0.24f)
                Color.HSVToColor(hsv)
            }
            sat < 0.14f && value > 0.72f -> {
                hsv[0] = hue
                hsv[1] = (sat * 0.75f).coerceAtMost(0.10f)
                hsv[2] = value.coerceIn(0.86f, 0.95f)
                Color.HSVToColor(hsv)
            }
            sat < 0.18f -> {
                hsv[0] = hue
                hsv[1] = (sat * 0.85f).coerceAtMost(0.16f)
                hsv[2] = value.coerceIn(0.28f, 0.78f)
                Color.HSVToColor(hsv)
            }
            sat < 0.56f -> {
                hsv[0] = hue
                hsv[1] = (sat * if (isAccent) 1.12f else 1.06f).coerceIn(0.18f, 0.64f)
                hsv[2] = (value * if (isAccent) 1.08f else 1.04f).coerceIn(if (isAccent) 0.34f else 0.22f, 0.90f)
                Color.HSVToColor(hsv)
            }
            else -> {
                hsv[0] = hue
                hsv[1] = (sat * if (isAccent) 1.05f else 1.02f).coerceIn(0.52f, 0.88f)
                hsv[2] = (value * if (isAccent) 1.06f else 1.03f).coerceIn(if (isAccent) 0.38f else 0.28f, 0.92f)
                Color.HSVToColor(hsv)
            }
        }
    }

    private fun harmonizeSecondaryWithPrimary(primaryInt: Int, rawSecondaryInt: Int): Int {
        val dist = perceptualDist(
            Color.red(primaryInt).toFloat(), Color.green(primaryInt).toFloat(), Color.blue(primaryInt).toFloat(),
            Color.red(rawSecondaryInt).toFloat(), Color.green(rawSecondaryInt).toFloat(), Color.blue(rawSecondaryInt).toFloat()
        )
        return if (dist < 42f) deriveSecondaryCompanion(primaryInt) else rawSecondaryInt
    }

    private fun deriveSecondaryCompanion(primaryInt: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(primaryInt, hsv)
        if (hsv[1] < 0.16f) {
            hsv[2] = if (hsv[2] > 0.55f) (hsv[2] - 0.14f).coerceIn(0.66f, 0.82f) else (hsv[2] + 0.12f).coerceIn(0.20f, 0.36f)
        } else {
            hsv[0] = (hsv[0] + 10f) % 360f
            hsv[2] = if (hsv[2] > 0.52f) (hsv[2] - 0.17f).coerceAtLeast(0.22f) else (hsv[2] + 0.15f).coerceAtMost(0.84f)
            hsv[1] = (hsv[1] * 0.92f).coerceIn(0.14f, 0.80f)
        }
        return Color.HSVToColor(hsv)
    }

    private fun deriveAccentCompanion(primaryInt: Int, secondaryInt: Int): Int {
        val pHsv = FloatArray(3)
        Color.colorToHSV(primaryInt, pHsv)
        val sHsv = FloatArray(3)
        Color.colorToHSV(secondaryInt, sHsv)

        val isNeutralCard = pHsv[1] < 0.18f && sHsv[1] < 0.22f
        if (isNeutralCard) {
            return when {
                pHsv[2] < 0.30f -> Color.rgb(212, 175, 55)
                pHsv[2] > 0.72f -> Color.rgb(32, 68, 138)
                else -> Color.rgb(228, 234, 244)
            }
        }
        val isWarmHue = pHsv[0] < 65f || pHsv[0] > 310f
        return when {
            pHsv[2] < 0.42f && isWarmHue -> Color.rgb(232, 204, 146)
            pHsv[2] < 0.42f -> Color.rgb(176, 212, 236)
            isWarmHue -> Color.rgb(28, 34, 46)
            else -> Color.rgb(226, 184, 92)
        }
    }

    /**
     * Measures real spatial color distribution across top/bottom halves, left/right halves,
     * diagonals, and border vs center so every card maps accurately across all 6 layouts.
     */
    private fun classifySpatialLayout(
        primary: ColorCluster,
        secondary: ColorCluster?,
        accent: ColorCluster?,
        rs: FloatArray,
        gs: FloatArray,
        bs: FloatArray,
        totalPx: Int,
        assignments: IntArray,
        rawClusters: Array<ColorCluster>
    ): CardColorLayout {
        // Compute regional average colors directly from pixels (even works for smooth gradients!)
        fun meanRegion(x0: Int, x1: Int, y0: Int, y1: Int): FloatArray {
            var sr = 0f; var sg = 0f; var sb = 0f; var cnt = 0
            for (y in y0 until y1) {
                val row = y * SAMPLE_W
                for (x in x0 until x1) {
                    val idx = row + x
                    sr += rs[idx]; sg += gs[idx]; sb += bs[idx]; cnt++
                }
            }
            val n = cnt.coerceAtLeast(1)
            return floatArrayOf(sr / n, sg / n, sb / n)
        }

        val topMean = meanRegion(0, SAMPLE_W, 0, SAMPLE_H / 2)
        val botMean = meanRegion(0, SAMPLE_W, SAMPLE_H / 2, SAMPLE_H)
        val leftMean = meanRegion(0, SAMPLE_W / 2, 0, SAMPLE_H)
        val rightMean = meanRegion(SAMPLE_W / 2, SAMPLE_W, 0, SAMPLE_H)
        val tlMean = meanRegion(0, SAMPLE_W / 2, 0, SAMPLE_H / 2)
        val brMean = meanRegion(SAMPLE_W / 2, SAMPLE_W, SAMPLE_H / 2, SAMPLE_H)
        val trMean = meanRegion(SAMPLE_W / 2, SAMPLE_W, 0, SAMPLE_H / 2)
        val blMean = meanRegion(0, SAMPLE_W / 2, SAMPLE_H / 2, SAMPLE_H)
        val centerMean = meanRegion(SAMPLE_W / 4, SAMPLE_W * 3 / 4, SAMPLE_H / 4, SAMPLE_H * 3 / 4)

        val horizDiff = perceptualDist(topMean[0], topMean[1], topMean[2], botMean[0], botMean[1], botMean[2])
        val vertDiff = perceptualDist(leftMean[0], leftMean[1], leftMean[2], rightMean[0], rightMean[1], rightMean[2])
        val diagDiff = maxOf(
            perceptualDist(tlMean[0], tlMean[1], tlMean[2], brMean[0], brMean[1], brMean[2]),
            perceptualDist(trMean[0], trMean[1], trMean[2], blMean[0], blMean[1], blMean[2])
        )

        var borderR = 0f; var borderG = 0f; var borderB = 0f; var borderN = 0
        for (y in 0 until SAMPLE_H) {
            for (x in 0 until SAMPLE_W) {
                if (x < 6 || x >= SAMPLE_W - 6 || y < 5 || y >= SAMPLE_H - 5) {
                    val idx = y * SAMPLE_W + x
                    borderR += rs[idx]; borderG += gs[idx]; borderB += bs[idx]; borderN++
                }
            }
        }
        val bN = borderN.coerceAtLeast(1)
        val borderDiff = perceptualDist(borderR / bN, borderG / bN, borderB / bN, centerMean[0], centerMean[1], centerMean[2])

        if (secondary == null) {
            return when {
                borderDiff > 32f -> CardColorLayout.FRAMED_INSET
                diagDiff > 34f && diagDiff > horizDiff * 1.15f && diagDiff > vertDiff * 1.15f -> CardColorLayout.DIAGONAL_SLASH
                horizDiff > 28f && horizDiff > vertDiff * 1.15f -> CardColorLayout.HORIZONTAL_SPLIT
                vertDiff > 28f && vertDiff > horizDiff * 1.15f -> CardColorLayout.VERTICAL_SPLIT
                else -> CardColorLayout.SOLID_BAND
            }
        }

        val primaryShare = primary.count.toFloat() / totalPx
        val secShare = secondary.count.toFloat() / totalPx
        val accShare = (accent?.count ?: 0).toFloat() / totalPx
        val dx = abs(primary.meanX - secondary.meanX)
        val dy = abs(primary.meanY - secondary.meanY)

        var diagA = 0
        var diagB = 0
        for (y in 0 until SAMPLE_H) {
            val ny = y.toFloat() / SAMPLE_H
            for (x in 0 until SAMPLE_W) {
                val nx = x.toFloat() / SAMPLE_W
                val c = rawClusters[assignments[y * SAMPLE_W + x]]
                if (perceptualDist(c.r, c.g, c.b, secondary.r, secondary.g, secondary.b) < 52f) {
                    if (nx + ny > 1.0f) diagA++ else diagB++
                }
            }
        }
        val diagSkew = abs(diagA - diagB).toFloat() / (diagA + diagB).coerceAtLeast(1)

        return when {
            (secondary.borderRatio > 0.56f && secShare in 0.10f..0.46f) || (borderDiff > 44f && borderDiff > horizDiff && borderDiff > vertDiff) ->
                CardColorLayout.FRAMED_INSET
            // Clean mostly-solid card with accent swoosh/stripes (e.g. white card with corner/band brand ribbon)
            primaryShare > 0.66f && accent != null && secShare < 0.24f ->
                if (dx > 0.16f && dy > 0.14f && diagSkew > 0.34f) CardColorLayout.TRI_STRIPE else CardColorLayout.SOLID_BAND
            (dx > 0.13f && dy > 0.12f && diagSkew > 0.28f) || (diagDiff > 46f && diagDiff > horizDiff * 1.12f && diagDiff > vertDiff * 1.12f) ->
                CardColorLayout.DIAGONAL_SLASH
            (dy > 0.13f && dy > dx * 1.15f) || (horizDiff > 36f && horizDiff > vertDiff * 1.15f) ->
                CardColorLayout.HORIZONTAL_SPLIT
            (dx > 0.14f && dx > dy * 1.15f) || (vertDiff > 36f && vertDiff > horizDiff * 1.15f) ->
                CardColorLayout.VERTICAL_SPLIT
            accent != null && secShare >= 0.11f && accShare >= 0.025f ->
                CardColorLayout.TRI_STRIPE
            secShare >= 0.22f ->
                CardColorLayout.FRAMED_INSET
            else ->
                CardColorLayout.SOLID_BAND
        }
    }

    private fun perceptualDistSq(r1: Float, g1: Float, b1: Float, r2: Float, g2: Float, b2: Float): Float {
        val rMean = (r1 + r2) * 0.5f
        val dr = r1 - r2
        val dg = g1 - g2
        val db = b1 - b2
        return (2f + rMean / 256f) * dr * dr + 4f * dg * dg + (2f + (255f - rMean) / 256f) * db * db
    }

    private fun perceptualDist(r1: Float, g1: Float, b1: Float, r2: Float, g2: Float, b2: Float): Float =
        sqrt(perceptualDistSq(r1, g1, b1, r2, g2, b2))
}
