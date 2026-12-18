package com.example.util

import com.example.data.model.AssetType
import com.example.data.model.BarcodeType
import com.example.data.model.CardLanguage
import com.example.data.model.PassCategory
import com.google.mlkit.vision.barcode.common.Barcode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun ocrCleanerStripsHooksAndRejectsGibberishWhilePreservingRealWords() {
        val hooked = CardOcrEngine.cleanAndDisambiguateLine(
            VisualOcrLine("| LHudson Valley /", 0.2f, 0.1f, 0.5f, 0.15f, 0.9f)
        )
        assertEquals("Hudson Valley", hooked.text)

        val leadingPipe = CardOcrEngine.cleanAndDisambiguateLine(
            VisualOcrLine("l Emergency Road Service", 0.1f, 0.3f, 0.5f, 0.35f, 0.9f)
        )
        assertEquals("Emergency Road Service", leadingPipe.text)

        val validYear = CardOcrEngine.cleanAndDisambiguateLine(
            VisualOcrLine("1 Year Member", 0.1f, 0.35f, 0.4f, 0.40f, 0.9f)
        )
        assertEquals("1 Year Member", validYear.text)

        assertTrue(CardOcrEngine.isLikelyGibberishText("llll"))
        assertTrue(CardOcrEngine.isLikelyGibberishText("IIII"))
        assertTrue(CardOcrEngine.isLikelyGibberishText("tnr"))
        assertTrue(CardOcrEngine.isLikelyGibberishText("a1e"))
        assertFalse(CardOcrEngine.isLikelyGibberishText("AAA"))
        assertFalse(CardOcrEngine.isLikelyGibberishText("Plus"))
        assertFalse(CardOcrEngine.isLikelyGibberishText("NICOLAS CAFALDO"))
        assertFalse(CardOcrEngine.isLikelyGibberishText("(518) 426-1000"))
    }

    @Test
    fun keyGenSupportsNonCryptoPasswordQrPhraseAndRealItemVerbatim() {
        val pwPass = KeyGenEngine.buildTokenAssetPass(
            mode = KeyAssetMode.PASSWORD,
            title = "Home Wi-Fi",
            labelOrIssuer = "Guest5G",
            primaryValue = "SunnyDay#42!",
            secondaryDetail = "Living Room Router",
            assetType = AssetType.CHIP,
            formFactorIndex = 0,
            styleId = 12,
            language = CardLanguage.ENGLISH,
            presetSymbolId = "",
            customFrontText = "",
            customBackText = "",
            enableQr = false,
            enableNfc = false
        )
        assertEquals("", pwPass.keyHashHex)
        assertEquals("PASSWORD", pwPass.keyAlgorithm)
        assertEquals("SunnyDay#42!", pwPass.virtualTokenId)
        assertEquals("SunnyDay#42!", pwPass.notes)
        assertEquals(BarcodeType.NONE, pwPass.barcodeType)

        val qrPass = KeyGenEngine.buildTokenAssetPass(
            mode = KeyAssetMode.QR_CODE,
            title = "Portfolio Link",
            labelOrIssuer = "Personal",
            primaryValue = "https://example.com/u/nick",
            assetType = AssetType.COIN,
            formFactorIndex = 2,
            styleId = 5,
            language = CardLanguage.ENGLISH,
            presetSymbolId = "",
            customFrontText = "",
            customBackText = "",
            enableQr = true,
            enableNfc = false
        )
        assertEquals("", qrPass.keyHashHex)
        assertEquals(BarcodeType.QR_CODE, qrPass.barcodeType)
        assertEquals("https://example.com/u/nick", qrPass.barcodeValue)

        val phrasePass = KeyGenEngine.buildTokenAssetPass(
            mode = KeyAssetMode.PHRASE,
            title = "Gate Code",
            labelOrIssuer = "Apartment",
            primaryValue = "Press #4829 then star",
            assetType = AssetType.TAG,
            formFactorIndex = 1,
            styleId = 3,
            language = CardLanguage.ENGLISH,
            presetSymbolId = "",
            customFrontText = "",
            customBackText = "",
            enableQr = false,
            enableNfc = false
        )
        assertEquals("", phrasePass.keyHashHex)
        assertEquals("Press #4829 then star", phrasePass.notes)

        val cryptoPass = KeyGenEngine.buildTokenAssetPass(
            mode = KeyAssetMode.CRYPTO_KEY,
            title = "Vault Cipher",
            labelOrIssuer = "Local",
            primaryValue = "my-secret-seed",
            algorithm = KeyHashAlgorithm.SHA_256,
            assetType = AssetType.CHIP,
            formFactorIndex = 0,
            styleId = 0,
            language = CardLanguage.ENGLISH,
            presetSymbolId = "",
            customFrontText = "",
            customBackText = "",
            enableQr = true,
            enableNfc = false
        )
        assertEquals(64, cryptoPass.keyHashHex.length)
        assertEquals("SHA256", cryptoPass.keyAlgorithm)
    }

    @Test
    fun barcodeFormatMapperNeverDefaultsUnknownToCode128() {
        assertEquals(BarcodeType.QR_CODE, CardCloneAnalyzer.mapMlKitBarcodeFormatOrNull(Barcode.FORMAT_QR_CODE))
        assertEquals(BarcodeType.DATA_MATRIX, CardCloneAnalyzer.mapMlKitBarcodeFormatOrNull(Barcode.FORMAT_DATA_MATRIX))
        assertEquals(BarcodeType.AZTEC, CardCloneAnalyzer.mapMlKitBarcodeFormatOrNull(Barcode.FORMAT_AZTEC))
        assertNull(CardCloneAnalyzer.mapMlKitBarcodeFormatOrNull(Barcode.FORMAT_UNKNOWN))
        assertNull(CardCloneAnalyzer.mapMlKitBarcodeFormatOrNull(Barcode.FORMAT_ITF))
    }
}
