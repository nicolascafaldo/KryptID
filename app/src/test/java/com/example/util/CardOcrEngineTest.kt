package com.example.util

import com.example.data.model.BarcodeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardOcrEngineTest {

    @Test
    fun reconstructVisualLines_mergesSplit16DigitNumberInLeftToRightOrder() {
        // Simulate ML Kit emitting blocks/tokens out of visual order
        val tokens = listOf(
            OcrTokenBox("6789", 0.72f, 0.56f, 0.88f, 0.63f, 0.94f),
            OcrTokenBox("BANK", 0.24f, 0.12f, 0.40f, 0.20f, 0.96f),
            OcrTokenBox("4532", 0.08f, 0.56f, 0.24f, 0.63f, 0.95f),
            OcrTokenBox("APEX", 0.08f, 0.12f, 0.22f, 0.20f, 0.97f),
            OcrTokenBox("2345", 0.51f, 0.56f, 0.67f, 0.63f, 0.92f),
            OcrTokenBox("8910", 0.29f, 0.56f, 0.46f, 0.63f, 0.93f)
        )

        val visualLines = CardOcrEngine.reconstructVisualLines(tokens)
        assertEquals(2, visualLines.size)
        assertEquals("APEX BANK", visualLines[0].text)
        assertEquals("4532 8910 2345 6789", visualLines[1].text)
    }

    @Test
    fun fuseMultiPassLines_fixesDigitAndLetterConfusionsViaConsensus() {
        // Pass 1 misreads 5 as S, 0 as O, 8 as B, and O as 0 in word
        val pass1 = listOf(
            VisualOcrLine("C0STCO WHOLESALE", 0.08f, 0.10f, 0.62f, 0.19f, 0.78f),
            VisualOcrLine("4S32 891O 2345 67B9", 0.08f, 0.55f, 0.88f, 0.64f, 0.74f)
        )
        // Pass 2 (sharpened contrast) gets cleaner digits and letters
        val pass2 = listOf(
            VisualOcrLine("COSTCO WHOLESALE", 0.08f, 0.10f, 0.62f, 0.19f, 0.95f),
            VisualOcrLine("4532 8910 2345 6789", 0.08f, 0.55f, 0.88f, 0.64f, 0.94f)
        )
        // Pass 3 (inverted) agrees with Pass 2
        val pass3 = listOf(
            VisualOcrLine("COSTCO WHOLESALE", 0.08f, 0.10f, 0.62f, 0.19f, 0.91f),
            VisualOcrLine("4532 8910 2345 6789", 0.08f, 0.55f, 0.88f, 0.64f, 0.92f)
        )

        val fused = CardOcrEngine.fuseMultiPassLines(listOf(pass1, pass2, pass3))
        assertEquals(2, fused.size)
        assertEquals("COSTCO WHOLESALE", fused[0].text)
        assertEquals("4532 8910 2345 6789", fused[1].text)
    }

    @Test
    fun parseCardFromVisualLines_extractsAccurateFieldsAndIgnoresBackPhoneNumbers() {
        val front = listOf(
            VisualOcrLine("CHASE", 0.08f, 0.10f, 0.34f, 0.21f, 0.98f, 2),
            VisualOcrLine("DEBIT", 0.76f, 0.12f, 0.92f, 0.18f, 0.95f, 2),
            VisualOcrLine("4111 1111 1111 1111", 0.08f, 0.54f, 0.88f, 0.63f, 0.96f, 3),
            VisualOcrLine("VALID THRU", 0.32f, 0.67f, 0.48f, 0.71f, 0.90f, 2),
            VisualOcrLine("08/29", 0.34f, 0.72f, 0.48f, 0.77f, 0.94f, 2),
            VisualOcrLine("NICOLAS CAFALDO", 0.08f, 0.81f, 0.58f, 0.89f, 0.97f, 3)
        )
        val back = listOf(
            VisualOcrLine("AUTHORIZED SIGNATURE", 0.08f, 0.38f, 0.52f, 0.42f, 0.91f, 2),
            VisualOcrLine("CALL 1-800-935-9935 FOR SUPPORT", 0.08f, 0.64f, 0.84f, 0.69f, 0.92f, 2),
            VisualOcrLine("WWW.CHASE.COM", 0.08f, 0.74f, 0.44f, 0.78f, 0.93f, 2)
        )

        val parsed = CardOcrEngine.parseCardFromVisualLines(front, back, null, null)
        assertEquals("CHASE", parsed.issuer)
        assertEquals("NICOLAS CAFALDO", parsed.title)
        assertEquals("DEBIT", parsed.subtitle)
        assertEquals("4111 1111 1111 1111", parsed.detectedNumber)
        assertEquals("08/29", parsed.fields["VALID THRU"])
        assertFalse(parsed.detectedNumber.contains("800"))
        assertTrue(CardOcrEngine.passesLuhn("4111111111111111"))
    }

    @Test
    fun parseCardFromVisualLines_prefersGroundTruthBarcodeWhenDigitsMatch() {
        val front = listOf(
            VisualOcrLine("PLANET FITNESS", 0.08f, 0.12f, 0.68f, 0.23f, 0.97f, 2),
            VisualOcrLine("BLACK CARD MEMBER", 0.08f, 0.30f, 0.60f, 0.37f, 0.94f, 2),
            VisualOcrLine("MEMBER ID", 0.08f, 0.54f, 0.32f, 0.59f, 0.92f, 2),
            VisualOcrLine("99482710", 0.08f, 0.61f, 0.42f, 0.69f, 0.88f, 2)
        )
        val backBarcode = DecodedBarcode(rawValue = "99482710", type = BarcodeType.CODE_128)

        val parsed = CardOcrEngine.parseCardFromVisualLines(front, emptyList(), null, backBarcode)
        assertEquals("PLANET FITNESS", parsed.issuer)
        assertEquals("BLACK CARD MEMBER", parsed.title)
        assertEquals("99482710", parsed.detectedNumber)
    }

    @Test
    fun parseCardFromVisualLines_neverPicksPhoneNumberWhenFrontHasNoNumber() {
        val front = listOf(
            VisualOcrLine("EQUINOX CLUB", 0.10f, 0.16f, 0.66f, 0.27f, 0.96f, 2),
            VisualOcrLine("ALL ACCESS PASS", 0.10f, 0.72f, 0.62f, 0.82f, 0.95f, 2)
        )
        val back = listOf(
            VisualOcrLine("IF FOUND CALL 1-888-555-0142", 0.08f, 0.62f, 0.86f, 0.68f, 0.95f, 2)
        )

        val parsed = CardOcrEngine.parseCardFromVisualLines(front, back, null, null)
        assertEquals("EQUINOX CLUB", parsed.issuer)
        assertEquals("ALL ACCESS PASS", parsed.title)
        assertEquals("", parsed.detectedNumber)
    }

    @Test
    fun parseCardFromVisualLines_handlesMultiColumnMembershipCardFullDatesAndGraphicHooks() {
        // Simulate realistic OCR tokens including a stray leading graphic hook, clipped phone paren,
        // side-by-side column labels, MM/DD YYYY date, and Data Matrix barcode
        val tokens = listOf(
            OcrTokenBox("LHudson", 0.34f, 0.14f, 0.50f, 0.21f, 0.94f),
            OcrTokenBox("Valley", 0.52f, 0.14f, 0.65f, 0.21f, 0.95f),
            OcrTokenBox("Emergency", 0.08f, 0.31f, 0.24f, 0.35f, 0.92f),
            OcrTokenBox("Road", 0.25f, 0.31f, 0.33f, 0.35f, 0.93f),
            OcrTokenBox("Service", 0.34f, 0.31f, 0.46f, 0.35f, 0.93f),
            OcrTokenBox("518)", 0.08f, 0.36f, 0.16f, 0.40f, 0.91f),
            OcrTokenBox("426-1000", 0.17f, 0.36f, 0.34f, 0.40f, 0.92f),
            OcrTokenBox("Plus", 0.08f, 0.43f, 0.17f, 0.49f, 0.95f),
            OcrTokenBox("CLUB", 0.08f, 0.52f, 0.15f, 0.55f, 0.90f),
            OcrTokenBox("CODE", 0.16f, 0.52f, 0.23f, 0.55f, 0.90f),
            OcrTokenBox("MEMBERSHIP", 0.29f, 0.52f, 0.46f, 0.55f, 0.91f),
            OcrTokenBox("NUMBER", 0.47f, 0.52f, 0.58f, 0.55f, 0.91f),
            OcrTokenBox("620", 0.08f, 0.58f, 0.19f, 0.65f, 0.96f),
            OcrTokenBox("080", 0.21f, 0.58f, 0.32f, 0.65f, 0.96f),
            OcrTokenBox("8307281", 0.34f, 0.58f, 0.58f, 0.65f, 0.96f),
            OcrTokenBox("007", 0.60f, 0.58f, 0.71f, 0.65f, 0.96f),
            OcrTokenBox("MEMBER", 0.08f, 0.68f, 0.18f, 0.71f, 0.90f),
            OcrTokenBox("SINCE", 0.19f, 0.68f, 0.27f, 0.71f, 0.90f),
            OcrTokenBox("VALID", 0.38f, 0.68f, 0.45f, 0.71f, 0.91f),
            OcrTokenBox("THRU", 0.46f, 0.68f, 0.53f, 0.71f, 0.91f),
            OcrTokenBox("2024", 0.08f, 0.72f, 0.19f, 0.78f, 0.95f),
            OcrTokenBox("12/31", 0.38f, 0.72f, 0.50f, 0.78f, 0.95f),
            OcrTokenBox("2026", 0.52f, 0.72f, 0.63f, 0.78f, 0.95f),
            OcrTokenBox("NICOLAS", 0.08f, 0.83f, 0.29f, 0.90f, 0.97f),
            OcrTokenBox("CAFALDO", 0.31f, 0.83f, 0.53f, 0.90f, 0.97f)
        )

        val rawLines = CardOcrEngine.reconstructVisualLines(tokens)
        val fused = CardOcrEngine.fuseMultiPassLines(listOf(rawLines))
        val dmBarcode = DecodedBarcode(rawValue = "6200808307281007", type = BarcodeType.DATA_MATRIX)

        val parsed = CardOcrEngine.parseCardFromVisualLines(fused, emptyList(), dmBarcode, null)
        assertEquals("Hudson Valley", parsed.issuer)
        assertEquals("NICOLAS CAFALDO", parsed.title)
        assertEquals("Plus", parsed.subtitle)
        assertEquals("2024", parsed.fields["MEMBER SINCE"])
        assertEquals("12/31 2026", parsed.fields["VALID THRU"])
        assertEquals("(518) 426-1000", parsed.fields["PHONE"])
        assertTrue(parsed.detectedNumber.replace(" ", "").contains("6200808307281007"))
    }

    @Test
    fun parseCardFromVisualLines_handlesStackedValidThruHeaderWithoutPairingThruAsValue() {
        val front = listOf(
            VisualOcrLine("METRO CLUB", 0.08f, 0.12f, 0.52f, 0.22f, 0.96f, 2),
            VisualOcrLine("VALID", 0.42f, 0.64f, 0.50f, 0.67f, 0.90f, 2),
            VisualOcrLine("THRU", 0.42f, 0.68f, 0.50f, 0.71f, 0.90f, 2),
            VisualOcrLine("12/31 2026", 0.42f, 0.73f, 0.62f, 0.79f, 0.95f, 2),
            VisualOcrLine("JANE DOE", 0.08f, 0.84f, 0.42f, 0.91f, 0.96f, 2)
        )

        val parsed = CardOcrEngine.parseCardFromVisualLines(front, emptyList(), null, null)
        assertEquals("12/31 2026", parsed.fields["VALID THRU"])
        assertFalse(parsed.fields.values.any { it.equals("THRU", ignoreCase = true) })
    }

    @Test
    fun barcodeEngine_encodesDataMatrixIntoValid2DModuleGrid() {
        val matrix = BarcodeEngine.encode2DCodeMatrix("6200808307281007", BarcodeType.DATA_MATRIX)
        assertTrue(matrix != null && matrix.size >= 10 && matrix.height >= 10)
        assertTrue(matrix!!.modules.any { it })
        assertTrue(matrix.modules.any { !it })
        assertTrue(BarcodeType.DATA_MATRIX.is2DSquare)
        assertFalse(BarcodeType.CODE_128.is2DSquare)
    }
}
