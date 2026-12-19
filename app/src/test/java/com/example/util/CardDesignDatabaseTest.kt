package com.example.util

import com.example.data.model.BarcodeType
import com.example.data.model.PassCategory
import com.google.mlkit.vision.barcode.common.Barcode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileInputStream

class CardDesignDatabaseTest {

    private fun locateAssetFile(): File {
        val candidates = listOf(
            File("src/main/assets/card_design_db_100k.gz"),
            File("app/src/main/assets/card_design_db_100k.gz")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate card_design_db_100k.gz from cwd=${File(".").absolutePath}")
    }

    @Test
    fun loadsAll100000CardProfilesAndMatchesAaaHudsonValleyPlus() {
        val file = locateAssetFile()
        FileInputStream(file).use { stream ->
            val ok = CardDesignDatabase.loadFromStream(stream)
            assertTrue("Expected 100k card DB to load", ok)
        }
        assertEquals(100_000, CardDesignDatabase.totalEntryCount)

        val match = CardDesignDatabase.matchCardDesign(
            frontTexts = listOf(
                "Hudson Valley",
                "Emergency Road Service",
                "(518) 426-1000",
                "Plus",
                "CLUB CODE",
                "MEMBERSHIP NUMBER",
                "620 080 8307281 007",
                "MEMBER SINCE",
                "2024",
                "VALID THRU",
                "12/31 2026",
                "NICOLAS CAFALDO"
            ),
            backTexts = listOf(
                "DISCOUNTED HERTZ CAR RENTALS (CDP#80): 1-800-654-3080",
                "DISCOUNTS REWARDS",
                "Lodging Discounts: 1-866-AAA-SAVE",
                "AAA.com/discounts"
            ),
            issuer = "Hudson Valley",
            title = "NICOLAS CAFALDO",
            subtitle = "Plus",
            category = PassCategory.LOYALTY_GIFT,
            primaryHex = 0xFFF4F6F9,
            secondaryHex = 0xFF0D3B8E,
            accentHex = 0xFFD91E2A
        )

        assertNotNull("Expected AAA Hudson Valley match from 100k DB", match)
        assertTrue("Expected high-confidence brand match", match!!.isBrandMatch)
        assertEquals("AAA", match.record.brand)
        assertTrue("Expected Hudson Valley variant, got ${match.record.variant}", match.record.variant.contains("Hudson Valley"))
        assertEquals("TOP_LEFT", match.record.logoAnchor)
        assertEquals("TOP_RIGHT_DUAL_SWOOSH", match.record.ribbonStyle)
        assertEquals("NEXT_TO_TOP_LEFT_LOGO", match.record.issuerPlacement)
        assertEquals("OVAL_ORBIT", match.record.symbolStyle)
        assertEquals(BarcodeType.DATA_MATRIX, match.record.expectedBarcodeType)
    }

    @Test
    fun widerNumericGapMergesFullCardNumberAndNeverTruncatesToShorterBarcode() {
        val tokens = listOf(
            OcrTokenBox("Hudson", 0.24f, 0.08f, 0.38f, 0.14f, 0.95f),
            OcrTokenBox("Valley", 0.39f, 0.08f, 0.50f, 0.14f, 0.95f),
            OcrTokenBox("Emergency", 0.08f, 0.28f, 0.26f, 0.33f, 0.92f),
            OcrTokenBox("Road", 0.27f, 0.28f, 0.36f, 0.33f, 0.92f),
            OcrTokenBox("Service", 0.37f, 0.28f, 0.50f, 0.33f, 0.92f),
            OcrTokenBox("Plus", 0.08f, 0.42f, 0.20f, 0.49f, 0.94f),
            OcrTokenBox("MEMBERSHIP", 0.24f, 0.52f, 0.42f, 0.55f, 0.90f),
            OcrTokenBox("NUMBER", 0.43f, 0.52f, 0.56f, 0.55f, 0.90f),
            // Wider gap between club code "620 080" and member number "8307281 007"
            OcrTokenBox("620", 0.06f, 0.57f, 0.13f, 0.63f, 0.95f),
            OcrTokenBox("080", 0.14f, 0.57f, 0.21f, 0.63f, 0.95f),
            OcrTokenBox("8307281", 0.33f, 0.57f, 0.49f, 0.63f, 0.96f),
            OcrTokenBox("007", 0.51f, 0.57f, 0.58f, 0.63f, 0.96f),
            OcrTokenBox("NICOLAS", 0.06f, 0.84f, 0.26f, 0.91f, 0.96f),
            OcrTokenBox("CAFALDO", 0.28f, 0.84f, 0.48f, 0.91f, 0.96f)
        )
        val lines = CardOcrEngine.reconstructVisualLines(tokens)
        val shorterBarcode = DecodedBarcode(rawValue = "8307281007", type = BarcodeType.DATA_MATRIX)
        val parsed = CardOcrEngine.parseCardFromVisualLines(
            frontLines = lines,
            backLines = emptyList(),
            frontBarcode = shorterBarcode,
            backBarcode = null
        )

        assertEquals("620 080 8307281 007", parsed.detectedNumber)
        assertEquals("Plus", parsed.subtitle)
        assertEquals("NICOLAS CAFALDO", parsed.title)
        assertTrue(
            "Expected Emergency Road Service preserved in front notes: ${parsed.cleanFrontNotes}",
            parsed.cleanFrontNotes.any { it.contains("Emergency Road Service", ignoreCase = true) }
        )
    }

    @Test
    fun barcodeFormatMapperNeverDefaultsUnknownToCode128() {
        assertEquals(BarcodeType.QR_CODE, CardCloneAnalyzer.mapMlKitBarcodeFormatOrNull(Barcode.FORMAT_QR_CODE))
        assertEquals(BarcodeType.DATA_MATRIX, CardCloneAnalyzer.mapMlKitBarcodeFormatOrNull(Barcode.FORMAT_DATA_MATRIX))
        assertEquals(BarcodeType.AZTEC, CardCloneAnalyzer.mapMlKitBarcodeFormatOrNull(Barcode.FORMAT_AZTEC))
        assertNull(CardCloneAnalyzer.mapMlKitBarcodeFormatOrNull(Barcode.FORMAT_UNKNOWN))
        assertNull(CardCloneAnalyzer.mapMlKitBarcodeFormatOrNull(Barcode.FORMAT_ITF))
    }

    @Test
    fun embeddedLiteRtModelsExistAndHaveValidFlatBufferHeader() {
        val modelNames = listOf(
            "migan_fp16.tflite",
            "efficientdet_lite0.tflite",
            "deeplab_v3.tflite"
        )
        for (name in modelNames) {
            val file = listOf(
                File("src/main/assets/models/$name"),
                File("app/src/main/assets/models/$name")
            ).firstOrNull { it.exists() }
            assertNotNull("Expected bundled LiteRT model asset $name", file)
            assertTrue("Model $name should be non-empty", file!!.length() > 1_000_000L)
            val header = ByteArray(8)
            FileInputStream(file).use { it.read(header) }
            val magic = String(header, 4, 4, Charsets.US_ASCII)
            assertEquals("Expected TFL3 FlatBuffer magic in $name", "TFL3", magic)
        }
    }

    @Test
    fun binAndNetworkLookupIdentifiesMajorCardNetworks() {
        val visa = CardFeatureAndBinEngine.identifyBinAndNetwork("4147 2021 9988 1234", listOf("CHASE SAPPHIRE"))
        assertEquals("VISA", visa.network)
        assertTrue("Expected Chase issuer match", visa.issuerHint.contains("Chase", ignoreCase = true))

        val mc = CardFeatureAndBinEngine.identifyBinAndNetwork("5424 1800 1234 5678", emptyList())
        assertEquals("MASTERCARD", mc.network)

        val amex = CardFeatureAndBinEngine.identifyBinAndNetwork("3782 822463 10005", emptyList())
        assertEquals("AMEX", amex.network)

        val discover = CardFeatureAndBinEngine.identifyBinAndNetwork("6011 1111 1111 1117", emptyList())
        assertEquals("DISCOVER", discover.network)
    }

    @Test
    fun ocrNoiseAndGraphicHookCleanupFixesRealCardArtifacts() {
        assertTrue(CardOcrEngine.isLikelyGibberishText("xkqz"))
        assertTrue(CardOcrEngine.isLikelyGibberishText("///"))
        assertTrue(!CardOcrEngine.isLikelyGibberishText("HUDSON VALLEY"))
        assertTrue(!CardOcrEngine.isLikelyGibberishText("620 080 8307281 007"))

        val tokens = listOf(
            OcrTokenBox("LHUDSON", 0.24f, 0.08f, 0.39f, 0.14f, 0.94f),
            OcrTokenBox("VALLEY", 0.40f, 0.08f, 0.52f, 0.14f, 0.95f),
            OcrTokenBox("518)", 0.08f, 0.34f, 0.16f, 0.39f, 0.93f),
            OcrTokenBox("426-1000", 0.17f, 0.34f, 0.32f, 0.39f, 0.95f)
        )
        val lines = CardOcrEngine.fuseMultiPassLines(listOf(CardOcrEngine.reconstructVisualLines(tokens)))
        assertTrue("Expected LHUDSON -> HUDSON cleanup, got ${lines.map { it.text }}", lines.any { it.text.contains("HUDSON VALLEY") })
        assertTrue("Expected clipped area code repaired to (518), got ${lines.map { it.text }}", lines.any { it.text.contains("(518) 426-1000") })
    }

    @Test
    fun snappedTextPlacementsAlignSharedLeftMarginAndBaselines() {
        val lines = listOf(
            VisualOcrLine("HUDSON VALLEY", 0.068f, 0.10f, 0.42f, 0.16f, 0.96f),
            VisualOcrLine("620 080 8307281 007", 0.062f, 0.58f, 0.56f, 0.65f, 0.97f),
            VisualOcrLine("NICOLAS CAFALDO", 0.065f, 0.84f, 0.45f, 0.90f, 0.96f)
        )
        val placements = CardFeatureAndBinEngine.buildSnappedTextPlacements(
            warpedBitmap = null,
            visualLines = lines,
            detectedNumber = "620 080 8307281 007",
            issuer = "HUDSON VALLEY",
            title = "NICOLAS CAFALDO",
            subtitle = "",
            replacedNetworkBox = null,
            isFront = true
        )
        assertEquals(3, placements.size)
        val xs = placements.map { it.normX }
        assertTrue("Expected snapped left margin alignment, got $xs", xs.max() - xs.min() < 0.002f)
        assertEquals("NUMBER", placements.first { it.text.contains("8307281") }.role)
    }
}
