package com.example.util

import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.model.HoloSkinStyle
import kotlin.math.abs

data class ExtractedHoloSkin(
    val primaryHex: Long,
    val secondaryHex: Long,
    val accentHex: Long,
    val suggestedStyle: HoloSkinStyle,
    val paletteSummary: String
)

/**
 * Privacy-first on-device visual palette extractor for Holo-Skin Studio.
 * Downsamples the source photo to a tiny 24x24 color histogram so no raw image,
 * text, or sensitive digits are ever read, kept, or persisted—outputting only
 * stylized cyberpunk card color tokens.
 */
object HoloSkinExtractor {

    fun extractSkinFromBitmap(bitmap: Bitmap): ExtractedHoloSkin {
        val sample = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
        val hsv = FloatArray(3)

        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var count = 0

        var bestAccentColor = Color.rgb(0, 240, 255)
        var bestAccentScore = -1f

        var secondaryColor = Color.rgb(20, 40, 62)
        var bestSecondaryScore = -1f

        for (y in 0 until sample.height) {
            for (x in 0 until sample.width) {
                val pixel = sample.getPixel(x, y)
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                sumR += r
                sumG += g
                sumB += b
                count++

                Color.RGBToHSV(r, g, b, hsv)
                val sat = hsv[1]
                val value = hsv[2]

                // Vivid neon-friendly accent candidate
                val accentScore = sat * 1.4f + value * 0.8f
                if (sat > 0.25f && value > 0.30f && accentScore > bestAccentScore) {
                    bestAccentScore = accentScore
                    bestAccentColor = pixel
                }

                // Rich deep secondary surface candidate
                val midScore = sat * 0.9f + (1f - abs(value - 0.42f))
                if (midScore > bestSecondaryScore && value in 0.15f..0.65f) {
                    bestSecondaryScore = midScore
                    secondaryColor = pixel
                }
            }
        }
        sample.recycle()

        val avgR = (sumR / count.coerceAtLeast(1)).toInt()
        val avgG = (sumG / count.coerceAtLeast(1)).toInt()
        val avgB = (sumB / count.coerceAtLeast(1)).toInt()

        // Lift primary base into bright Marathon matte graphic-pop range
        val baseHsv = FloatArray(3)
        Color.RGBToHSV(avgR, avgG, avgB, baseHsv)
        baseHsv[1] = (baseHsv[1] * 1.15f).coerceIn(0.65f, 1.0f)
        baseHsv[2] = baseHsv[2].coerceIn(0.84f, 0.98f)
        val primaryInt = Color.HSVToColor(baseHsv)

        val secHsv = FloatArray(3)
        Color.colorToHSV(secondaryColor, secHsv)
        secHsv[1] = (secHsv[1] * 1.1f).coerceIn(0.60f, 1.0f)
        secHsv[2] = secHsv[2].coerceIn(0.74f, 0.92f)
        val secondaryInt = Color.HSVToColor(secHsv)

        // Crisp high-contrast graphic core stripe
        val accHsv = FloatArray(3)
        Color.colorToHSV(bestAccentColor, accHsv)
        accHsv[1] = accHsv[1].coerceAtLeast(0.78f)
        accHsv[2] = accHsv[2].coerceAtLeast(0.95f)
        val accentInt = Color.HSVToColor(accHsv)

        val style = when {
            accHsv[0] in 45f..110f -> HoloSkinStyle.MARATHON_GRID
            accHsv[0] in 165f..235f -> HoloSkinStyle.TRON_LASER
            accHsv[0] in 285f..355f -> HoloSkinStyle.NEON_WAVE
            else -> HoloSkinStyle.CIRCUIT_PRISM
        }

        val summary = "BASE #${"%06X".format(primaryInt and 0xFFFFFF)} · GLOW #${"%06X".format(accentInt and 0xFFFFFF)}"
        return ExtractedHoloSkin(
            primaryHex = (primaryInt.toLong() and 0xFFFFFFFFL) or 0xFF000000L,
            secondaryHex = (secondaryInt.toLong() and 0xFFFFFFFFL) or 0xFF000000L,
            accentHex = (accentInt.toLong() and 0xFFFFFFFFL) or 0xFF000000L,
            suggestedStyle = style,
            paletteSummary = summary
        )
    }
}
