package com.example.util

import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.model.BarcodeType
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.MultiFormatWriter
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

data class DecodedBarcode(
    val rawValue: String,
    val type: BarcodeType
)

data class QrModuleMatrix(
    val size: Int,
    val modules: BooleanArray
) {
    fun get(x: Int, y: Int): Boolean = modules[y * size + x]
}

object BarcodeEngine {

    private val decodeHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to listOf(
            BarcodeFormat.QR_CODE,
            BarcodeFormat.AZTEC,
            BarcodeFormat.PDF_417,
            BarcodeFormat.CODE_128,
            BarcodeFormat.EAN_13,
            BarcodeFormat.UPC_A,
            BarcodeFormat.CODE_39
        )
    )

    fun generateBarcodeBitmap(
        content: String,
        type: BarcodeType,
        widthPx: Int = 720,
        heightPx: Int = 720
    ): Bitmap? {
        if (content.isBlank() || type == BarcodeType.NONE) return null

        val targetFormat = when (type) {
            BarcodeType.QR_CODE -> BarcodeFormat.QR_CODE
            BarcodeType.AZTEC -> BarcodeFormat.AZTEC
            BarcodeType.PDF_417 -> BarcodeFormat.PDF_417
            BarcodeType.CODE_128 -> BarcodeFormat.CODE_128
            BarcodeType.EAN_13 -> {
                val digitsOnly = content.filter { it.isDigit() }
                if (digitsOnly.length == 12 || digitsOnly.length == 13) {
                    BarcodeFormat.EAN_13
                } else {
                    BarcodeFormat.CODE_128
                }
            }
            BarcodeType.NONE -> return null
        }

        val normalizedContent = if (targetFormat == BarcodeFormat.EAN_13) {
            content.filter { it.isDigit() }.take(13)
        } else {
            content
        }

        val targetHeight = when (targetFormat) {
            BarcodeFormat.QR_CODE, BarcodeFormat.AZTEC -> widthPx
            BarcodeFormat.PDF_417 -> (widthPx * 0.42f).toInt().coerceAtLeast(200)
            else -> (widthPx * 0.36f).toInt().coerceAtLeast(180)
        }.coerceAtMost(heightPx)

        return runCatching {
            val hints = mapOf(EncodeHintType.MARGIN to 2)
            val matrix = MultiFormatWriter().encode(
                normalizedContent,
                targetFormat,
                widthPx,
                targetHeight,
                hints
            )
            val w = matrix.width
            val h = matrix.height
            val pixels = IntArray(w * h)
            for (y in 0 until h) {
                val offset = y * w
                for (x in 0 until w) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, w, 0, 0, w, h)
            }
        }.getOrNull()
    }

    /**
     * Encodes the exact raw QR module grid (e.g. 21x21 or 25x25) with zero scaling blur
     * so Compose Canvas can render each module with matching 3D embossed relief.
     */
    fun encodeQrMatrix(content: String): QrModuleMatrix? {
        if (content.isBlank()) return null
        return runCatching {
            val qr = Encoder.encode(content, ErrorCorrectionLevel.L)
            val byteMatrix = qr.matrix ?: return null
            val size = byteMatrix.width
            val bits = BooleanArray(size * size)
            for (y in 0 until size) {
                val rowOffset = y * size
                for (x in 0 until size) {
                    bits[rowOffset + x] = byteMatrix.get(x, y).toInt() == 1
                }
            }
            QrModuleMatrix(size = size, modules = bits)
        }.getOrNull()
    }

    fun decodeBarcodeFromBitmap(bitmap: Bitmap): DecodedBarcode? {
        val scaled = if (bitmap.width > 1200 || bitmap.height > 1200) {
            val scale = 1200f / maxOf(bitmap.width, bitmap.height)
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap

        val width = scaled.width
        val height = scaled.height
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)

        val source = RGBLuminanceSource(width, height, pixels)
        val binaryBitmap = BinaryBitmap(HybridBinarizer(source))
        val reader = MultiFormatReader().apply { setHints(decodeHints) }
        return runCatching {
            val result = reader.decodeWithState(binaryBitmap)
            DecodedBarcode(
                rawValue = result.text,
                type = mapZxingFormat(result.barcodeFormat)
            )
        }.getOrNull()
    }

    fun decodeBarcodeFromYuv(
        luminanceBytes: ByteArray,
        width: Int,
        height: Int
    ): DecodedBarcode? {
        if (width <= 0 || height <= 0 || luminanceBytes.size < width * height) return null
        val source = PlanarYUVLuminanceSource(
            luminanceBytes,
            width,
            height,
            0,
            0,
            width,
            height,
            false
        )
        val binaryBitmap = BinaryBitmap(HybridBinarizer(source))
        val reader = MultiFormatReader().apply { setHints(decodeHints) }
        return runCatching {
            val result = reader.decodeWithState(binaryBitmap)
            DecodedBarcode(
                rawValue = result.text,
                type = mapZxingFormat(result.barcodeFormat)
            )
        }.getOrNull()
    }

    private fun mapZxingFormat(format: BarcodeFormat): BarcodeType = when (format) {
        BarcodeFormat.QR_CODE -> BarcodeType.QR_CODE
        BarcodeFormat.AZTEC -> BarcodeType.AZTEC
        BarcodeFormat.PDF_417 -> BarcodeType.PDF_417
        BarcodeFormat.EAN_13 -> BarcodeType.EAN_13
        else -> BarcodeType.CODE_128
    }
}
