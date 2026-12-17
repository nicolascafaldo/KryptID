package com.example.util

import android.graphics.Bitmap
import com.example.data.model.BarcodeType
import com.example.data.model.PassCategory
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

data class ClonedCardData(
    val title: String,
    val issuer: String,
    val subtitle: String,
    val detectedNumber: String,
    val barcodeType: BarcodeType,
    val barcodeValue: String,
    val fields: Map<String, String>,
    val suggestedCategory: PassCategory,
    val skin: ExtractedHoloSkin,
    val rawOcrLines: List<String>,
    val summaryMessage: String
)

/**
 * 100% On-Device Card Clone Analyzer.
 * Combines Google ML Kit Text Recognition (OCR), ML Kit Barcode Scanning (+ ZXing fallback),
 * and color palette extraction to clone real pass details, numbers, QR/barcodes, and styling
 * directly from a captured photo—completely offline.
 */
object CardCloneAnalyzer {

    private suspend fun <T> Task<T>.awaitOrNull(): T? = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener {
            if (cont.isActive) cont.resume(null)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.resume(null)
        }
    }

    suspend fun analyzeCardBitmap(sourceBitmap: Bitmap): ClonedCardData = withContext(Dispatchers.Default) {
        // Ensure a safe software ARGB_8888 bitmap (prevents Config#HARDWARE pixel-access crashes)
        val safeBitmap = if (sourceBitmap.config != Bitmap.Config.ARGB_8888) {
            sourceBitmap.copy(Bitmap.Config.ARGB_8888, false) ?: sourceBitmap
        } else {
            sourceBitmap
        }

        // 1. Extract bright Marathon color palette
        val skin = HoloSkinExtractor.extractSkinFromBitmap(safeBitmap)

        // 2. Run on-device ML Kit Barcode + OCR on the full-resolution image
        val inputImage = InputImage.fromBitmap(safeBitmap, 0)

        val barcodeClient = BarcodeScanning.getClient()
        val mlBarcodes = runCatching { barcodeClient.process(inputImage).awaitOrNull() }.getOrNull()
        runCatching { barcodeClient.close() }

        val decodedBarcode: DecodedBarcode? = mlBarcodes
            ?.firstOrNull { !it.rawValue.isNullOrBlank() }
            ?.let { bc ->
                DecodedBarcode(
                    rawValue = bc.rawValue.orEmpty(),
                    type = mapMlKitBarcodeFormat(bc.format)
                )
            } ?: BarcodeEngine.decodeBarcodeFromBitmap(safeBitmap)

        val textClient = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val ocrResult = runCatching { textClient.process(inputImage).awaitOrNull() }.getOrNull()
        runCatching { textClient.close() }

        if (safeBitmap !== sourceBitmap) {
            runCatching { safeBitmap.recycle() }
        }

        // Collect clean ordered text lines (sorted top-to-bottom visually)
        val rawLines = ocrResult?.textBlocks
            ?.sortedBy { it.boundingBox?.top ?: Int.MAX_VALUE }
            ?.flatMap { block ->
                block.lines.sortedBy { it.boundingBox?.top ?: Int.MAX_VALUE }
            }
            ?.map { it.text.trim() }
            ?.filter { it.length >= 2 }
            ?.distinct()
            ?: emptyList()

        val parsed = parseOcrFields(rawLines, decodedBarcode)

        val parts = buildList {
            if (parsed.detectedNumber.isNotBlank()) add("ID ${parsed.detectedNumber.take(18)}")
            if (decodedBarcode != null) add(decodedBarcode.type.displayName)
            if (rawLines.isNotEmpty()) add("${rawLines.size} text lines")
        }
        val summary = if (parts.isEmpty()) {
            "Palette cloned (${skin.paletteSummary}). Adjust any fields below."
        } else {
            "Cloned: ${parts.joinToString(" · ")}"
        }

        ClonedCardData(
            title = parsed.title,
            issuer = parsed.issuer,
            subtitle = parsed.subtitle,
            detectedNumber = parsed.detectedNumber,
            barcodeType = decodedBarcode?.type ?: BarcodeType.NONE,
            barcodeValue = decodedBarcode?.rawValue.orEmpty(),
            fields = parsed.fields,
            suggestedCategory = parsed.category,
            skin = skin,
            rawOcrLines = rawLines,
            summaryMessage = summary
        )
    }

    private data class ParsedOcr(
        val title: String,
        val issuer: String,
        val subtitle: String,
        val detectedNumber: String,
        val fields: Map<String, String>,
        val category: PassCategory
    )

    private fun parseOcrFields(
        lines: List<String>,
        barcode: DecodedBarcode?
    ): ParsedOcr {
        val fullTextUpper = lines.joinToString(" ").uppercase()

        // Detect primary card / member / serial / ticket number
        val numberRegex = Regex("""(?:[A-Z]{0,4}[-# ]?)?(?:\d[\d\s\-]{5,22}\d)""")
        val detectedNumber = lines
            .asSequence()
            .mapNotNull { line ->
                val trimmed = line.trim()
                // Prefer lines that are mostly digits / grouped numbers (e.g. "4821 9034 1182" or "ID 9928410")
                val match = numberRegex.find(trimmed)
                val digitCount = match?.value?.count { it.isDigit() } ?: 0
                if (digitCount >= 6) {
                    // Clean excess spaces while preserving natural grouping
                    match?.value?.trim()?.replace(Regex("\\s+"), " ")
                } else null
            }
            .maxByOrNull { it.count { ch -> ch.isDigit() } }
            ?: barcode?.rawValue?.takeIf { it.length in 4..28 && !it.startsWith("http", ignoreCase = true) }
            ?: ""

        // Detect dates (Valid Thru / Exp / Event Date)
        val dateRegex = Regex("""\b(?:\d{2}/\d{2,4}|\d{4}-\d{2}-\d{2}|(?:JAN|FEB|MAR|APR|MAY|JUN|JUL|AUG|SEP|OCT|NOV|DEC)\s+\d{1,2}(?:,?\s+\d{2,4})?)\b""", RegexOption.IGNORE_CASE)
        val detectedDate = lines.firstNotNullOfOrNull { dateRegex.find(it)?.value }

        // Filter out the pure number line and tiny noise when picking Issuer & Title
        val textLines = lines.filter { line ->
            val letters = line.count { it.isLetter() }
            letters >= 2 && line != detectedNumber
        }

        val issuer = textLines.firstOrNull()?.take(28)?.uppercase()
            ?: if (barcode != null) "SCANNED PASS" else ""

        val title = textLines.drop(1).firstOrNull { !it.equals(issuer, ignoreCase = true) }?.take(36)
            ?: textLines.firstOrNull()?.take(36)
            ?: if (barcode != null) "${barcode.type.displayName} Pass" else ""

        val remainingLines = textLines.filter {
            !it.equals(issuer, ignoreCase = true) && !it.equals(title, ignoreCase = true)
        }

        val subtitle = remainingLines.firstOrNull()?.take(48) ?: ""

        // Extract labeled key-value fields or extra card info
        val fields = linkedMapOf<String, String>()
        if (detectedNumber.isNotBlank()) {
            fields["CARD / ID #"] = detectedNumber
        }
        if (!detectedDate.isNullOrBlank()) {
            fields["DATE / VALID"] = detectedDate.uppercase()
        }
        // Look for explicit "KEY: VALUE" or "KEY VALUE" lines (Seat, Gate, Member, Zone, Tier, Row)
        val kvRegex = Regex("""^(MEMBER|ID|NO|CODE|GATE|SEAT|ROW|SEC|SECTION|ZONE|TIER|LEVEL|GROUP|EXP|VALID|ISSUED|NAME)[:#\s]+(.+)$""", RegexOption.IGNORE_CASE)
        for (line in lines) {
            if (fields.size >= 4) break
            val m = kvRegex.matchEntire(line.trim())
            if (m != null) {
                val k = m.groupValues[1].uppercase()
                val v = m.groupValues[2].trim().take(28)
                if (v.isNotBlank() && !fields.values.contains(v)) {
                    fields[k] = v
                }
            }
        }
        // If still room, capture one extra prominent descriptive line
        if (fields.size < 2 && remainingLines.isNotEmpty()) {
            val extra = remainingLines.firstOrNull { it != subtitle && it != detectedDate } ?: remainingLines.first()
            if (extra.isNotBlank()) {
                fields["INFO"] = extra.take(28)
            }
        }

        val category = when {
            barcode?.type == BarcodeType.PDF_417 ||
                fullTextUpper.contains("BOARDING") ||
                fullTextUpper.contains("FLIGHT") ||
                fullTextUpper.contains("GATE") -> PassCategory.BOARDING_PASS

            fullTextUpper.contains("TICKET") ||
                fullTextUpper.contains("ADMIT") ||
                fullTextUpper.contains("SECTION") ||
                fullTextUpper.contains("CONCERT") -> PassCategory.EVENT_TICKET

            fullTextUpper.contains("TRANSIT") ||
                fullTextUpper.contains("METRO") ||
                fullTextUpper.contains("SUBWAY") ||
                fullTextUpper.contains("ACCESS") ||
                fullTextUpper.contains("KEYCARD") -> PassCategory.TRANSIT_ACCESS

            fullTextUpper.contains("MEMBER") ||
                fullTextUpper.contains("REWARDS") ||
                fullTextUpper.contains("LOYALTY") ||
                fullTextUpper.contains("CLUB") ||
                fullTextUpper.contains("GYM") ||
                fullTextUpper.contains("GIFT") ||
                barcode != null -> PassCategory.LOYALTY_GIFT

            else -> PassCategory.PERSONAL_INFO
        }

        return ParsedOcr(
            title = title,
            issuer = issuer,
            subtitle = subtitle,
            detectedNumber = detectedNumber,
            fields = fields,
            category = category
        )
    }

    private fun mapMlKitBarcodeFormat(format: Int): BarcodeType = when (format) {
        Barcode.FORMAT_QR_CODE -> BarcodeType.QR_CODE
        Barcode.FORMAT_AZTEC -> BarcodeType.AZTEC
        Barcode.FORMAT_PDF417 -> BarcodeType.PDF_417
        Barcode.FORMAT_EAN_13 -> BarcodeType.EAN_13
        else -> BarcodeType.CODE_128
    }
}
