package com.example.graphics3d

import android.graphics.Bitmap
import com.example.data.model.AssetDesignCatalog
import com.example.data.model.AssetType
import com.example.util.BarcodeEngine
import com.example.util.CardSymbolExtractor
import com.example.util.DecodedSymbolGlyph
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * High-Poly 3D Machined Hardware Chassis Geometry for all 40 Form Factors
 * (10 Card shapes, 10 Chip shapes, 10 Tag shapes, 10 Coin shapes)
 * featuring:
 * - High-resolution smooth contours (96–144 perimeter segments, micro-filleted corners)
 * - Multi-ring curved quarter-round bullnose bevels (4 rings front + 4 rings back) with smooth normals
 * - Precision subtle hardware detailing (refined coin reeds, flush tag eyelets, micro SMD chip leads)
 * - Tactile low-profile beveled 3D raised typography, freehand strokes, emblems, and QR codes
 */
data class CardChassisMeshes(
    val halfW: Float,
    val halfH: Float,
    val halfD: Float,
    val frontCap: Mesh3D,
    val backCap: Mesh3D,
    val frontBevel: Mesh3D,
    val backBevel: Mesh3D,
    val edgeTopLip: Mesh3D,
    val edgeAccentCore: Mesh3D,
    val edgeBottomChassis: Mesh3D,
    val hardwareDetail: Mesh3D? = null,
    val hardwareDetailMetallic: Boolean = false
)

object Card3DMeshAssets {

    const val CARD_HALF_W = 0.793f
    const val CARD_HALF_H = 0.500f
    const val CARD_HALF_D = 0.044f

    fun buildCardChassisMeshes(): CardChassisMeshes =
        buildChassisMeshes(AssetType.CARD, 0)

    /**
     * Builds high-poly, smooth-beveled 3D chassis geometry for any of the 40 form factors
     * across Cards (10), Key Chips (10), Key Tags (10), and Key Coins (10).
     */
    fun buildChassisMeshes(assetType: AssetType, formFactorIndex: Int): CardChassisMeshes {
        val spec = AssetDesignCatalog.formFactorFor(assetType, formFactorIndex)
        val hw = spec.halfWidth
        val hh = spec.halfHeight
        val hd = spec.halfDepth
        val bevelRadius = when {
            assetType == AssetType.CARD && formFactorIndex == 5 -> 0.022f // Armored heavy plate
            assetType == AssetType.COIN && formFactorIndex == 1 -> 0.019f // Heavy bullion bevel
            assetType == AssetType.CARD && formFactorIndex == 4 -> 0.009f // Slim alloy blade
            else -> 0.015f
        }.coerceAtMost(hd * 0.44f)

        val outerRaw = when (assetType) {
            AssetType.CARD -> buildCardOuterPoints(formFactorIndex, hw, hh)
            AssetType.CHIP -> buildChipOuterPoints(formFactorIndex, hw, hh)
            AssetType.TAG -> buildTagOuterPoints(formFactorIndex, hw, hh)
            AssetType.COIN -> buildCoinOuterPoints(formFactorIndex, hw, hh)
        }
        val outerRing = computeOutwardNormals(outerRaw)

        // Build 4-ring smooth curved quarter-round bullnose bevels for front (+Z) & back (-Z)
        val bevelSteps = 4
        val frontRings = ArrayList<Pair<List<Point2D>, Float>>(bevelSteps + 1)
        val backRings = ArrayList<Pair<List<Point2D>, Float>>(bevelSteps + 1)
        for (s in 0..bevelSteps) {
            val theta = (PI * 0.5) * (s.toDouble() / bevelSteps) // 0 (cap edge) -> PI/2 (side wall)
            val inset = bevelRadius * (1.0 - sin(theta)).toFloat()
            val dz = bevelRadius * (1.0 - cos(theta)).toFloat()
            val ring = insetRing(outerRing, inset, hw, hh)
            frontRings.add(Pair(ring, hd - dz))
            backRings.add(Pair(ring, -hd + dz))
        }

        val innerCapRing = frontRings.first().first
        val zFrontBevelEnd = hd - bevelRadius
        val zCoreTop = hd * 0.22f
        val zCoreBot = -hd * 0.22f
        val zBackBevelStart = -hd + bevelRadius

        val (hwDetail, isMetallic) = when (assetType) {
            AssetType.CARD -> {
                if (formFactorIndex == 3) {
                    Pair(buildTopLanyardCollar(hh, hd), true)
                } else {
                    Pair(buildCardPrecisionEdgeAccent(hw, hh, hd, formFactorIndex), formFactorIndex == 4 || formFactorIndex == 5)
                }
            }
            AssetType.CHIP -> Pair(buildChipPrecisionHardware(formFactorIndex, hw, hh, hd), true)
            AssetType.TAG -> Pair(buildTagSmoothEyeletRing(hh, hd), true)
            AssetType.COIN -> Pair(buildCoinPrecisionHardware(formFactorIndex, hw, hh, hd), true)
        }

        return CardChassisMeshes(
            halfW = hw,
            halfH = hh,
            halfD = hd,
            frontCap = buildHighPolyCapMesh(innerCapRing, hd, hw, hh, isFront = true),
            backCap = buildHighPolyCapMesh(innerCapRing, -hd, hw, hh, isFront = false),
            frontBevel = buildMultiRingCurvedBevel(frontRings, isFront = true),
            backBevel = buildMultiRingCurvedBevel(backRings.reversed(), isFront = false),
            edgeTopLip = buildRingStripMesh(outerRing, zFrontBevelEnd, outerRing, zCoreTop),
            edgeAccentCore = buildRingStripMesh(outerRing, zCoreTop, outerRing, zCoreBot),
            edgeBottomChassis = buildRingStripMesh(outerRing, zCoreBot, outerRing, zBackBevelStart),
            hardwareDetail = hwDetail,
            hardwareDetailMetallic = isMetallic
        )
    }

    // ======================== 40 HIGH-POLY SMOOTH 2D CONTOURS ========================

    private fun buildCardOuterPoints(idx: Int, hw: Float, hh: Float): List<Pair<Float, Float>> = when (idx) {
        0 -> roundedRectPts(hw, hh, 0.085f, 20)
        1 -> filletPolygonPts(chamferedRectPts(hw, hh, 0.140f), 0.024f, 6)
        2 -> filletPolygonPts(
            listOf(
                Pair(hw, hh - 0.165f), Pair(hw - 0.185f, hh),
                Pair(-hw + 0.055f, hh), Pair(-hw, hh - 0.055f),
                Pair(-hw, -hh + 0.145f), Pair(-hw + 0.165f, -hh),
                Pair(hw - 0.055f, -hh), Pair(hw, -hh + 0.055f)
            ),
            0.020f, 6
        )
        3 -> roundedRectPts(hw, hh, 0.078f, 20) // Vertical Badge
        4 -> roundedRectPts(hw, hh, 0.044f, 16) // Slim Alloy Blade
        5 -> filletPolygonPts(chamferedRectPts(hw, hh, 0.105f), 0.022f, 6) // Armored Vault
        6 -> filletPolygonPts(
            listOf(
                Pair(hw, 0f),
                Pair(hw * 0.78f, hh), Pair(-hw * 0.78f, hh),
                Pair(-hw, 0f),
                Pair(-hw * 0.78f, -hh), Pair(hw * 0.78f, -hh)
            ),
            0.036f, 8
        )
        7 -> roundedRectPts(hw, hh, hh * 0.94f, 28) // Aero Capsule smooth pill ends
        8 -> filletPolygonPts(
            listOf(
                Pair(hw, hh * 0.56f), Pair(hw * 0.87f, hh * 0.56f), Pair(hw * 0.87f, hh),
                Pair(-hw + 0.065f, hh), Pair(-hw, hh - 0.065f),
                Pair(-hw, -hh + 0.065f), Pair(-hw + 0.065f, -hh),
                Pair(hw * 0.87f, -hh), Pair(hw * 0.87f, -hh * 0.56f), Pair(hw, -hh * 0.56f)
            ),
            0.018f, 5
        )
        else -> roundedRectPts(hw, hh, 0.105f, 20) // Square Smart Pass
    }

    private fun buildChipOuterPoints(idx: Int, hw: Float, hh: Float): List<Pair<Float, Float>> = when (idx) {
        0 -> roundedRectPts(hw, hh, 0.046f, 16)  // QFN Micro Package
        1 -> filletPolygonPts(chamferedRectPts(hw, hh, hw * 0.34f), 0.024f, 6) // Octa Silicon Die
        2 -> roundedRectPts(hw, hh, hw * 0.28f, 20) // Wafer Core Module
        3 -> roundedRectPts(hw, hh, 0.036f, 14)  // DIP Security IC
        4 -> filletPolygonPts(regularPolygonPts(6, hw, hh, 0.0), 0.036f, 8) // Hex Neural Core
        5 -> filletPolygonPts(
            listOf(
                Pair(hw, 0f), Pair(hw * 0.16f, hh), Pair(-hw * 0.16f, hh),
                Pair(-hw, 0f), Pair(-hw * 0.16f, -hh), Pair(hw * 0.16f, -hh)
            ),
            0.030f, 8
        )
        6 -> filletPolygonPts(chamferedRectPts(hw, hh, 0.085f), 0.022f, 6) // Shielded Enclave
        7 -> filletPolygonPts(
            listOf(
                Pair(hw, hh - 0.155f), Pair(hw - 0.155f, hh),
                Pair(-hw + 0.048f, hh), Pair(-hw, hh - 0.048f),
                Pair(-hw, -hh + 0.048f), Pair(-hw + 0.048f, -hh),
                Pair(hw - 0.048f, -hh), Pair(hw, -hh + 0.048f)
            ),
            0.018f, 6
        )
        8 -> filletPolygonPts(
            listOf(
                Pair(hw, hh * 0.55f), Pair(hw * 0.85f, hh * 0.55f), Pair(hw * 0.85f, hh),
                Pair(-hw * 0.85f, hh), Pair(-hw * 0.85f, hh * 0.55f), Pair(-hw, hh * 0.55f),
                Pair(-hw, -hh * 0.55f), Pair(-hw * 0.85f, -hh * 0.55f), Pair(-hw * 0.85f, -hh),
                Pair(hw * 0.85f, -hh), Pair(hw * 0.85f, -hh * 0.55f), Pair(hw, -hh * 0.55f)
            ),
            0.016f, 5
        )
        else -> roundedRectPts(hw, hh, hh * 0.92f, 24) // Bio-Chip Capsule
    }

    private fun buildTagOuterPoints(idx: Int, hw: Float, hh: Float): List<Pair<Float, Float>> = when (idx) {
        0 -> roundedRectPts(hw, hh, hw * 0.42f, 20) // Military Dog-Tag
        1 -> buildTeardropPts(hw, hh)               // Teardrop RFID Fob (96 segs)
        2 -> filletPolygonPts(
            listOf(
                Pair(hw, hh * 0.46f), Pair(0f, hh), Pair(-hw, hh * 0.46f),
                Pair(-hw, -hh * 0.46f), Pair(0f, -hh), Pair(hw, -hh * 0.46f)
            ),
            0.036f, 8
        )
        3 -> filletPolygonPts(
            listOf(
                Pair(hw, hh * 0.72f), Pair(hw * 0.74f, hh), Pair(-hw * 0.74f, hh),
                Pair(-hw, hh * 0.72f), Pair(-hw * 0.92f, -hh * 0.22f),
                Pair(-hw * 0.52f, -hh * 0.72f), Pair(0f, -hh),
                Pair(hw * 0.52f, -hh * 0.72f), Pair(hw * 0.92f, -hh * 0.22f)
            ),
            0.030f, 6
        )
        4 -> roundedRectPts(hw, hh, hw * 0.94f, 28) // Capsule Keyfob
        5 -> filletPolygonPts(chamferedRectPts(hw, hh, hw * 0.34f), 0.024f, 6) // Beveled Luggage Tag
        6 -> filletPolygonPts(
            listOf(
                Pair(hw, hh * 0.05f), Pair(hw * 0.24f, hh), Pair(-hw * 0.24f, hh),
                Pair(-hw, hh * 0.05f), Pair(0f, -hh)
            ),
            0.036f, 8
        )
        7 -> filletPolygonPts(
            listOf(
                Pair(hw * 0.72f, hh), Pair(-hw * 0.72f, hh),
                Pair(-hw * 0.72f, hh * 0.58f), Pair(-hw, hh * 0.42f),
                Pair(-hw, -hh * 0.74f), Pair(-hw * 0.74f, -hh),
                Pair(hw * 0.74f, -hh), Pair(hw, -hh * 0.74f),
                Pair(hw, hh * 0.42f), Pair(hw * 0.72f, hh * 0.58f)
            ),
            0.022f, 6
        )
        8 -> filletPolygonPts(
            listOf(
                Pair(hw, hh * 0.85f), Pair(hw * 0.82f, hh), Pair(-hw * 0.82f, hh),
                Pair(-hw, hh * 0.85f), Pair(-hw, -hh * 0.34f),
                Pair(0f, -hh), Pair(hw, -hh * 0.34f)
            ),
            0.026f, 6
        )
        else -> filletPolygonPts(chamferedRectPts(hw, hh, hw * 0.42f), 0.024f, 6) // Octa Vault Tag
    }

    private fun buildCoinOuterPoints(idx: Int, hw: Float, hh: Float): List<Pair<Float, Float>> = when (idx) {
        0 -> regularPolygonPts(120, hw, hh, 0.0)                       // Ultra-smooth Sovereign Round
        1 -> regularPolygonPts(120, hw, hh, 0.0)                       // Ultra-smooth Heavy Bullion
        2 -> filletPolygonPts(regularPolygonPts(8, hw, hh, PI / 8.0), 0.034f, 8)   // Octagon Medallion
        3 -> filletPolygonPts(regularPolygonPts(10, hw, hh, PI / 10.0), 0.028f, 6) // Decagon Mint
        4 -> filletPolygonPts(regularPolygonPts(12, hw, hh, PI / 12.0), 0.024f, 6) // Dodecagon Crest
        5 -> buildScallopedCoinPts(12, hw, hh)                         // Refined subtle 12-lobe Scalloped
        6 -> filletPolygonPts(regularPolygonPts(6, hw, hh, 0.0), 0.040f, 8)        // Hex Vault Token
        7 -> roundedRectPts(hw, hh, 0.11f, 20)                         // Square Mint Coin
        8 -> buildCogGearCoinPts(20, hw, hh)                           // Refined subtle 20-notch Cog Token
        else -> regularPolygonPts(120, hw, hh, 0.0)                    // Imperial Ring Mint
    }

    private fun roundedRectPts(hw: Float, hh: Float, radius: Float, segs: Int): List<Pair<Float, Float>> {
        val pts = ArrayList<Pair<Float, Float>>(segs * 4 + 4)
        val r = radius.coerceAtMost(minOf(hw, hh) * 0.96f)
        val corners = listOf(
            Triple(hw - r, hh - r, 0.0),
            Triple(-hw + r, hh - r, PI * 0.5),
            Triple(-hw + r, -hh + r, PI),
            Triple(hw - r, -hh + r, PI * 1.5)
        )
        for ((cx, cy, startAngle) in corners) {
            for (i in 0 until segs) {
                val angle = startAngle + (PI * 0.5) * (i.toDouble() / segs)
                pts.add(Pair(cx + r * cos(angle).toFloat(), cy + r * sin(angle).toFloat()))
            }
        }
        return pts
    }

    /**
     * Smoothly fillets every corner of an arbitrary polygon with quadratic Bezier curves
     * so faceted shapes look CNC-machined with continuous specular highlights instead of low-poly!
     */
    private fun filletPolygonPts(
        raw: List<Pair<Float, Float>>,
        filletDist: Float,
        arcSegs: Int
    ): List<Pair<Float, Float>> {
        val n = raw.size
        if (n < 3) return raw
        val out = ArrayList<Pair<Float, Float>>(n * (arcSegs + 1))
        for (i in 0 until n) {
            val prev = raw[(i - 1 + n) % n]
            val curr = raw[i]
            val next = raw[(i + 1) % n]

            val dx1 = prev.first - curr.first
            val dy1 = prev.second - curr.second
            val l1 = hypot(dx1.toDouble(), dy1.toDouble()).toFloat().coerceAtLeast(1e-5f)

            val dx2 = next.first - curr.first
            val dy2 = next.second - curr.second
            val l2 = hypot(dx2.toDouble(), dy2.toDouble()).toFloat().coerceAtLeast(1e-5f)

            val d = filletDist.coerceAtMost(minOf(l1, l2) * 0.36f)
            val ax = curr.first + (dx1 / l1) * d
            val ay = curr.second + (dy1 / l1) * d
            val bx = curr.first + (dx2 / l2) * d
            val by = curr.second + (dy2 / l2) * d

            for (s in 0..arcSegs) {
                val t = s.toFloat() / arcSegs
                val omt = 1f - t
                val px = omt * omt * ax + 2f * omt * t * curr.first + t * t * bx
                val py = omt * omt * ay + 2f * omt * t * curr.second + t * t * by
                out.add(Pair(px, py))
            }
        }
        return out
    }

    private fun chamferedRectPts(hw: Float, hh: Float, c: Float): List<Pair<Float, Float>> {
        val k = c.coerceAtMost(minOf(hw, hh) * 0.48f)
        return listOf(
            Pair(hw, hh - k), Pair(hw - k, hh),
            Pair(-hw + k, hh), Pair(-hw, hh - k),
            Pair(-hw, -hh + k), Pair(-hw + k, -hh),
            Pair(hw - k, -hh), Pair(hw, -hh + k)
        )
    }

    private fun regularPolygonPts(sides: Int, hw: Float, hh: Float, phase: Double): List<Pair<Float, Float>> {
        val pts = ArrayList<Pair<Float, Float>>(sides)
        for (i in 0 until sides) {
            val a = phase + (2.0 * PI * i) / sides
            pts.add(Pair(hw * cos(a).toFloat(), hh * sin(a).toFloat()))
        }
        return pts
    }

    private fun buildTeardropPts(hw: Float, hh: Float): List<Pair<Float, Float>> {
        val segs = 96
        val pts = ArrayList<Pair<Float, Float>>(segs)
        for (i in 0 until segs) {
            val a = (2.0 * PI * i) / segs
            val sy = sin(a).toFloat()
            val taper = 1f - 0.30f * ((sy + 1f) * 0.5f)
            pts.add(Pair(hw * taper * cos(a).toFloat(), hh * sy))
        }
        return pts
    }

    /**
     * Subtle, numismatic scalloped edge (gentle 2.2% wave amplitude across 144 smooth segments).
     */
    private fun buildScallopedCoinPts(lobes: Int, hw: Float, hh: Float): List<Pair<Float, Float>> {
        val segs = lobes * 12
        val pts = ArrayList<Pair<Float, Float>>(segs)
        for (i in 0 until segs) {
            val a = (2.0 * PI * i) / segs
            val mod = 0.978f + 0.022f * cos(a * lobes).toFloat()
            pts.add(Pair(hw * mod * cos(a).toFloat(), hh * mod * sin(a).toFloat()))
        }
        return pts
    }

    /**
     * Subtle, precision-machined gear-notched coin edge (gentle 3.2% relief with smooth cosine ramps).
     */
    private fun buildCogGearCoinPts(teeth: Int, hw: Float, hh: Float): List<Pair<Float, Float>> {
        val segs = teeth * 8
        val pts = ArrayList<Pair<Float, Float>>(segs)
        for (i in 0 until segs) {
            val a = (2.0 * PI * i) / segs
            val wave = cos(a * teeth).toFloat()
            // Softly clamped cosine creates smooth flat-topped subtle micro-teeth with zero harsh spikes
            val shaped = (wave * 1.45f).coerceIn(-1f, 1f)
            val mod = 0.984f + 0.016f * shaped
            pts.add(Pair(hw * mod * cos(a).toFloat(), hh * mod * sin(a).toFloat()))
        }
        return pts
    }

    private fun insetRing(outer: List<Point2D>, inset: Float, hw: Float, hh: Float): List<Point2D> {
        val sx = ((hw - inset) / hw).coerceIn(0.75f, 1.0f)
        val sy = ((hh - inset) / hh).coerceIn(0.75f, 1.0f)
        return outer.map { p -> Point2D(p.x * sx, p.y * sy, p.nx, p.ny) }
    }

    private fun computeOutwardNormals(raw: List<Pair<Float, Float>>): List<Point2D> {
        val n = raw.size
        return List(n) { i ->
            val prev = raw[(i - 1 + n) % n]
            val curr = raw[i]
            val next = raw[(i + 1) % n]
            val dx1 = curr.first - prev.first
            val dy1 = curr.second - prev.second
            val dx2 = next.first - curr.first
            val dy2 = next.second - curr.second
            val l1 = hypot(dx1.toDouble(), dy1.toDouble()).toFloat().coerceAtLeast(1e-5f)
            val l2 = hypot(dx2.toDouble(), dy2.toDouble()).toFloat().coerceAtLeast(1e-5f)
            var nx = (dy1 / l1) + (dy2 / l2)
            var ny = (-dx1 / l1) + (-dx2 / l2)
            val nl = hypot(nx.toDouble(), ny.toDouble()).toFloat()
            if (nl < 1e-4f) {
                val rl = hypot(curr.first.toDouble(), curr.second.toDouble()).toFloat().coerceAtLeast(1e-5f)
                nx = curr.first / rl
                ny = curr.second / rl
            } else {
                nx /= nl
                ny /= nl
            }
            Point2D(curr.first, curr.second, nx, ny)
        }
    }

    // ======================== REFINED TACTILE 3D RAISED TEXT & FREEHAND EXTRUSION ========================

    /**
     * Converts a high-resolution text/stroke mask into a refined, low-profile tactile 3D relief mesh
     * with softly beveled sidewall normals (not overly tall blocky Lego cubes!).
     * Default extrudeHeight = 0.0028f gives realistic credit-card / stamped-metal relief height.
     */
    fun buildExtrudedMaskMesh(
        maskBitmap: Bitmap,
        halfW: Float,
        halfH: Float,
        halfD: Float,
        onBackFace: Boolean = false,
        extrudeHeight: Float = 0.0028f
    ): Mesh3D? {
        val mw = maskBitmap.width
        val mh = maskBitmap.height
        if (mw <= 2 || mh <= 2) return null

        val pixels = IntArray(mw * mh)
        maskBitmap.getPixels(pixels, 0, mw, 0, 0, mw, mh)

        val active = BooleanArray(mw * mh)
        var anyOn = false
        for (i in pixels.indices) {
            val on = (pixels[i] and 0xFF) > 134
            active[i] = on
            if (on) anyOn = true
        }
        if (!anyOn) return null

        val cellW = (2f * halfW) / mw.toFloat()
        val cellH = (2f * halfH) / mh.toFloat()
        val sign = if (onBackFace) -1f else 1f
        val z0 = sign * (halfD - 0.0003f)
        val z1 = sign * (halfD + extrudeHeight)
        // Refined subtle bevel inset on the top cap so every letter edge catches light without pinching thin strokes
        val bevelX = cellW * 0.12f
        val bevelY = cellH * 0.12f
        val wallTilt = 0.72f
        val wallZ = sign * 0.69f

        val out = ArrayList<Float>(32_768)

        fun isOn(x: Int, y: Int): Boolean {
            if (x !in 0 until mw || y !in 0 until mh) return false
            return active[y * mw + x]
        }

        fun worldXRange(xStart: Int, xEndExclusive: Int): Pair<Float, Float> {
            return if (!onBackFace) {
                Pair(-halfW + xStart * cellW, -halfW + xEndExclusive * cellW)
            } else {
                Pair(halfW - xEndExclusive * cellW, halfW - xStart * cellW)
            }
        }

        for (y in 0 until mh) {
            val yTop = halfH - y * cellH
            val yBot = yTop - cellH
            var x = 0
            while (x < mw) {
                if (!isOn(x, y)) {
                    x++
                    continue
                }
                val runStart = x
                while (x < mw && isOn(x, y)) x++
                val runEnd = x

                val (xLeft, xRight) = worldXRange(runStart, runEnd)
                val capL = if (xRight - xLeft > bevelX * 2.5f) xLeft + bevelX else xLeft
                val capR = if (xRight - xLeft > bevelX * 2.5f) xRight - bevelX else xRight

                if (!onBackFace) {
                    emitQuad(out, capL, yTop, z1, capL, yBot, z1, capR, yBot, z1, capR, yTop, z1, 0f, 0f, 1f)
                    emitQuad(out, xLeft, yTop, z0, xLeft, yBot, z0, capL, yBot, z1, capL, yTop, z1, -wallTilt, 0f, wallZ)
                    emitQuad(out, capR, yTop, z1, capR, yBot, z1, xRight, yBot, z0, xRight, yTop, z0, wallTilt, 0f, wallZ)
                } else {
                    emitQuad(out, capL, yTop, z1, capR, yTop, z1, capR, yBot, z1, capL, yBot, z1, 0f, 0f, -1f)
                    emitQuad(out, capL, yTop, z1, capL, yBot, z1, xLeft, yBot, z0, xLeft, yTop, z0, -wallTilt, 0f, wallZ)
                    emitQuad(out, xRight, yTop, z0, xRight, yBot, z0, capR, yBot, z1, capR, yTop, z1, wallTilt, 0f, wallZ)
                }

                // Merged exposed TOP bevel walls
                var tx = runStart
                while (tx < runEnd) {
                    if (isOn(tx, y - 1)) {
                        tx++
                        continue
                    }
                    val tStart = tx
                    while (tx < runEnd && !isOn(tx, y - 1)) tx++
                    val (tL, tR) = worldXRange(tStart, tx)
                    val tTopCap = yTop - bevelY * 0.35f
                    if (!onBackFace) {
                        emitQuad(out, tL, yTop, z0, tL, tTopCap, z1, tR, tTopCap, z1, tR, yTop, z0, 0f, wallTilt, wallZ)
                    } else {
                        emitQuad(out, tL, tTopCap, z1, tL, yTop, z0, tR, yTop, z0, tR, tTopCap, z1, 0f, wallTilt, wallZ)
                    }
                }

                // Merged exposed BOTTOM bevel walls
                var bx = runStart
                while (bx < runEnd) {
                    if (isOn(bx, y + 1)) {
                        bx++
                        continue
                    }
                    val bStart = bx
                    while (bx < runEnd && !isOn(bx, y + 1)) bx++
                    val (bL, bR) = worldXRange(bStart, bx)
                    val bBotCap = yBot + bevelY * 0.35f
                    if (!onBackFace) {
                        emitQuad(out, bL, bBotCap, z1, bL, yBot, z0, bR, yBot, z0, bR, bBotCap, z1, 0f, -wallTilt, wallZ)
                    } else {
                        emitQuad(out, bL, yBot, z0, bL, bBotCap, z1, bR, bBotCap, z1, bR, yBot, z0, 0f, -wallTilt, wallZ)
                    }
                }
            }
        }
        return if (out.isNotEmpty()) Mesh3D(out.toFloatArray(), out.size / 8) else null
    }

    // ======================== 3D SYMBOL & QR EXTRUSION ========================

    fun buildExtrudedSymbolMeshes(
        glyphData: String,
        centerX: Float,
        centerY: Float,
        worldSize: Float,
        halfD: Float = CARD_HALF_D,
        extrudeHeight: Float = 0.0052f
    ): Pair<Mesh3D?, Mesh3D?> {
        val glyph = CardSymbolExtractor.decodeGlyph(glyphData) ?: return Pair(null, null)
        return buildExtrudedSymbolMeshes(glyph, centerX, centerY, worldSize, halfD, extrudeHeight)
    }

    fun buildExtrudedSymbolMeshes(
        glyph: DecodedSymbolGlyph,
        centerX: Float,
        centerY: Float,
        worldSize: Float,
        halfD: Float = CARD_HALF_D,
        extrudeHeight: Float = 0.0052f
    ): Pair<Mesh3D?, Mesh3D?> {
        val n = glyph.size
        if (n <= 0) return Pair(null, null)

        val cell = worldSize / n.toFloat()
        val bevel = cell * 0.14f
        val startX = centerX - worldSize * 0.5f
        val startY = centerY + worldSize * 0.5f
        val z0 = halfD - 0.0003f
        val z1 = halfD + extrudeHeight

        val primaryOut = ArrayList<Float>()
        val accentOut = ArrayList<Float>()

        fun cellLevel(x: Int, y: Int): Int {
            if (x !in 0 until n || y !in 0 until n) return 0
            return glyph.pixels[y * n + x].toInt()
        }

        for (y in 0 until n) {
            val yTop = startY - y * cell
            val yBot = yTop - cell
            for (x in 0 until n) {
                val lvl = cellLevel(x, y)
                if (lvl <= 0) continue
                val target = if (lvl == 2) accentOut else primaryOut
                val xLeft = startX + x * cell
                val xRight = xLeft + cell

                val cL = if (cellLevel(x - 1, y) == 0) xLeft + bevel else xLeft
                val cR = if (cellLevel(x + 1, y) == 0) xRight - bevel else xRight
                val cT = if (cellLevel(x, y - 1) == 0) yTop - bevel else yTop
                val cB = if (cellLevel(x, y + 1) == 0) yBot + bevel else yBot

                emitQuad(target, cL, cT, z1, cL, cB, z1, cR, cB, z1, cR, cT, z1, 0f, 0f, 1f)
                if (cellLevel(x, y - 1) == 0) emitQuad(target, xLeft, yTop, z0, cL, cT, z1, cR, cT, z1, xRight, yTop, z0, 0f, 0.72f, 0.69f)
                if (cellLevel(x, y + 1) == 0) emitQuad(target, cL, cB, z1, xLeft, yBot, z0, xRight, yBot, z0, cR, cB, z1, 0f, -0.72f, 0.69f)
                if (cellLevel(x - 1, y) == 0) emitQuad(target, xLeft, yTop, z0, xLeft, yBot, z0, cL, cB, z1, cL, cT, z1, -0.72f, 0f, 0.69f)
                if (cellLevel(x + 1, y) == 0) emitQuad(target, cR, cT, z1, cR, cB, z1, xRight, yBot, z0, xRight, yTop, z0, 0.72f, 0f, 0.69f)
            }
        }

        val pMesh = if (primaryOut.isNotEmpty()) Mesh3D(primaryOut.toFloatArray(), primaryOut.size / 8) else null
        val aMesh = if (accentOut.isNotEmpty()) Mesh3D(accentOut.toFloatArray(), accentOut.size / 8) else null
        return Pair(pMesh, aMesh)
    }

    fun buildExtrudedQrMesh(
        qrContent: String,
        centerX: Float,
        centerY: Float,
        worldSize: Float,
        halfD: Float = CARD_HALF_D,
        onBackFace: Boolean = false,
        extrudeHeight: Float = 0.0040f,
        barcodeType: com.example.data.model.BarcodeType = com.example.data.model.BarcodeType.QR_CODE
    ): Mesh3D? {
        if (qrContent.isBlank()) return null
        val matrix = BarcodeEngine.encode2DCodeMatrix(qrContent, barcodeType) ?: return null
        val cols = matrix.size
        val rows = matrix.height
        if (cols <= 0 || rows <= 0) return null

        val maxDim = maxOf(cols, rows).toFloat()
        val cell = worldSize / maxDim
        val totalW = cols * cell
        val totalH = rows * cell
        val startX = centerX - totalW * 0.5f
        val startY = centerY + totalH * 0.5f
        val sign = if (onBackFace) -1f else 1f
        val z0 = sign * (halfD - 0.0003f)
        val z1 = sign * (halfD + extrudeHeight)
        val out = ArrayList<Float>(cols * rows * 24)

        fun isOn(x: Int, y: Int): Boolean {
            if (x !in 0 until cols || y !in 0 until rows) return false
            val mx = if (onBackFace) (cols - 1 - x) else x
            return matrix.get(mx, y)
        }

        for (y in 0 until rows) {
            val yTop = startY - y * cell
            val yBot = yTop - cell
            for (x in 0 until cols) {
                if (!isOn(x, y)) continue
                val xLeft = startX + x * cell
                val xRight = xLeft + cell

                if (!onBackFace) {
                    emitQuad(out, xLeft, yTop, z1, xLeft, yBot, z1, xRight, yBot, z1, xRight, yTop, z1, 0f, 0f, 1f)
                    if (!isOn(x, y - 1)) emitQuad(out, xLeft, yTop, z0, xLeft, yTop, z1, xRight, yTop, z1, xRight, yTop, z0, 0f, 0.85f, 0.52f)
                    if (!isOn(x, y + 1)) emitQuad(out, xLeft, yBot, z1, xLeft, yBot, z0, xRight, yBot, z0, xRight, yBot, z1, 0f, -0.85f, 0.52f)
                    if (!isOn(x - 1, y)) emitQuad(out, xLeft, yTop, z0, xLeft, yBot, z0, xLeft, yBot, z1, xLeft, yTop, z1, -0.85f, 0f, 0.52f)
                    if (!isOn(x + 1, y)) emitQuad(out, xRight, yTop, z1, xRight, yBot, z1, xRight, yBot, z0, xRight, yTop, z0, 0.85f, 0f, 0.52f)
                } else {
                    emitQuad(out, xLeft, yTop, z1, xRight, yTop, z1, xRight, yBot, z1, xLeft, yBot, z1, 0f, 0f, -1f)
                    if (!isOn(x, y - 1)) emitQuad(out, xLeft, yTop, z1, xLeft, yTop, z0, xRight, yTop, z0, xRight, yTop, z1, 0f, 0.85f, -0.52f)
                    if (!isOn(x, y + 1)) emitQuad(out, xLeft, yBot, z0, xLeft, yBot, z1, xRight, yBot, z1, xRight, yBot, z0, 0f, -0.85f, -0.52f)
                    if (!isOn(x - 1, y)) emitQuad(out, xLeft, yTop, z1, xLeft, yBot, z1, xLeft, yBot, z0, xLeft, yTop, z0, -0.85f, 0f, -0.52f)
                    if (!isOn(x + 1, y)) emitQuad(out, xRight, yTop, z0, xRight, yBot, z0, xRight, yBot, z1, xRight, yTop, z1, 0.85f, 0f, -0.52f)
                }
            }
        }
        return if (out.isNotEmpty()) Mesh3D(out.toFloatArray(), out.size / 8) else null
    }

    // ======================== REFINED SUBTLE 3D HARDWARE DETAILS ========================

    /**
     * Subtle precision micro-grooved edge grip ticks on Cards (barely 0.0020f proud — refined, not chunky!).
     */
    private fun buildCardPrecisionEdgeAccent(hw: Float, hh: Float, hd: Float, idx: Int): Mesh3D? {
        if (idx == 6 || idx == 7) return null // Hex & Aero Capsule have clean sleek rims
        val out = ArrayList<Float>()
        val ribCount = 14
        val span = hw * 0.72f
        val startX = -span * 0.5f
        val step = span / (ribCount - 1)
        val ribHalfW = 0.0055f
        val y0 = -hh + 0.0005f
        val y1 = -hh - 0.0020f // Ultra-subtle tactile ridge
        val zFront = hd * 0.44f
        val zBack = -hd * 0.44f
        for (i in 0 until ribCount) {
            val cx = startX + i * step
            emitBox(out, cx - ribHalfW, cx + ribHalfW, y1, y0, zBack, zFront)
        }
        return Mesh3D(out.toFloatArray(), out.size / 8)
    }

    /**
     * Sleek low-profile metallic lanyard bridge integrated cleanly on the top of Vertical Badge cards.
     */
    private fun buildTopLanyardCollar(hh: Float, hd: Float): Mesh3D {
        val out = ArrayList<Float>()
        val halfSlotW = 0.105f
        val barH = 0.018f
        val yBase = hh - 0.008f
        val yTop = hh + 0.030f
        val zB = -hd * 0.54f
        val zF = hd * 0.54f
        emitBox(out, -halfSlotW, -halfSlotW + 0.022f, yBase, yTop, zB, zF)
        emitBox(out, halfSlotW - 0.022f, halfSlotW, yBase, yTop, zB, zF)
        emitBox(out, -halfSlotW, halfSlotW, yTop - barH, yTop, zB, zF)
        return Mesh3D(out.toFloatArray(), out.size / 8)
    }

    /**
     * Precision subtle SMD contact leads + recessed heat-spreader frame for Key Chips.
     * Pins protrude only 0.014f (subtle and realistic like a real QFN/QFP microchip, NOT huge spikes!).
     */
    private fun buildChipPrecisionHardware(idx: Int, hw: Float, hh: Float, hd: Float): Mesh3D {
        val out = ArrayList<Float>()
        val zF = hd * 0.24f
        val zB = -hd * 0.24f
        val pinLen = 0.014f // Subtle, refined SMD pin protrusion!
        val pinHalfW = 0.0095f
        val countPerSide = if (idx == 3) 10 else 8

        val xSpan = hw * 1.18f
        val xStart = -xSpan * 0.5f
        val xStep = xSpan / (countPerSide - 1)
        if (idx != 5 && idx != 4) {
            for (i in 0 until countPerSide) {
                val cx = xStart + i * xStep
                emitBox(out, cx - pinHalfW, cx + pinHalfW, hh - 0.005f, hh + pinLen, zB, zF)
                emitBox(out, cx - pinHalfW, cx + pinHalfW, -hh - pinLen, -hh + 0.005f, zB, zF)
            }
        }
        if (idx != 3 && idx != 9 && idx != 5 && idx != 4) {
            val ySpan = hh * 1.06f
            val yCount = 7
            val yStart = -ySpan * 0.5f
            val yStep = ySpan / (yCount - 1)
            for (i in 0 until yCount) {
                val cy = yStart + i * yStep
                emitBox(out, -hw - pinLen, -hw + 0.005f, cy - pinHalfW, cy + pinHalfW, zB, zF)
                emitBox(out, hw - 0.005f, hw + pinLen, cy - pinHalfW, cy + pinHalfW, zB, zF)
            }
        }

        // Subtle beveled metallic die bezel frame on front of Chip (0.0032f proud)
        val frameW = hw * 0.80f
        val frameH = hh * 0.80f
        val t = 0.010f
        val z0 = hd - 0.0005f
        val z1 = hd + 0.0030f
        emitBox(out, -frameW, frameW, frameH - t, frameH, z0, z1)
        emitBox(out, -frameW, frameW, -frameH, -frameH + t, z0, z1)
        emitBox(out, -frameW, -frameW + t, -frameH + t, frameH - t, z0, z1)
        emitBox(out, frameW - t, frameW, -frameH + t, frameH - t, z0, z1)

        return Mesh3D(out.toFloatArray(), out.size / 8)
    }

    /**
     * High-poly smooth rounded torus-style keyring eyelet seamlessly integrated at the top of Key Tags.
     * Compact and subtle (64 ring segments x 12 tube cross-section segments = silky metallic loop!).
     */
    private fun buildTagSmoothEyeletRing(hh: Float, hd: Float): Mesh3D {
        val out = ArrayList<Float>()
        val majorSegs = 48
        val minorSegs = 12
        val majorR = 0.052f
        val minorR = minOf(0.014f, hd * 0.34f)
        val centerY = hh + 0.022f

        for (i in 0 until majorSegs) {
            val u0 = (2.0 * PI * i) / majorSegs
            val u1 = (2.0 * PI * (i + 1)) / majorSegs
            val cu0 = cos(u0).toFloat(); val su0 = sin(u0).toFloat()
            val cu1 = cos(u1).toFloat(); val su1 = sin(u1).toFloat()

            for (j in 0 until minorSegs) {
                val v0 = (2.0 * PI * j) / minorSegs
                val v1 = (2.0 * PI * (j + 1)) / minorSegs
                val cv0 = cos(v0).toFloat(); val sv0 = sin(v0).toFloat()
                val cv1 = cos(v1).toFloat(); val sv1 = sin(v1).toFloat()

                fun torusPt(cu: Float, su: Float, cv: Float, sv: Float): FloatArray {
                    val r = majorR + minorR * cv
                    val px = r * cu
                    val py = centerY + r * su
                    val pz = minorR * sv
                    val nx = cv * cu
                    val ny = cv * su
                    val nz = sv
                    return floatArrayOf(px, py, pz, nx, ny, nz)
                }

                val p00 = torusPt(cu0, su0, cv0, sv0)
                val p10 = torusPt(cu1, su1, cv0, sv0)
                val p11 = torusPt(cu1, su1, cv1, sv1)
                val p01 = torusPt(cu0, su0, cv1, sv1)

                pushVert(out, p00[0], p00[1], p00[2], p00[3], p00[4], p00[5], 0f, 0f)
                pushVert(out, p10[0], p10[1], p10[2], p10[3], p10[4], p10[5], 1f, 0f)
                pushVert(out, p11[0], p11[1], p11[2], p11[3], p11[4], p11[5], 1f, 1f)

                pushVert(out, p00[0], p00[1], p00[2], p00[3], p00[4], p00[5], 0f, 0f)
                pushVert(out, p11[0], p11[1], p11[2], p11[3], p11[4], p11[5], 1f, 1f)
                pushVert(out, p01[0], p01[1], p01[2], p01[3], p01[4], p01[5], 0f, 1f)
            }
        }
        return Mesh3D(out.toFloatArray(), out.size / 8)
    }

    /**
     * High-poly refined numismatic coin rim collar + ultra-subtle precision milled edge reeding.
     * Reeds protrude only 0.0024f across 96 fine grooves — authentic coin shimmer, zero bulky bumps!
     */
    private fun buildCoinPrecisionHardware(idx: Int, hw: Float, hh: Float, hd: Float): Mesh3D? {
        val out = ArrayList<Float>()
        val isRound = (idx == 0 || idx == 1 || idx == 9)

        // Subtle sovereign raised bezel rim on BOTH front (+Z) & back (-Z) faces of round coins
        if (isRound) {
            val segs = 96
            val rOuter = hw * 0.945f
            val rInner = hw * 0.895f
            val rimH = if (idx == 9) 0.0062f else 0.0036f
            val zF0 = hd - 0.0005f; val zF1 = hd + rimH
            val zB0 = -hd + 0.0005f; val zB1 = -hd - rimH
            for (i in 0 until segs) {
                val a0 = (2.0 * PI * i) / segs
                val a1 = (2.0 * PI * (i + 1)) / segs
                val c0 = cos(a0).toFloat(); val s0 = sin(a0).toFloat()
                val c1 = cos(a1).toFloat(); val s1 = sin(a1).toFloat()
                val ox0 = rOuter * c0; val oy0 = rOuter * s0
                val ox1 = rOuter * c1; val oy1 = rOuter * s1
                val ix0 = rInner * c0; val iy0 = rInner * s0
                val ix1 = rInner * c1; val iy1 = rInner * s1
                // Front raised coin rim
                emitQuad(out, ix0, iy0, zF1, ox0, oy0, zF1, ox1, oy1, zF1, ix1, iy1, zF1, 0f, 0f, 1f)
                emitQuad(out, ox0, oy0, zF1, ox0, oy0, zF0, ox1, oy1, zF0, ox1, oy1, zF1, c0, s0, 0.35f)
                emitQuad(out, ix0, iy0, zF0, ix0, iy0, zF1, ix1, iy1, zF1, ix1, iy1, zF0, -c0, -s0, 0.35f)
                // Back raised coin rim
                emitQuad(out, ix0, iy0, zB1, ix1, iy1, zB1, ox1, oy1, zB1, ox0, oy0, zB1, 0f, 0f, -1f)
                emitQuad(out, ox0, oy0, zB0, ox0, oy0, zB1, ox1, oy1, zB1, ox1, oy1, zB0, c0, s0, -0.35f)
                emitQuad(out, ix0, iy0, zB1, ix0, iy0, zB0, ix1, iy1, zB0, ix1, iy1, zB1, -c0, -s0, -0.35f)
            }

            // Ultra-fine subtle precision milled edge reeding (96 delicate flutes, 0.0024f proud!)
            val reeds = 96
            val zF = hd * 0.62f
            val zB = -hd * 0.62f
            val rIn = hw * 0.996f
            val rOut = hw + 0.0024f
            val halfAngle = (PI / reeds) * 0.34
            for (i in 0 until reeds) {
                val a = (2.0 * PI * i) / reeds
                val aL = a - halfAngle
                val aR = a + halfAngle
                val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
                val x0 = rIn * cos(aL).toFloat(); val y0 = hh * (rIn / hw) * sin(aL).toFloat()
                val x1 = rOut * cos(aL).toFloat(); val y1 = hh * (rOut / hw) * sin(aL).toFloat()
                val x2 = rOut * cos(aR).toFloat(); val y2 = hh * (rOut / hw) * sin(aR).toFloat()
                val x3 = rIn * cos(aR).toFloat(); val y3 = hh * (rIn / hw) * sin(aR).toFloat()
                emitQuad(out, x1, y1, zF, x1, y1, zB, x2, y2, zB, x2, y2, zF, ca, sa, 0f)
                emitQuad(out, x0, y0, zF, x1, y1, zF, x2, y2, zF, x3, y3, zF, 0f, 0f, 1f)
                emitQuad(out, x0, y0, zB, x3, y3, zB, x2, y2, zB, x1, y1, zB, 0f, 0f, -1f)
            }
            return Mesh3D(out.toFloatArray(), out.size / 8)
        }
        return null
    }

    // ======================== HIGH-POLY MESH PRIMITIVES ========================

    private data class Point2D(val x: Float, val y: Float, val nx: Float, val ny: Float)

    /**
     * Subdivided 2-ring concentric cap mesh for ultra-smooth vertex interpolation and crisp UV mapping.
     */
    private fun buildHighPolyCapMesh(
        ring: List<Point2D>,
        z: Float,
        halfW: Float,
        halfH: Float,
        isFront: Boolean
    ): Mesh3D {
        val n = ring.size
        val midRing = ring.map { p -> Point2D(p.x * 0.52f, p.y * 0.52f, p.nx, p.ny) }
        val out = ArrayList<Float>(n * 9 * 8)
        val nz = if (isFront) 1f else -1f

        fun uFor(x: Float): Float {
            val raw = (x + halfW) / (2f * halfW)
            return if (isFront) raw else (1f - raw)
        }

        fun vFor(y: Float): Float = (halfH - y) / (2f * halfH)

        for (i in 0 until n) {
            val next = (i + 1) % n
            val m0 = midRing[i]; val m1 = midRing[next]
            val o0 = ring[i]; val o1 = ring[next]

            if (isFront) {
                // Inner fan
                pushVert(out, 0f, 0f, z, 0f, 0f, nz, 0.5f, 0.5f)
                pushVert(out, m0.x, m0.y, z, 0f, 0f, nz, uFor(m0.x), vFor(m0.y))
                pushVert(out, m1.x, m1.y, z, 0f, 0f, nz, uFor(m1.x), vFor(m1.y))
                // Outer quad ring
                pushVert(out, m0.x, m0.y, z, 0f, 0f, nz, uFor(m0.x), vFor(m0.y))
                pushVert(out, o0.x, o0.y, z, 0f, 0f, nz, uFor(o0.x), vFor(o0.y))
                pushVert(out, o1.x, o1.y, z, 0f, 0f, nz, uFor(o1.x), vFor(o1.y))

                pushVert(out, m0.x, m0.y, z, 0f, 0f, nz, uFor(m0.x), vFor(m0.y))
                pushVert(out, o1.x, o1.y, z, 0f, 0f, nz, uFor(o1.x), vFor(o1.y))
                pushVert(out, m1.x, m1.y, z, 0f, 0f, nz, uFor(m1.x), vFor(m1.y))
            } else {
                // Inner fan
                pushVert(out, 0f, 0f, z, 0f, 0f, nz, 0.5f, 0.5f)
                pushVert(out, m1.x, m1.y, z, 0f, 0f, nz, uFor(m1.x), vFor(m1.y))
                pushVert(out, m0.x, m0.y, z, 0f, 0f, nz, uFor(m0.x), vFor(m0.y))
                // Outer quad ring
                pushVert(out, m0.x, m0.y, z, 0f, 0f, nz, uFor(m0.x), vFor(m0.y))
                pushVert(out, o1.x, o1.y, z, 0f, 0f, nz, uFor(o1.x), vFor(o1.y))
                pushVert(out, o0.x, o0.y, z, 0f, 0f, nz, uFor(o0.x), vFor(o0.y))

                pushVert(out, m0.x, m0.y, z, 0f, 0f, nz, uFor(m0.x), vFor(m0.y))
                pushVert(out, m1.x, m1.y, z, 0f, 0f, nz, uFor(m1.x), vFor(m1.y))
                pushVert(out, o1.x, o1.y, z, 0f, 0f, nz, uFor(o1.x), vFor(o1.y))
            }
        }
        return Mesh3D(out.toFloatArray(), out.size / 8)
    }

    /**
     * Builds a smooth multi-ring curved quarter-round bullnose bevel with exact analytical vertex normals!
     */
    private fun buildMultiRingCurvedBevel(
        rings: List<Pair<List<Point2D>, Float>>,
        isFront: Boolean
    ): Mesh3D {
        val segCount = rings.size - 1
        val n = rings.first().first.size
        val out = ArrayList<Float>(segCount * n * 6 * 8)

        for (s in 0 until segCount) {
            val (ringA, zA) = rings[s]
            val (ringB, zB) = rings[s + 1]

            // Analytical curved normal elevation angle along the quarter-round arc
            val tA = if (isFront) s.toDouble() / segCount else (segCount - s).toDouble() / segCount
            val tB = if (isFront) (s + 1).toDouble() / segCount else (segCount - (s + 1)).toDouble() / segCount
            val angA = (PI * 0.5) * tA
            val angB = (PI * 0.5) * tB
            val radA = sin(angA).toFloat()
            val nzA = (if (isFront) 1f else -1f) * cos(angA).toFloat()
            val radB = sin(angB).toFloat()
            val nzB = (if (isFront) 1f else -1f) * cos(angB).toFloat()

            for (i in 0 until n) {
                val next = (i + 1) % n
                val a0 = ringA[i]; val a1 = ringA[next]
                val b0 = ringB[i]; val b1 = ringB[next]
                val u0 = i.toFloat() / n
                val u1 = (i + 1).toFloat() / n

                pushVert(out, a0.x, a0.y, zA, a0.nx * radA, a0.ny * radA, nzA, u0, s.toFloat() / segCount)
                pushVert(out, b0.x, b0.y, zB, b0.nx * radB, b0.ny * radB, nzB, u0, (s + 1).toFloat() / segCount)
                pushVert(out, b1.x, b1.y, zB, b1.nx * radB, b1.ny * radB, nzB, u1, (s + 1).toFloat() / segCount)

                pushVert(out, a0.x, a0.y, zA, a0.nx * radA, a0.ny * radA, nzA, u0, s.toFloat() / segCount)
                pushVert(out, b1.x, b1.y, zB, b1.nx * radB, b1.ny * radB, nzB, u1, (s + 1).toFloat() / segCount)
                pushVert(out, a1.x, a1.y, zA, a1.nx * radA, a1.ny * radA, nzA, u1, s.toFloat() / segCount)
            }
        }
        return Mesh3D(out.toFloatArray(), out.size / 8)
    }

    private fun buildRingStripMesh(
        ringA: List<Point2D>,
        zA: Float,
        ringB: List<Point2D>,
        zB: Float
    ): Mesh3D {
        val n = ringA.size
        val out = ArrayList<Float>(n * 6 * 8)
        val dz = zB - zA
        for (i in 0 until n) {
            val next = (i + 1) % n
            val a0 = ringA[i]
            val a1 = ringA[next]
            val b0 = ringB[i]
            val b1 = ringB[next]

            val n0 = computeWallNormal(a0, b0, dz)
            val n1 = computeWallNormal(a1, b1, dz)
            val u0 = i.toFloat() / n
            val u1 = (i + 1).toFloat() / n

            pushVert(out, a0.x, a0.y, zA, n0[0], n0[1], n0[2], u0, 0f)
            pushVert(out, b0.x, b0.y, zB, n0[0], n0[1], n0[2], u0, 1f)
            pushVert(out, b1.x, b1.y, zB, n1[0], n1[1], n1[2], u1, 1f)

            pushVert(out, a0.x, a0.y, zA, n0[0], n0[1], n0[2], u0, 0f)
            pushVert(out, b1.x, b1.y, zB, n1[0], n1[1], n1[2], u1, 1f)
            pushVert(out, a1.x, a1.y, zA, n1[0], n1[1], n1[2], u1, 0f)
        }
        return Mesh3D(out.toFloatArray(), out.size / 8)
    }

    private fun computeWallNormal(a: Point2D, b: Point2D, dz: Float): FloatArray {
        val dr = (b.x - a.x) * a.nx + (b.y - a.y) * a.ny
        val radLen = abs(dz)
        val zComp = dr
        val len = sqrt(radLen * radLen + zComp * zComp).coerceAtLeast(0.0001f)
        val radialScale = radLen / len
        val nz = zComp / len
        return floatArrayOf(a.nx * radialScale, a.ny * radialScale, nz)
    }

    private fun emitBox(
        out: MutableList<Float>,
        x0: Float, x1: Float,
        y0: Float, y1: Float,
        z0: Float, z1: Float
    ) {
        emitQuad(out, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1, 0f, 0f, 1f)
        emitQuad(out, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0, 0f, 0f, -1f)
        emitQuad(out, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, 0f, 1f, 0f)
        emitQuad(out, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, 0f, -1f, 0f)
        emitQuad(out, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1, -1f, 0f, 0f)
        emitQuad(out, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0, 1f, 0f, 0f)
    }

    private fun emitQuad(
        out: MutableList<Float>,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        nx: Float, ny: Float, nz: Float
    ) {
        pushVert(out, x0, y0, z0, nx, ny, nz, 0f, 0f)
        pushVert(out, x1, y1, z1, nx, ny, nz, 0f, 1f)
        pushVert(out, x2, y2, z2, nx, ny, nz, 1f, 1f)

        pushVert(out, x0, y0, z0, nx, ny, nz, 0f, 0f)
        pushVert(out, x2, y2, z2, nx, ny, nz, 1f, 1f)
        pushVert(out, x3, y3, z3, nx, ny, nz, 1f, 0f)
    }

    private fun pushVert(
        out: MutableList<Float>,
        px: Float, py: Float, pz: Float,
        nx: Float, ny: Float, nz: Float,
        u: Float, v: Float
    ) {
        out.add(px); out.add(py); out.add(pz)
        out.add(nx); out.add(ny); out.add(nz)
        out.add(u); out.add(v)
    }
}
