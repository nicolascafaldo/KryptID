package com.example.util

import android.content.Context
import android.net.Uri
import com.example.data.model.BarcodeType
import com.example.data.model.HoloSkinStyle
import com.example.data.model.PassCategory
import com.example.data.model.WalletPass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

object PassImporter {

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    fun importFromUri(context: Context, uri: Uri): Result<WalletPass> = runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Unable to read selected file.")

        // Check ZIP magic bytes (PK\x03\x04) -> Apple .pkpass bundle
        if (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
            parsePkPassZip(bytes)
        } else {
            val text = String(bytes, Charsets.UTF_8).trim()
            parseJsonPass(text)
        }
    }

    private fun parsePkPassZip(zipBytes: ByteArray): WalletPass {
        var passJsonText: String? = null
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.endsWith("pass.json", ignoreCase = true)) {
                    passJsonText = zis.readBytes().toString(Charsets.UTF_8)
                    break
                }
                entry = zis.nextEntry
            }
        }
        val raw = passJsonText ?: error("No pass.json found inside .pkpass archive.")
        return parseApplePassJson(JSONObject(raw))
    }

    private fun parseJsonPass(text: String): WalletPass {
        // First try native kryptID JSON pass
        val nativePass = runCatching {
            moshi.adapter(WalletPass::class.java).fromJson(text)
        }.getOrNull()
        if (nativePass != null && nativePass.title.isNotBlank()) {
            return nativePass.copy(
                id = java.util.UUID.randomUUID().toString(),
                updatedAt = System.currentTimeMillis()
            )
        }
        // Fallback: raw Apple pass.json file
        return parseApplePassJson(JSONObject(text))
    }

    private fun parseApplePassJson(json: JSONObject): WalletPass {
        val title = json.optString("description").ifBlank {
            json.optString("logoText").ifBlank { "Imported Pass" }
        }
        val issuer = json.optString("organizationName").ifBlank { "DIGITAL PASS" }

        val (category, styleObj) = when {
            json.has("boardingPass") -> PassCategory.BOARDING_PASS to json.optJSONObject("boardingPass")
            json.has("eventTicket") -> PassCategory.EVENT_TICKET to json.optJSONObject("eventTicket")
            json.has("storeCard") -> PassCategory.LOYALTY_GIFT to json.optJSONObject("storeCard")
            json.has("coupon") -> PassCategory.LOYALTY_GIFT to json.optJSONObject("coupon")
            json.has("generic") -> PassCategory.PERSONAL_INFO to json.optJSONObject("generic")
            else -> PassCategory.LOYALTY_GIFT to null
        }

        val fields = linkedMapOf<String, String>()
        if (styleObj != null) {
            collectFields(styleObj.optJSONArray("headerFields"), fields)
            collectFields(styleObj.optJSONArray("primaryFields"), fields)
            collectFields(styleObj.optJSONArray("secondaryFields"), fields)
            collectFields(styleObj.optJSONArray("auxiliaryFields"), fields)
        }

        val barcodeObj = json.optJSONArray("barcodes")?.optJSONObject(0)
            ?: json.optJSONObject("barcode")
        val barcodeValue = barcodeObj?.optString("message").orEmpty()
        val barcodeType = when (barcodeObj?.optString("format").orEmpty()) {
            "PKBarcodeFormatQR" -> BarcodeType.QR_CODE
            "PKBarcodeFormatAztec" -> BarcodeType.AZTEC
            "PKBarcodeFormatPDF417" -> BarcodeType.PDF_417
            "PKBarcodeFormatCode128" -> BarcodeType.CODE_128
            else -> if (barcodeValue.isNotBlank()) BarcodeType.QR_CODE else BarcodeType.NONE
        }

        val bgColor = parseCssRgb(json.optString("backgroundColor")) ?: 0xFF0E1626
        val accentColor = parseCssRgb(json.optString("labelColor"))
            ?: parseCssRgb(json.optString("foregroundColor"))
            ?: 0xFF00F0FF

        val subtitle = fields.entries.take(2).joinToString(" · ") { "${it.key}: ${it.value}" }

        return WalletPass(
            title = title,
            issuer = issuer.uppercase(),
            subtitle = subtitle,
            category = category,
            barcodeType = barcodeType,
            barcodeValue = barcodeValue,
            fields = fields,
            primaryHex = bgColor,
            secondaryHex = 0xFF162236,
            accentHex = accentColor,
            skinStyle = HoloSkinStyle.CIRCUIT_PRISM,
            notes = "Imported via .pkpass / JSON bundle"
        )
    }

    private fun collectFields(array: JSONArray?, out: MutableMap<String, String>) {
        if (array == null) return
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val label = item.optString("label").ifBlank { item.optString("key") }.uppercase()
            val value = item.optString("value")
            if (label.isNotBlank() && value.isNotBlank()) {
                out[label] = value
            }
        }
    }

    private fun parseCssRgb(raw: String): Long? {
        val trimmed = raw.trim()
        val regex = Regex("rgb\\((\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\)")
        val match = regex.find(trimmed) ?: return null
        val r = match.groupValues[1].toIntOrNull()?.coerceIn(0, 255) ?: return null
        val g = match.groupValues[2].toIntOrNull()?.coerceIn(0, 255) ?: return null
        val b = match.groupValues[3].toIntOrNull()?.coerceIn(0, 255) ?: return null
        return (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }
}
