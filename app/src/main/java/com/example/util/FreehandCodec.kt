package com.example.util

import com.example.data.model.PresetSymbol
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * A single normalized freehand drawing stroke on a card/chip/tag/coin face.
 * Coordinates are normalized in [0f..1f] across the face width & height.
 */
data class FreehandStroke(
    val points: List<Pair<Float, Float>>,
    val strokeWidthNorm: Float = 0.016f,
    val useAccentColor: Boolean = false
)

/**
 * Compact lossless serializer for freehand strokes stored inside WalletPass encrypted JSON.
 * Format: strokes separated by ';', header "w,c|" + "x,y:x,y:..." (3 decimal precision).
 */
object FreehandCodec {

    fun encode(strokes: List<FreehandStroke>): String {
        if (strokes.isEmpty()) return ""
        return strokes.mapNotNull { stroke ->
            if (stroke.points.size < 2) return@mapNotNull null
            val wInt = (stroke.strokeWidthNorm * 1000f).toInt().coerceIn(4, 60)
            val cInt = if (stroke.useAccentColor) 1 else 0
            val pts = stroke.points.joinToString(":") { (x, y) ->
                val xi = (x.coerceIn(0f, 1f) * 1000f).toInt()
                val yi = (y.coerceIn(0f, 1f) * 1000f).toInt()
                "$xi,$yi"
            }
            "$wInt,$cInt|$pts"
        }.joinToString(";")
    }

    fun decode(encoded: String): List<FreehandStroke> {
        if (encoded.isBlank()) return emptyList()
        return encoded.split(";").mapNotNull { chunk ->
            val sep = chunk.indexOf('|')
            if (sep <= 0) return@mapNotNull null
            val meta = chunk.substring(0, sep).split(",")
            val wNorm = (meta.getOrNull(0)?.toIntOrNull() ?: 16) / 1000f
            val useAccent = (meta.getOrNull(1)?.toIntOrNull() ?: 0) == 1
            val pts = chunk.substring(sep + 1).split(":").mapNotNull { p ->
                val xy = p.split(",")
                val xi = xy.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
                val yi = xy.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
                Pair(xi / 1000f, yi / 1000f)
            }
            if (pts.size >= 2) FreehandStroke(pts, wNorm, useAccent) else null
        }
    }
}

/**
 * Generates crisp 28x28 dual-layer procedural 3D emblem glyphs for all 24 PresetSymbols.
 * Returned DecodedSymbolGlyph plugs directly into Card3DMeshAssets.buildExtrudedSymbolMeshes
 * so every preset symbol physically extrudes in 3D off the card/chip/tag/coin face!
 */
object PresetSymbolGlyphs {

    private const val N = 28

    fun generate(symbolId: String): DecodedSymbolGlyph? {
        val sym = PresetSymbol.entries.firstOrNull { it.id == symbolId } ?: return null
        if (sym == PresetSymbol.NONE) return null

        val grid = ByteArray(N * N)

        fun set(x: Int, y: Int, v: Int = 1) {
            if (x in 0 until N && y in 0 until N) grid[y * N + x] = v.toByte()
        }

        fun disk(cx: Float, cy: Float, r: Float, v: Int = 1) {
            for (y in 0 until N) for (x in 0 until N) {
                if (hypot((x - cx).toDouble(), (y - cy).toDouble()) <= r) set(x, y, v)
            }
        }

        fun ring(cx: Float, cy: Float, rOuter: Float, rInner: Float, v: Int = 1) {
            for (y in 0 until N) for (x in 0 until N) {
                val d = hypot((x - cx).toDouble(), (y - cy).toDouble())
                if (d in rInner.toDouble()..rOuter.toDouble()) set(x, y, v)
            }
        }

        fun rect(x0: Int, y0: Int, x1: Int, y1: Int, v: Int = 1) {
            for (y in y0..y1) for (x in x0..x1) set(x, y, v)
        }

        fun line(x0: Float, y0: Float, x1: Float, y1: Float, thick: Float = 1.6f, v: Int = 1) {
            val steps = (hypot((x1 - x0).toDouble(), (y1 - y0).toDouble()) * 2.0).toInt().coerceAtLeast(1)
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                disk(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, thick, v)
            }
        }

        val c = 13.5f
        when (sym) {
            PresetSymbol.CROWN -> {
                rect(4, 19, 23, 22, 1)
                line(5f, 19f, 4f, 8f, 1.5f, 1)
                line(4f, 8f, 10f, 15f, 1.5f, 1)
                line(10f, 15f, 13.5f, 6f, 1.5f, 1)
                line(13.5f, 6f, 17f, 15f, 1.5f, 1)
                line(17f, 15f, 23f, 8f, 1.5f, 1)
                line(23f, 8f, 22f, 19f, 1.5f, 1)
                disk(13.5f, 5.5f, 2.0f, 2); disk(4f, 7.5f, 1.8f, 2); disk(23f, 7.5f, 1.8f, 2)
            }
            PresetSymbol.SHIELD -> {
                for (y in 3..24) {
                    val t = (y - 3f) / 21f
                    val halfW = if (t < 0.55f) 9.5f else 9.5f * (1f - (t - 0.55f) / 0.45f)
                    for (x in 0 until N) {
                        val dx = abs(x - c)
                        if (dx <= halfW) set(x, y, if (dx > halfW - 2.3f || y <= 5) 1 else 0)
                    }
                }
                line(13.5f, 7f, 13.5f, 21f, 1.3f, 2)
                line(8f, 13f, 19f, 13f, 1.3f, 2)
            }
            PresetSymbol.BOLT -> {
                line(16f, 3f, 8f, 14f, 2.1f, 1)
                line(8f, 14f, 16f, 14f, 2.0f, 2)
                line(19f, 14f, 11f, 25f, 2.1f, 1)
            }
            PresetSymbol.STAR -> {
                for (i in 0 until 5) {
                    val a1 = -Math.PI / 2.0 + i * 2.0 * Math.PI / 5.0
                    val a2 = a1 + Math.PI / 5.0
                    val a3 = a1 + 2.0 * Math.PI / 5.0
                    line(c + 10.5f * cos(a1).toFloat(), c + 10.5f * sin(a1).toFloat(), c + 4.4f * cos(a2).toFloat(), c + 4.4f * sin(a2).toFloat(), 1.5f, 1)
                    line(c + 4.4f * cos(a2).toFloat(), c + 4.4f * sin(a2).toFloat(), c + 10.5f * cos(a3).toFloat(), c + 10.5f * sin(a3).toFloat(), 1.5f, 1)
                }
                disk(c, c, 3.0f, 2)
            }
            PresetSymbol.DIAMOND -> {
                line(c, 3f, 24f, c, 1.7f, 1)
                line(24f, c, c, 24f, 1.7f, 1)
                line(c, 24f, 3f, c, 1.7f, 1)
                line(3f, c, c, 3f, 1.7f, 1)
                line(c, 7f, 20f, c, 1.3f, 2)
                line(20f, c, c, 20f, 1.3f, 2)
                line(c, 20f, 7f, c, 1.3f, 2)
                line(7f, c, c, 7f, 1.3f, 2)
            }
            PresetSymbol.HEX_CORE -> {
                for (i in 0 until 6) {
                    val a0 = i * Math.PI / 3.0
                    val a1 = (i + 1) * Math.PI / 3.0
                    line(c + 10.5f * cos(a0).toFloat(), c + 10.5f * sin(a0).toFloat(), c + 10.5f * cos(a1).toFloat(), c + 10.5f * sin(a1).toFloat(), 1.6f, 1)
                }
                disk(c, c, 4.2f, 2)
            }
            PresetSymbol.KEY_BIT -> {
                ring(9.5f, 13.5f, 6.2f, 3.3f, 1)
                line(15f, 13.5f, 24.5f, 13.5f, 1.6f, 1)
                line(20f, 13.5f, 20f, 18.5f, 1.4f, 2)
                line(24f, 13.5f, 24f, 19.5f, 1.4f, 2)
            }
            PresetSymbol.EYE -> {
                for (x in 3..24) {
                    val t = (x - c) / 10.5f
                    val dy = (1f - t * t).coerceAtLeast(0f) * 7.2f
                    disk(x.toFloat(), c - dy, 1.3f, 1)
                    disk(x.toFloat(), c + dy, 1.3f, 1)
                }
                ring(c, c, 4.4f, 2.2f, 2)
                disk(c, c, 1.8f, 1)
            }
            PresetSymbol.INFINITY -> {
                ring(8.5f, c, 5.4f, 3.0f, 1)
                ring(18.5f, c, 5.4f, 3.0f, 1)
                disk(c, c, 2.2f, 2)
            }
            PresetSymbol.COMPASS -> {
                ring(c, c, 10.5f, 8.2f, 1)
                line(c, 3f, c, 24f, 1.3f, 1)
                line(3f, c, 24f, c, 1.3f, 1)
                line(c, 5f, 16f, c, 1.4f, 2)
                line(c, 5f, 11f, c, 1.4f, 2)
            }
            PresetSymbol.FLAME -> {
                line(c, 3f, 20f, 16f, 1.9f, 1)
                line(c, 3f, 7f, 16f, 1.9f, 1)
                ring(c, 17f, 7.2f, 4.2f, 1)
                disk(c, 18f, 3.2f, 2)
            }
            PresetSymbol.ATOM -> {
                disk(c, c, 2.8f, 2)
                for (i in 0 until 3) {
                    val rot = i * Math.PI / 3.0
                    for (deg in 0 until 360 step 10) {
                        val rad = Math.toRadians(deg.toDouble())
                        val ex = 10.2 * cos(rad)
                        val ey = 4.2 * sin(rad)
                        val rx = c + (ex * cos(rot) - ey * sin(rot)).toFloat()
                        val ry = c + (ex * sin(rot) + ey * cos(rot)).toFloat()
                        disk(rx, ry, 1.05f, 1)
                    }
                }
            }
            PresetSymbol.TARGET -> {
                ring(c, c, 10.2f, 8.0f, 1)
                ring(c, c, 5.6f, 3.8f, 1)
                disk(c, c, 2.0f, 2)
                line(c, 2f, c, 7f, 1.2f, 2)
                line(c, 20f, c, 25f, 1.2f, 2)
                line(2f, c, 7f, c, 1.2f, 2)
                line(20f, c, 25f, c, 1.2f, 2)
            }
            PresetSymbol.PYRAMID -> {
                line(c, 4f, 3f, 23f, 1.7f, 1)
                line(c, 4f, 24f, 23f, 1.7f, 1)
                line(3f, 23f, 24f, 23f, 1.7f, 1)
                line(7.5f, 15f, 19.5f, 15f, 1.4f, 2)
                disk(c, 10.5f, 2.1f, 2)
            }
            PresetSymbol.GLOBE -> {
                ring(c, c, 10.4f, 8.4f, 1)
                line(3.5f, c, 23.5f, c, 1.2f, 1)
                line(c, 3.5f, c, 23.5f, 1.2f, 1)
                for (deg in 0 until 360 step 10) {
                    val rad = Math.toRadians(deg.toDouble())
                    disk(c + 5.0f * cos(rad).toFloat(), c + 9.4f * sin(rad).toFloat(), 1.0f, 2)
                }
            }
            PresetSymbol.CHIP_SIGIL -> {
                rect(8, 8, 19, 19, 1)
                rect(11, 11, 16, 16, 2)
                for (p in listOf(10, 14, 18)) {
                    line(p.toFloat(), 4f, p.toFloat(), 8f, 1.1f, 1)
                    line(p.toFloat(), 19f, p.toFloat(), 23f, 1.1f, 1)
                    line(4f, p.toFloat(), 8f, p.toFloat(), 1.1f, 1)
                    line(19f, p.toFloat(), 23f, p.toFloat(), 1.1f, 1)
                }
            }
            PresetSymbol.LOCK_SIGIL -> {
                rect(6, 13, 21, 23, 1)
                ring(c, 12f, 6.2f, 3.8f, 1)
                rect(6, 13, 21, 15, 1)
                disk(c, 18f, 2.2f, 2)
            }
            PresetSymbol.WAVE_CREST -> {
                for (x in 3..24) {
                    val y1 = 10f + 3.2f * sin((x - 3) * 0.45).toFloat()
                    val y2 = 17f + 3.2f * sin((x - 3) * 0.45 + 0.8).toFloat()
                    disk(x.toFloat(), y1, 1.4f, 1)
                    disk(x.toFloat(), y2, 1.4f, 2)
                }
            }
            PresetSymbol.WING -> {
                line(4f, 18f, 23f, 6f, 1.8f, 1)
                line(6f, 21f, 22f, 12f, 1.6f, 1)
                line(10f, 23f, 21f, 18f, 1.5f, 2)
            }
            PresetSymbol.CRESCENT -> {
                disk(12.5f, c, 9.2f, 1)
                disk(16.8f, c - 1.2f, 7.6f, 0)
                disk(20.5f, 9.5f, 2.0f, 2)
            }
            PresetSymbol.ANCHOR -> {
                ring(c, 6.5f, 3.2f, 1.4f, 2)
                line(c, 9f, c, 22f, 1.6f, 1)
                line(8f, 12.5f, 19f, 12.5f, 1.4f, 1)
                for (deg in 20..160 step 8) {
                    val rad = Math.toRadians(deg.toDouble())
                    disk(c + 8.0f * cos(rad).toFloat(), 15.5f + 7.2f * sin(rad).toFloat(), 1.4f, 1)
                }
            }
            PresetSymbol.HELIX -> {
                for (y in 4..23) {
                    val phase = (y - 4) * 0.42
                    val x1 = c + 6.5f * sin(phase).toFloat()
                    val x2 = c - 6.5f * sin(phase).toFloat()
                    disk(x1, y.toFloat(), 1.4f, 1)
                    disk(x2, y.toFloat(), 1.4f, 2)
                    if (y % 4 == 0) line(x1, y.toFloat(), x2, y.toFloat(), 0.9f, 1)
                }
            }
            PresetSymbol.LOTUS -> {
                line(c, 5f, c, 21f, 2.0f, 2)
                line(c, 21f, 6f, 11f, 1.8f, 1)
                line(c, 21f, 21f, 11f, 1.8f, 1)
                line(c, 21f, 4f, 18f, 1.6f, 1)
                line(c, 21f, 23f, 18f, 1.6f, 1)
            }
            PresetSymbol.TERMINAL -> {
                line(5f, 8f, 12f, 14f, 1.8f, 1)
                line(12f, 14f, 5f, 20f, 1.8f, 1)
                line(14f, 20f, 23f, 20f, 1.8f, 2)
            }
            PresetSymbol.NONE -> return null
        }

        return DecodedSymbolGlyph(size = N, pixels = grid)
    }
}
