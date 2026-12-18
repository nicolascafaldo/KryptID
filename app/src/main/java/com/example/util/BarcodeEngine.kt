package com.example.util

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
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
import com.google.zxing.datamatrix.encoder.SymbolShapeHint
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

data class DecodedBarcode(
    val rawValue: String,
    val type: BarcodeType,
    val normCenterX: Float = -1f,
    val normCenterY: Float = -1f
)

data class QrModuleMatrix(
    val size: Int,
    val modules: BooleanArray,
    val height: Int = size
) {
    fun get(x: Int, y: Int): Boolean = modules[y * size + x]
}

object BarcodeEngine {

    private val decode2DHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to listOf(
            BarcodeFormat.QR_CODE,
            BarcodeFormat.DATA_MATRIX,
            BarcodeFormat.AZTEC
        )
    )

    private val decode1DHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to listOf(
            BarcodeFormat.PDF_417,
            BarcodeFormat.CODE_128,
            BarcodeFormat.EAN_13,
            BarcodeFormat.UPC_A,
            BarcodeFormat.CODE_39
        )
    )

    private val decodeHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to listOf(
            BarcodeFormat.QR_CODE,
            BarcodeFormat.DATA_MATRIX,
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
            BarcodeType.DATA_MATRIX -> BarcodeFormat.DATA_MATRIX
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
            BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX, BarcodeFormat.AZTEC -> widthPx
            BarcodeFormat.PDF_417 -> (widthPx * 0.42f).toInt().coerceAtLeast(200)
            else -> (widthPx * 0.36f).toInt().coerceAtLeast(180)
        }.coerceAtMost(heightPx)

        return runCatching {
            val hints = buildMap<EncodeHintType, Any> {
                put(EncodeHintType.MARGIN, 2)
                if (targetFormat == BarcodeFormat.DATA_MATRIX) {
                    put(EncodeHintType.DATA_MATRIX_SHAPE, SymbolShapeHint.FORCE_SQUARE)
                }
            }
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
            createBitmap(w, h).apply {
                setPixels(pixels, 0, w, 0, 0, w, h)
            }
        }.getOrNull()
    }

    /**
     * Encodes the exact raw 2D module grid (QR Code, Data Matrix, or Aztec) with zero scaling blur
     * so OpenGL 3D extrusion & Compose Canvas render scannable, faithful 2D matrix codes.
     */
    fun encodeQrMatrix(content: String): QrModuleMatrix? =
        encode2DCodeMatrix(content, BarcodeType.QR_CODE)

    fun encode2DCodeMatrix(content: String, type: BarcodeType): QrModuleMatrix? {
        if (content.isBlank()) return null
        return runCatching {
            when (type) {
                BarcodeType.QR_CODE -> {
                    val qr = Encoder.encode(content, ErrorCorrectionLevel.M)
                    val byteMatrix = qr.matrix ?: return null
                    val size = byteMatrix.width
                    val bits = BooleanArray(size * size)
                    for (y in 0 until size) {
                        val rowOffset = y * size
                        for (x in 0 until size) {
                            bits[rowOffset + x] = byteMatrix.get(x, y).toInt() == 1
                        }
                    }
                    QrModuleMatrix(size = size, modules = bits, height = size)
                }
                BarcodeType.DATA_MATRIX -> {
                    val hints = mapOf(
                        EncodeHintType.DATA_MATRIX_SHAPE to SymbolShapeHint.FORCE_SQUARE,
                        EncodeHintType.MARGIN to 0
                    )
                    val bitMatrix = MultiFormatWriter().encode(content, BarcodeFormat.DATA_MATRIX, 0, 0, hints)
                    val w = bitMatrix.width
                    val h = bitMatrix.height
                    val bits = BooleanArray(w * h)
                    for (y in 0 until h) {
                        val rowOffset = y * w
                        for (x in 0 until w) {
                            bits[rowOffset + x] = bitMatrix.get(x, y)
                        }
                    }
                    QrModuleMatrix(size = w, modules = bits, height = h)
                }
                BarcodeType.AZTEC -> {
                    val hints = mapOf(EncodeHintType.MARGIN to 0)
                    val bitMatrix = MultiFormatWriter().encode(content, BarcodeFormat.AZTEC, 0, 0, hints)
                    val w = bitMatrix.width
                    val h = bitMatrix.height
                    val bits = BooleanArray(w * h)
                    for (y in 0 until h) {
                        val rowOffset = y * w
                        for (x in 0 until w) {
                            bits[rowOffset + x] = bitMatrix.get(x, y)
                        }
                    }
                    QrModuleMatrix(size = w, modules = bits, height = h)
                }
                else -> null
            }
        }.getOrNull()
    }

    /**
     * Dedicated 2D-only multi-region scanner (QR Code, Data Matrix, Aztec).
     * Scans the full card AND high-resolution 2x-upscaled corner/side tiles so compact square
     * Data Matrix & QR codes ALWAYS decode as genuine 2D codes and NEVER turn into 1D barcodes.
     */
    fun decode2DOnlyFromBitmap(bitmap: Bitmap): DecodedBarcode? {
        // 1. Try full image first
        decodeSingleRegion(bitmap, decode2DHints, offsetXFrac = 0f, offsetYFrac = 0f, spanXFrac = 1f, spanYFrac = 1f)?.let {
            return it
        }

        // 2. Scan targeted local card zones (upscaled 2x) where small 2D Data Matrix & QR codes live
        val tiles = listOf(
            floatArrayOf(0.62f, 0.28f, 1.00f, 0.80f), // Right-middle (common for AAA / membership Data Matrix)
            floatArrayOf(0.56f, 0.48f, 1.00f, 1.00f), // Bottom-right
            floatArrayOf(0.56f, 0.00f, 1.00f, 0.56f), // Top-right
            floatArrayOf(0.00f, 0.48f, 0.48f, 1.00f), // Bottom-left
            floatArrayOf(0.00f, 0.00f, 0.48f, 0.56f), // Top-left
            floatArrayOf(0.22f, 0.20f, 0.78f, 0.82f)  // Center
        )
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw < 64 || bh < 64) return null

        for (t in tiles) {
            val l = (bw * t[0]).toInt().coerceIn(0, bw - 32)
            val top = (bh * t[1]).toInt().coerceIn(0, bh - 32)
            val r = (bw * t[2]).toInt().coerceIn(l + 32, bw)
            val b = (bh * t[3]).toInt().coerceIn(top + 32, bh)
            val cw = r - l
            val ch = b - top
            val crop = runCatching { Bitmap.createBitmap(bitmap, l, top, cw, ch) }.getOrNull() ?: continue
            val boosted = if (maxOf(cw, ch) < 700) {
                crop.scale((cw * 2).coerceAtMost(900), (ch * 2).coerceAtMost(900), filter = true).also {
                    if (it !== crop) crop.recycle()
                }
            } else crop
            val hit = decodeSingleRegion(
                bmp = boosted,
                hints = decode2DHints,
                offsetXFrac = t[0],
                offsetYFrac = t[1],
                spanXFrac = t[2] - t[0],
                spanYFrac = t[3] - t[1]
            )
            boosted.recycle()
            if (hit != null) return hit
        }
        return null
    }

    fun decodeBarcodeFromBitmap(bitmap: Bitmap): DecodedBarcode? {
        // PHASE 1: ALWAYS check 2D square codes (QR, Data Matrix, Aztec) FIRST so they can NEVER be hijacked as 1D!
        decode2DOnlyFromBitmap(bitmap)?.let { return it }

        // PHASE 2: Strict 1D / PDF417 fallback (only accept genuinely wide rectangular barcodes, >= 6 chars)
        val scaled = if (bitmap.width > 1400 || bitmap.height > 1400) {
            val scale = 1400f / maxOf(bitmap.width, bitmap.height)
            bitmap.scale(
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1)
            )
        } else bitmap

        val hit = decodeSingleRegion(
            bmp = scaled,
            hints = decode1DHints,
            offsetXFrac = 0f,
            offsetYFrac = 0f,
            spanXFrac = 1f,
            spanYFrac = 1f,
            requireWide1D = true
        )
        if (scaled !== bitmap) scaled.recycle()
        return hit
    }

    private fun decodeSingleRegion(
        bmp: Bitmap,
        hints: Map<DecodeHintType, Any>,
        offsetXFrac: Float,
        offsetYFrac: Float,
        spanXFrac: Float,
        spanYFrac: Float,
        requireWide1D: Boolean = false
    ): DecodedBarcode? {
        val width = bmp.width
        val height = bmp.height
        if (width < 16 || height < 16) return null
        val pixels = IntArray(width * height)
        bmp.getPixels(pixels, 0, width, 0, 0, width, height)

        val source = RGBLuminanceSource(width, height, pixels)
        val binarizers = listOf(
            BinaryBitmap(HybridBinarizer(source)),
            BinaryBitmap(com.google.zxing.common.GlobalHistogramBinarizer(source))
        )
        val reader = MultiFormatReader().apply { setHints(hints) }

        for (binaryBitmap in binarizers) {
            val result = runCatching { reader.decodeWithState(binaryBitmap) }.getOrNull() ?: continue
            val text = result.text?.trim().orEmpty()
            if (text.isBlank()) continue
            val mapped = mapZxingFormat(result.barcodeFormat) ?: continue

            val pts = result.resultPoints?.filterNotNull().orEmpty()
            var cx = offsetXFrac + spanXFrac * 0.5f
            var cy = offsetYFrac + spanYFrac * 0.5f
            if (pts.size >= 2) {
                val minX = pts.minOf { it.x }
                val maxX = pts.maxOf { it.x }
                val minY = pts.minOf { it.y }
                val maxY = pts.maxOf { it.y }
                val spanW = (maxX - minX).coerceAtLeast(1f)
                val spanH = (maxY - minY).coerceAtLeast(1f)
                if (requireWide1D && !mapped.is2DSquare) {
                    // Reject short false-positive 1D hits or square-shaped false reads!
                    if (text.length < 6) continue
                    if (spanW < width * 0.18f) continue
                    if (spanH > spanW * 0.65f) continue
                }
                cx = (offsetXFrac + ((minX + maxX) * 0.5f / width) * spanXFrac).coerceIn(0.05f, 0.95f)
                cy = (offsetYFrac + ((minY + maxY) * 0.5f / height) * spanYFrac).coerceIn(0.05f, 0.95f)
            } else if (requireWide1D && text.length < 6) {
                continue
            }

            return DecodedBarcode(
                rawValue = text,
                type = mapped,
                normCenterX = cx,
                normCenterY = cy
            )
        }
        return null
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
            val mapped = mapZxingFormat(result.barcodeFormat) ?: return null
            DecodedBarcode(
                rawValue = result.text,
                type = mapped
            )
        }.getOrNull()
    }

    private fun mapZxingFormat(format: BarcodeFormat): BarcodeType? = when (format) {
        BarcodeFormat.QR_CODE -> BarcodeType.QR_CODE
        BarcodeFormat.DATA_MATRIX -> BarcodeType.DATA_MATRIX
        BarcodeFormat.AZTEC -> BarcodeType.AZTEC
        BarcodeFormat.PDF_417 -> BarcodeType.PDF_417
        BarcodeFormat.EAN_13, BarcodeFormat.UPC_A -> BarcodeType.EAN_13
        BarcodeFormat.CODE_128, BarcodeFormat.CODE_39 -> BarcodeType.CODE_128
        else -> null
    }
}
