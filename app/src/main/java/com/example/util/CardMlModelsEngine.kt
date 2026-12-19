package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Embedded On-Device LiteRT (2.3.0) Runtime for kryptID's 3 bundled neural models:
 *
 *  1. `models/deeplab_v3.tflite` (~2.7 MB)
 *     MobileNet-DeepLabV3 foreground segmentation (`[1, 257, 257, 3]` -> `[1, 257, 257, 21]`)
 *     Assists OpenCV quad/corner detection on busy backgrounds.
 *
 *  2. `models/efficientdet_lite0.tflite` (~4.4 MB)
 *     EfficientDet-Lite0 object & emblem detector (`[1, 320, 320, 3]` UINT8 -> 19,206 BiFPN anchors)
 *     Detects visual sub-regions/emblems/logos on warped cards.
 *
 *  3. `models/migan_fp16.tflite` (~16.3 MB)
 *     MI-GAN 512 Places2 mobile image inpainting (`[1, 4, 512, 512]` NCHW -> `[1, 3, 512, 512]` NCHW)
 *     Runs on LiteRT GPU (`Accelerator.GPU`, ~6-26 ms) with CPU fallback to seamlessly reconstruct
 *     card background gradients/artwork behind erased OCR text, EMV chip, and barcode masks.
 *
 * Follows LiteRT Android best practices:
 * - One shared process-wide `Environment`.
 * - Single dedicated background thread for create / infer / close (never on Android main thread).
 * - Staged asset files in `noBackupFilesDir` + versioned XNNPACK weight cache (`xnnPackFlags = 0x23`).
 * - Persistent `TensorBuffer` reuse + strict close ordering (buffers before model).
 */
object CardMlModelsEngine {

    private const val TAG = "CardMlModelsEngine"

    const val MODEL_DEEPLAB_ASSET = "models/deeplab_v3.tflite"
    const val MODEL_EFFICIENTDET_ASSET = "models/efficientdet_lite0.tflite"
    const val MODEL_MIGAN_ASSET = "models/migan_fp16.tflite"
    private const val MODEL_CACHE_VERSION = "v1"

    private const val DEEPLAB_SIZE = 257
    private const val DEEPLAB_CLASSES = 21
    private const val EFFDET_SIZE = 320
    private const val EFFDET_ANCHORS = 19206
    private const val EFFDET_CLASSES = 90
    private const val MIGAN_SIZE = 512

    data class MlDetectionBox(
        val normX: Float,
        val normY: Float,
        val normW: Float,
        val normH: Float,
        val classId: Int,
        val score: Float
    )

    data class MlRuntimeStatus(
        val miganActive: Boolean = false,
        val efficientDetActive: Boolean = false,
        val deepLabActive: Boolean = false,
        val miganBackend: String = "fallback"
    )

    @Volatile
    var lastStatus: MlRuntimeStatus = MlRuntimeStatus()
        private set

    // Dedicated single-thread executor required by LiteRT CompiledModel thread-affinity rules.
    private val mlDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "kryptid-litert-ml").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    private val sharedEnv: Environment? by lazy {
        runCatching { Environment.create() }
            .onFailure { Log.w(TAG, "LiteRT Environment unavailable (e.g. JVM test): ${it.message}") }
            .getOrNull()
    }

    private var miganRunner: MiGanInpaintRunner? = null
    private var effDetRunner: EfficientDetRunner? = null
    private var deepLabRunner: DeepLabSegmenterRunner? = null

    private fun stageModelAsset(context: Context, assetPath: String): File? {
        return runCatching {
            val flatName = assetPath.replace('/', '_')
            val staged = File(context.noBackupFilesDir, "$MODEL_CACHE_VERSION-$flatName")
            if (!staged.isFile || staged.length() == 0L) {
                context.noBackupFilesDir.listFiles()?.forEach { old ->
                    if (old.name.endsWith("-$flatName")) old.delete()
                }
                val tmp = File("${staged.path}.tmp")
                context.assets.open(assetPath).use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output) }
                }
                if (!tmp.renameTo(staged)) {
                    tmp.copyTo(staged, overwrite = true)
                    tmp.delete()
                }
            }
            staged
        }.onFailure {
            Log.w(TAG, "Failed staging model $assetPath: ${it.message}")
        }.getOrNull()
    }

    private fun buildCompiledOptions(
        context: Context,
        accelerator: Accelerator,
        cacheKey: String
    ): CompiledModel.Options {
        return CompiledModel.Options(accelerator).apply {
            if (accelerator == Accelerator.CPU) {
                val prefix = "$cacheKey-"
                val cache = File(context.codeCacheDir, "$prefix$MODEL_CACHE_VERSION.xnnpack_cache")
                context.codeCacheDir.listFiles()?.forEach { old ->
                    if (old.name.startsWith(prefix) && old.name.endsWith(".xnnpack_cache") && old != cache) {
                        old.delete()
                    }
                }
                cpuOptions = CompiledModel.CpuOptions(
                    numThreads = 4,
                    xnnPackFlags = 0x23,
                    xnnPackWeightCachePath = cache.path
                )
            }
        }
    }

    private fun toSoftwareArgb(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
        val scaled = if (src.width == targetW && src.height == targetH) {
            src
        } else {
            Bitmap.createScaledBitmap(src, targetW, targetH, true)
        }
        if (scaled.config == Bitmap.Config.ARGB_8888) return scaled
        val copy = scaled.copy(Bitmap.Config.ARGB_8888, false)
        if (scaled !== src) scaled.recycle()
        return copy
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 1. MI-GAN 512 FP16 ON-DEVICE INPAINTING (LiteRT GPU -> CPU fallback)
    // ─────────────────────────────────────────────────────────────────────────

    private class MiGanInpaintRunner(
        context: Context,
        env: Environment,
        val backendName: String,
        accelerator: Accelerator
    ) : AutoCloseable {
        private val model: CompiledModel
        private val inputs = mutableListOf<TensorBuffer>()
        private val outputs = mutableListOf<TensorBuffer>()

        init {
            val file = requireNotNull(stageModelAsset(context, MODEL_MIGAN_ASSET)) {
                "Unable to stage $MODEL_MIGAN_ASSET"
            }
            model = CompiledModel.create(
                file.path,
                buildCompiledOptions(context, accelerator, "migan_fp16"),
                env
            )
            try {
                inputs += model.createInputBuffers()
                outputs += model.createOutputBuffers()
                // Warm-up inference (compiles GPU shaders / validates ops)
                inputs[0].writeFloat(FloatArray(4 * MIGAN_SIZE * MIGAN_SIZE))
                model.run(inputs, outputs)
                outputs[0].readFloat()
            } catch (e: Throwable) {
                close()
                throw e
            }
        }

        /**
         * Runs MI-GAN 512x512 inpainting.
         * Input tensor: `[1, 4, 512, 512]` NCHW = `concat(mask - 0.5, rgb * mask)`
         * where `mask = 1f` (keep) and `0f` (erase), `rgb in [-1, 1]`.
         * Output tensor: `[1, 3, 512, 512]` NCHW in `[-1, 1]`.
         */
        fun inpaint512(src512: Bitmap, keepMask512: FloatArray): Bitmap {
            val n = MIGAN_SIZE * MIGAN_SIZE
            val px = IntArray(n)
            src512.getPixels(px, 0, MIGAN_SIZE, 0, 0, MIGAN_SIZE, MIGAN_SIZE)

            val inputTensor = FloatArray(4 * n)
            val ch1 = n
            val ch2 = 2 * n
            val ch3 = 3 * n
            for (i in 0 until n) {
                val keep = keepMask512[i]
                val p = px[i]
                val r = ((p ushr 16) and 0xFF) / 127.5f - 1f
                val g = ((p ushr 8) and 0xFF) / 127.5f - 1f
                val b = (p and 0xFF) / 127.5f - 1f
                inputTensor[i] = keep - 0.5f
                inputTensor[ch1 + i] = r * keep
                inputTensor[ch2 + i] = g * keep
                inputTensor[ch3 + i] = b * keep
            }

            inputs[0].writeFloat(inputTensor)
            model.run(inputs, outputs)
            val out = outputs[0].readFloat()

            val outPixels = IntArray(n)
            for (i in 0 until n) {
                val keep = keepMask512[i]
                val p = px[i]
                if (keep >= 0.99f) {
                    outPixels[i] = p
                } else {
                    val origR = ((p ushr 16) and 0xFF).toFloat()
                    val origG = ((p ushr 8) and 0xFF).toFloat()
                    val origB = (p and 0xFF).toFloat()
                    val genR = ((out[i] + 1f) * 127.5f).coerceIn(0f, 255f)
                    val genG = ((out[ch1 + i] + 1f) * 127.5f).coerceIn(0f, 255f)
                    val genB = ((out[ch2 + i] + 1f) * 127.5f).coerceIn(0f, 255f)
                    val r = (origR * keep + genR * (1f - keep)).toInt().coerceIn(0, 255)
                    val g = (origG * keep + genG * (1f - keep)).toInt().coerceIn(0, 255)
                    val b = (origB * keep + genB * (1f - keep)).toInt().coerceIn(0, 255)
                    outPixels[i] = Color.rgb(r, g, b)
                }
            }
            return Bitmap.createBitmap(outPixels, MIGAN_SIZE, MIGAN_SIZE, Bitmap.Config.ARGB_8888)
        }

        override fun close() {
            (inputs + outputs).forEach { runCatching { it.close() } }
            inputs.clear()
            outputs.clear()
            runCatching { model.close() }
        }
    }

    /**
     * Runs embedded MI-GAN 512 neural inpainting on the warped card and composites ONLY
     * the feathered masked regions back onto the full-resolution card bitmap so unmasked
     * areas preserve 100% original resolution. Returns null if LiteRT is unavailable.
     */
    suspend fun inpaintWithMiGan(
        context: Context,
        warpedCard: Bitmap,
        eraseMaskFullRes: BooleanArray
    ): Bitmap? = withContext(mlDispatcher) {
        val env = sharedEnv ?: return@withContext null
        val runner = miganRunner ?: run {
            val gpu = runCatching {
                MiGanInpaintRunner(context.applicationContext, env, "LiteRT GPU", Accelerator.GPU)
            }.onFailure {
                Log.i(TAG, "MI-GAN GPU init fell back to CPU: ${it.message}")
            }.getOrNull()
            val chosen = gpu ?: runCatching {
                MiGanInpaintRunner(context.applicationContext, env, "LiteRT CPU", Accelerator.CPU)
            }.onFailure {
                Log.w(TAG, "MI-GAN CPU init unavailable: ${it.message}")
            }.getOrNull()
            miganRunner = chosen
            chosen
        } ?: return@withContext null

        lastStatus = lastStatus.copy(miganActive = true, miganBackend = runner.backendName)

        runCatching {
            val w = warpedCard.width
            val h = warpedCard.height
            val src512 = toSoftwareArgb(warpedCard, MIGAN_SIZE, MIGAN_SIZE)

            // Build 512x512 binary keep mask (1 = keep, 0 = erase) with conservative max-pooling
            // so thin mask strokes never vanish when downsampling 1024x646 -> 512x512.
            val keepMask512 = FloatArray(MIGAN_SIZE * MIGAN_SIZE) { 1f }
            for (my in 0 until MIGAN_SIZE) {
                val y0 = (my * h) / MIGAN_SIZE
                val y1 = max(y0 + 1, ((my + 1) * h) / MIGAN_SIZE).coerceAtMost(h)
                for (mx in 0 until MIGAN_SIZE) {
                    val x0 = (mx * w) / MIGAN_SIZE
                    val x1 = max(x0 + 1, ((mx + 1) * w) / MIGAN_SIZE).coerceAtMost(w)
                    var erased = false
                    outer@ for (sy in y0 until y1) {
                        val row = sy * w
                        for (sx in x0 until x1) {
                            if (eraseMaskFullRes[row + sx]) {
                                erased = true
                                break@outer
                            }
                        }
                    }
                    if (erased) keepMask512[my * MIGAN_SIZE + mx] = 0f
                }
            }

            val inpainted512 = runner.inpaint512(src512, keepMask512)
            if (src512 !== warpedCard) src512.recycle()

            // Upscale generated 512x512 back to full 1024x646 and composite smoothly ONLY on masked regions
            val genFull = Bitmap.createScaledBitmap(inpainted512, w, h, true)
            inpainted512.recycle()

            val origPx = IntArray(w * h)
            val genPx = IntArray(w * h)
            val srcFullSoft = if (warpedCard.config == Bitmap.Config.ARGB_8888) warpedCard
            else warpedCard.copy(Bitmap.Config.ARGB_8888, false)
            srcFullSoft.getPixels(origPx, 0, w, 0, 0, w, h)
            genFull.getPixels(genPx, 0, w, 0, 0, w, h)
            if (srcFullSoft !== warpedCard) srcFullSoft.recycle()
            genFull.recycle()

            // Soft 2-pixel feather around mask boundaries for seamless blending
            val blend = FloatArray(w * h) { if (eraseMaskFullRes[it]) 1f else 0f }
            val feathered = FloatArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val idx = y * w + x
                    if (eraseMaskFullRes[idx]) {
                        feathered[idx] = 1f
                    } else {
                        var sum = 0f
                        var cnt = 0
                        for (dy in -2..2) {
                            val ny = (y + dy).coerceIn(0, h - 1)
                            for (dx in -2..2) {
                                val nx = (x + dx).coerceIn(0, w - 1)
                                sum += blend[ny * w + nx]
                                cnt++
                            }
                        }
                        feathered[idx] = (sum / cnt).coerceIn(0f, 1f)
                    }
                }
            }

            val outPx = IntArray(w * h)
            for (i in 0 until w * h) {
                val a = feathered[i]
                if (a <= 0.01f) {
                    outPx[i] = origPx[i]
                } else if (a >= 0.99f) {
                    outPx[i] = genPx[i]
                } else {
                    val op = origPx[i]
                    val gp = genPx[i]
                    val r = (((op ushr 16) and 0xFF) * (1f - a) + ((gp ushr 16) and 0xFF) * a).toInt()
                    val g = (((op ushr 8) and 0xFF) * (1f - a) + ((gp ushr 8) and 0xFF) * a).toInt()
                    val b = ((op and 0xFF) * (1f - a) + (gp and 0xFF) * a).toInt()
                    outPx[i] = Color.rgb(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
                }
            }
            Bitmap.createBitmap(outPx, w, h, Bitmap.Config.ARGB_8888)
        }.onFailure {
            Log.w(TAG, "MI-GAN inference error, falling back to harmonic inpainter: ${it.message}")
        }.getOrNull()
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 2. DEEPLAB-V3 MOBILENET SEGMENTATION (Card Foreground Mask for Quad Warp)
    // ─────────────────────────────────────────────────────────────────────────

    private class DeepLabSegmenterRunner(
        context: Context,
        env: Environment,
        accelerator: Accelerator
    ) : AutoCloseable {
        private val model: CompiledModel
        private val inputs = mutableListOf<TensorBuffer>()
        private val outputs = mutableListOf<TensorBuffer>()

        init {
            val file = requireNotNull(stageModelAsset(context, MODEL_DEEPLAB_ASSET)) {
                "Unable to stage $MODEL_DEEPLAB_ASSET"
            }
            model = CompiledModel.create(
                file.path,
                buildCompiledOptions(context, accelerator, "deeplab_v3"),
                env
            )
            try {
                inputs += model.createInputBuffers()
                outputs += model.createOutputBuffers()
                inputs[0].writeFloat(FloatArray(DEEPLAB_SIZE * DEEPLAB_SIZE * 3))
                model.run(inputs, outputs)
                outputs[0].readFloat()
            } catch (e: Throwable) {
                close()
                throw e
            }
        }

        fun segmentForeground(src: Bitmap): FloatArray {
            val scaled = toSoftwareArgb(src, DEEPLAB_SIZE, DEEPLAB_SIZE)
            val n = DEEPLAB_SIZE * DEEPLAB_SIZE
            val px = IntArray(n)
            scaled.getPixels(px, 0, DEEPLAB_SIZE, 0, 0, DEEPLAB_SIZE, DEEPLAB_SIZE)
            if (scaled !== src) scaled.recycle()

            val inp = FloatArray(n * 3)
            for (i in 0 until n) {
                val p = px[i]
                inp[i * 3] = (((p ushr 16) and 0xFF) - 127.5f) / 127.5f
                inp[i * 3 + 1] = (((p ushr 8) and 0xFF) - 127.5f) / 127.5f
                inp[i * 3 + 2] = ((p and 0xFF) - 127.5f) / 127.5f
            }
            inputs[0].writeFloat(inp)
            model.run(inputs, outputs)
            val logits = outputs[0].readFloat()

            val fgProb = FloatArray(n)
            for (i in 0 until n) {
                val base = i * DEEPLAB_CLASSES
                val bgLogit = logits[base]
                var maxFg = -1e9f
                for (c in 1 until DEEPLAB_CLASSES) {
                    val v = logits[base + c]
                    if (v > maxFg) maxFg = v
                }
                // Sigmoid of (maxFg - bgLogit) gives smooth foreground object confidence [0..1]
                val diff = (maxFg - bgLogit).coerceIn(-12f, 12f)
                fgProb[i] = 1f / (1f + exp(-diff))
            }
            return fgProb
        }

        override fun close() {
            (inputs + outputs).forEach { runCatching { it.close() } }
            inputs.clear()
            outputs.clear()
            runCatching { model.close() }
        }
    }

    /**
     * Runs bundled MobileNet-DeepLabV3 (`deeplab_v3.tflite`) to produce a 257x257 foreground
     * mask (`FloatArray`, values 0..1) that helps separate the physical card from cluttered backgrounds.
     */
    suspend fun segmentCardMask(context: Context, source: Bitmap): Pair<Int, FloatArray>? =
        withContext(mlDispatcher) {
            val env = sharedEnv ?: return@withContext null
            val runner = deepLabRunner ?: run {
                val cpu = runCatching {
                    DeepLabSegmenterRunner(context.applicationContext, env, Accelerator.CPU)
                }.onFailure {
                    Log.w(TAG, "DeepLabV3 init unavailable: ${it.message}")
                }.getOrNull()
                deepLabRunner = cpu
                cpu
            } ?: return@withContext null

            lastStatus = lastStatus.copy(deepLabActive = true)
            runCatching {
                DEEPLAB_SIZE to runner.segmentForeground(source)
            }.onFailure {
                Log.w(TAG, "DeepLabV3 inference error: ${it.message}")
            }.getOrNull()
        }

    // ─────────────────────────────────────────────────────────────────────────
    // 3. EFFICIENTDET-LITE0 OBJECT & EMBLEM DETECTOR (19,206 BiFPN Anchors)
    // ─────────────────────────────────────────────────────────────────────────

    private class EfficientDetRunner(
        context: Context,
        env: Environment,
        accelerator: Accelerator
    ) : AutoCloseable {
        private val model: CompiledModel
        private val inputs = mutableListOf<TensorBuffer>()
        private val outputs = mutableListOf<TensorBuffer>()

        // Precomputed 5-level BiFPN anchors [yCenter, xCenter, height, width] in normalized [0..1]
        private val anchorYc = FloatArray(EFFDET_ANCHORS)
        private val anchorXc = FloatArray(EFFDET_ANCHORS)
        private val anchorH = FloatArray(EFFDET_ANCHORS)
        private val anchorW = FloatArray(EFFDET_ANCHORS)

        init {
            buildBiFpnAnchors()
            val file = requireNotNull(stageModelAsset(context, MODEL_EFFICIENTDET_ASSET)) {
                "Unable to stage $MODEL_EFFICIENTDET_ASSET"
            }
            model = CompiledModel.create(
                file.path,
                buildCompiledOptions(context, accelerator, "efficientdet_lite0"),
                env
            )
            try {
                inputs += model.createInputBuffers()
                outputs += model.createOutputBuffers()
                inputs[0].writeInt8(ByteArray(EFFDET_SIZE * EFFDET_SIZE * 3))
                model.run(inputs, outputs)
                outputs.forEach { it.readFloat() }
            } catch (e: Throwable) {
                close()
                throw e
            }
        }

        private fun buildBiFpnAnchors() {
            val strides = intArrayOf(8, 16, 32, 64, 128)
            val grids = intArrayOf(40, 20, 10, 5, 3)
            val octaveScales = floatArrayOf(1.0f, 2.0.pow(1.0 / 3.0).toFloat(), 2.0.pow(2.0 / 3.0).toFloat())
            val aspectRatios = floatArrayOf(1.0f, 2.0f, 0.5f)
            val anchorScale = 4.0f

            var idx = 0
            for (level in strides.indices) {
                val stride = strides[level].toFloat()
                val g = grids[level]
                val baseSize = anchorScale * stride / EFFDET_SIZE.toFloat()
                for (gy in 0 until g) {
                    val yc = ((gy + 0.5f) * stride / EFFDET_SIZE.toFloat()).coerceIn(0f, 1f)
                    for (gx in 0 until g) {
                        val xc = ((gx + 0.5f) * stride / EFFDET_SIZE.toFloat()).coerceIn(0f, 1f)
                        for (sc in octaveScales) {
                            for (ar in aspectRatios) {
                                val arSqrt = sqrt(ar)
                                anchorYc[idx] = yc
                                anchorXc[idx] = xc
                                anchorH[idx] = baseSize * sc / arSqrt
                                anchorW[idx] = baseSize * sc * arSqrt
                                idx++
                            }
                        }
                    }
                }
            }
        }

        fun detect(src: Bitmap, scoreThreshold: Float = 0.24f, maxResults: Int = 12): List<MlDetectionBox> {
            val scaled = toSoftwareArgb(src, EFFDET_SIZE, EFFDET_SIZE)
            val n = EFFDET_SIZE * EFFDET_SIZE
            val px = IntArray(n)
            scaled.getPixels(px, 0, EFFDET_SIZE, 0, 0, EFFDET_SIZE, EFFDET_SIZE)
            if (scaled !== src) scaled.recycle()

            val bytes = ByteArray(n * 3)
            for (i in 0 until n) {
                val p = px[i]
                bytes[i * 3] = ((p ushr 16) and 0xFF).toByte()
                bytes[i * 3 + 1] = ((p ushr 8) and 0xFF).toByte()
                bytes[i * 3 + 2] = (p and 0xFF).toByte()
            }
            inputs[0].writeInt8(bytes)
            model.run(inputs, outputs)

            val out0 = outputs[0].readFloat()
            val out1 = if (outputs.size > 1) outputs[1].readFloat() else return emptyList()
            val (scoresRaw, boxesRaw) = if (out0.size == EFFDET_ANCHORS * EFFDET_CLASSES) {
                out0 to out1
            } else {
                out1 to out0
            }
            if (scoresRaw.size < EFFDET_ANCHORS * EFFDET_CLASSES || boxesRaw.size < EFFDET_ANCHORS * 4) {
                return emptyList()
            }

            // Convert score threshold to logit threshold to skip 99.9% of anchors quickly
            val logitThreshold = kotlin.math.ln(scoreThreshold / (1f - scoreThreshold))
            val candidates = ArrayList<MlDetectionBox>(32)

            for (a in 0 until EFFDET_ANCHORS) {
                val sBase = a * EFFDET_CLASSES
                var bestLogit = logitThreshold
                var bestCls = -1
                for (c in 0 until EFFDET_CLASSES) {
                    val v = scoresRaw[sBase + c]
                    if (v > bestLogit) {
                        bestLogit = v
                        bestCls = c
                    }
                }
                if (bestCls < 0) continue

                val prob = 1f / (1f + exp(-bestLogit.coerceIn(-12f, 12f)))
                val bBase = a * 4
                val ty = boxesRaw[bBase]
                val tx = boxesRaw[bBase + 1]
                val th = boxesRaw[bBase + 2].coerceIn(-4f, 4f)
                val tw = boxesRaw[bBase + 3].coerceIn(-4f, 4f)

                val yc = ty * anchorH[a] + anchorYc[a]
                val xc = tx * anchorW[a] + anchorXc[a]
                val h = exp(th) * anchorH[a]
                val w = exp(tw) * anchorW[a]

                val x0 = (xc - w * 0.5f).coerceIn(0f, 0.98f)
                val y0 = (yc - h * 0.5f).coerceIn(0f, 0.98f)
                val bw = min(w, 1f - x0)
                val bh = min(h, 1f - y0)
                if (bw > 0.02f && bh > 0.02f && bw * bh < 0.85f) {
                    candidates += MlDetectionBox(x0, y0, bw, bh, bestCls, prob)
                }
            }

            // Greedy IoU NMS
            candidates.sortByDescending { it.score }
            val kept = ArrayList<MlDetectionBox>(maxResults)
            for (cand in candidates) {
                if (kept.size >= maxResults) break
                val overlaps = kept.any { iou(it, cand) > 0.45f }
                if (!overlaps) kept += cand
            }
            return kept
        }

        private fun iou(a: MlDetectionBox, b: MlDetectionBox): Float {
            val ix0 = max(a.normX, b.normX)
            val iy0 = max(a.normY, b.normY)
            val ix1 = min(a.normX + a.normW, b.normX + b.normW)
            val iy1 = min(a.normY + a.normH, b.normY + b.normH)
            val inter = max(0f, ix1 - ix0) * max(0f, iy1 - iy0)
            if (inter <= 0f) return 0f
            val union = a.normW * a.normH + b.normW * b.normH - inter
            return if (union > 1e-6f) inter / union else 0f
        }

        override fun close() {
            (inputs + outputs).forEach { runCatching { it.close() } }
            inputs.clear()
            outputs.clear()
            runCatching { model.close() }
        }
    }

    /**
     * Runs bundled EfficientDet-Lite0 (`efficientdet_lite0.tflite`) on the warped card to detect
     * salient visual regions/objects/emblems with normalized bounding boxes.
     */
    suspend fun detectObjectsWithEfficientDet(
        context: Context,
        warpedCard: Bitmap
    ): List<MlDetectionBox> = withContext(mlDispatcher) {
        val env = sharedEnv ?: return@withContext emptyList()
        val runner = effDetRunner ?: run {
            val cpu = runCatching {
                EfficientDetRunner(context.applicationContext, env, Accelerator.CPU)
            }.onFailure {
                Log.w(TAG, "EfficientDet-Lite0 init unavailable: ${it.message}")
            }.getOrNull()
            effDetRunner = cpu
            cpu
        } ?: return@withContext emptyList()

        lastStatus = lastStatus.copy(efficientDetActive = true)
        runCatching {
            runner.detect(warpedCard)
        }.onFailure {
            Log.w(TAG, "EfficientDet-Lite0 inference error: ${it.message}")
        }.getOrDefault(emptyList())
    }

    /**
     * Frees model workspaces when scanning finishes (re-load is ~20ms from XNNPACK cache).
     */
    suspend fun releaseIdleModels() = withContext(mlDispatcher) {
        runCatching { miganRunner?.close() }
        runCatching { effDetRunner?.close() }
        runCatching { deepLabRunner?.close() }
        miganRunner = null
        effDetRunner = null
        deepLabRunner = null
    }
}
