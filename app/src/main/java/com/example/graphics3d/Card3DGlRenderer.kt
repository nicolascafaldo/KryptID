package com.example.graphics3d

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.util.Log
import android.view.TextureView
import com.example.data.model.AnchorKind
import com.example.data.model.AssetDesignCatalog
import com.example.data.model.AssetType
import com.example.data.model.BarcodeType
import com.example.data.model.WalletPass
import com.example.util.CardSymbolExtractor
import com.example.util.PresetSymbolGlyphs
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "Card3DGlRenderer"

/**
 * Transform & state of one 3D hardware asset (Card, Chip, Tag, or Coin) in the OpenGL ES scene.
 */
data class Card3DInstanceState(
    val pass: WalletPass,
    val isArmed: Boolean = false,
    val posX: Float = 0f,
    val posY: Float = 0f,
    val posZ: Float = 0f,
    val rotation: Quat3D = Quat3D.IDENTITY,
    val scale: Float = 1f,
    val focusZoom: Float = 1f,
    val alpha: Float = 1f
)

/**
 * Hardware-accelerated OpenGL ES 2.0/3.0 PBR-inspired 3D Asset Engine hosted inside a transparent TextureView.
 *
 * Renders:
 * - All 40 real 3D form-factor chassis meshes (10 Card, 10 Chip + pins, 10 Tag + eyelet, 10 Coin + reeds)
 * - Wavefront .obj 3D EMV chip & magstripe models (for cards that have them)
 * - Real physically raised 3D polygonal meshes for ALL words, numbers, freehand drawings, symbols, and QR codes!
 */
class Card3DTextureView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {

    @Volatile
    private var sceneInstances: List<Card3DInstanceState> = emptyList()

    @Volatile
    private var fitHalfWidth: Float = 0.98f

    @Volatile
    private var fitHalfHeight: Float = 0.68f

    private var renderThread: GlRenderThread? = null

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    fun updateScene(
        instances: List<Card3DInstanceState>,
        fitHalfW: Float = 0.98f,
        fitHalfH: Float = 0.68f
    ) {
        sceneInstances = instances
        fitHalfWidth = fitHalfW
        fitHalfHeight = fitHalfH
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        stopThread()
        renderThread = GlRenderThread(context.applicationContext, surface, width, height).also {
            it.start()
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        renderThread?.updateViewport(width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        stopThread()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    private fun stopThread() {
        renderThread?.requestExit()
        runCatching { renderThread?.join(400L) }
        renderThread = null
    }

    private inner class GlRenderThread(
        private val appContext: Context,
        private val surfaceTexture: SurfaceTexture,
        @Volatile private var viewportW: Int,
        @Volatile private var viewportH: Int
    ) : Thread("kryptID-GL3D") {

        private val running = AtomicBoolean(true)

        private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

        private var programId = 0
        private var aPos = 0
        private var aNormal = 0
        private var aUv = 0
        private var uMvp = 0
        private var uModel = 0
        private var uUseTexture = 0
        private var uUseNormalMap = 0
        private var uUsePbrMap = 0
        private var uBaseColor = 0
        private var uAlbedoTex = 0
        private var uNormalTex = 0
        private var uPbrTex = 0
        private var uSpecularStrength = 0
        private var uShininess = 0
        private var uAlpha = 0
        private var uCameraPos = 0
        private var uFaceNormalSign = 0

        // Dynamically cached 40 form-factor 3D chassis buffers
        private val chassisCache = HashMap<String, ChassisBuffers>()
        private var chipMeshBuf: GpuMesh? = null
        private var magstripeMeshBuf: GpuMesh? = null
        private var chipAlbedoTex = 0
        private var chipNormalTex = 0

        // Per-pass cached GPU assets (textures + dynamic 3D raised text, freehand, symbol & QR meshes)
        private val passCache = LinkedHashMap<String, CachedPassGpuAssets>()

        private val projMatrix = FloatArray(16)
        private val viewMatrix = FloatArray(16)
        private val modelMatrix = FloatArray(16)
        private val rotMatrix = FloatArray(16)
        private val tempMatrix = FloatArray(16)
        private val mvpMatrix = FloatArray(16)

        fun updateViewport(w: Int, h: Int) {
            viewportW = w
            viewportH = h
        }

        fun requestExit() {
            running.set(false)
        }

        override fun run() {
            if (!initEgl()) return
            try {
                initGlResources()
                while (running.get()) {
                    val frameStart = System.nanoTime()
                    renderFrame()
                    EGL14.eglSwapBuffers(eglDisplay, eglSurface)
                    val elapsedMs = (System.nanoTime() - frameStart) / 1_000_000L
                    val sleepMs = (16L - elapsedMs).coerceIn(1L, 16L)
                    sleep(sleepMs)
                }
            } catch (_: InterruptedException) {
                // Clean exit
            } catch (e: Exception) {
                Log.e(TAG, "GL3D render loop error", e)
            } finally {
                releaseGlResources()
                releaseEgl()
            }
        }

        private fun initEgl(): Boolean {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false
            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false

            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            val attribs24 = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 24,
                EGL14.EGL_NONE
            )
            var ok = EGL14.eglChooseConfig(eglDisplay, attribs24, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0
            if (!ok) {
                val attribs16 = intArrayOf(
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_DEPTH_SIZE, 16,
                    EGL14.EGL_NONE
                )
                ok = EGL14.eglChooseConfig(eglDisplay, attribs16, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0
            }
            val config = configs[0] ?: return false

            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) return false

            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, config, surfaceTexture, intArrayOf(EGL14.EGL_NONE), 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) return false

            return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
        }

        private fun initGlResources() {
            programId = createShaderProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            aPos = GLES20.glGetAttribLocation(programId, "aPosition")
            aNormal = GLES20.glGetAttribLocation(programId, "aNormal")
            aUv = GLES20.glGetAttribLocation(programId, "aUv")
            uMvp = GLES20.glGetUniformLocation(programId, "uMvpMatrix")
            uModel = GLES20.glGetUniformLocation(programId, "uModelMatrix")
            uUseTexture = GLES20.glGetUniformLocation(programId, "uUseTexture")
            uUseNormalMap = GLES20.glGetUniformLocation(programId, "uUseNormalMap")
            uUsePbrMap = GLES20.glGetUniformLocation(programId, "uUsePbrMap")
            uBaseColor = GLES20.glGetUniformLocation(programId, "uBaseColor")
            uAlbedoTex = GLES20.glGetUniformLocation(programId, "uAlbedoTex")
            uNormalTex = GLES20.glGetUniformLocation(programId, "uNormalTex")
            uPbrTex = GLES20.glGetUniformLocation(programId, "uPbrTex")
            uSpecularStrength = GLES20.glGetUniformLocation(programId, "uSpecularStrength")
            uShininess = GLES20.glGetUniformLocation(programId, "uShininess")
            uAlpha = GLES20.glGetUniformLocation(programId, "uAlpha")
            uCameraPos = GLES20.glGetUniformLocation(programId, "uCameraPos")
            uFaceNormalSign = GLES20.glGetUniformLocation(programId, "uFaceNormalSign")

            chipMeshBuf = ObjMeshLoader.loadFromAssets(appContext, "models/emv_chip.obj")?.let(GpuMesh::from)
            magstripeMeshBuf = ObjMeshLoader.loadFromAssets(appContext, "models/magstripe.obj")?.let(GpuMesh::from)

            val (chipAlbBmp, chipNrmBmp) = Card3DTextureGenerator.generateEmvChipTexture()
            chipAlbedoTex = uploadTexture(chipAlbBmp)
            chipNormalTex = uploadTexture(chipNrmBmp)
            chipAlbBmp.recycle()
            chipNrmBmp.recycle()

            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthFunc(GLES20.GL_LEQUAL)
            GLES20.glEnable(GLES20.GL_CULL_FACE)
            GLES20.glCullFace(GLES20.GL_BACK)
            GLES20.glFrontFace(GLES20.GL_CCW)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        }

        private fun getOrBuildChassis(assetType: AssetType, formFactorIndex: Int): ChassisBuffers {
            val key = "${assetType.name}_${formFactorIndex.coerceIn(0, 9)}"
            return chassisCache.getOrPut(key) {
                val raw = Card3DMeshAssets.buildChassisMeshes(assetType, formFactorIndex)
                ChassisBuffers(
                    halfW = raw.halfW,
                    halfH = raw.halfH,
                    halfD = raw.halfD,
                    frontCap = GpuMesh.from(raw.frontCap),
                    backCap = GpuMesh.from(raw.backCap),
                    frontBevel = GpuMesh.from(raw.frontBevel),
                    backBevel = GpuMesh.from(raw.backBevel),
                    edgeTopLip = GpuMesh.from(raw.edgeTopLip),
                    edgeAccentCore = GpuMesh.from(raw.edgeAccentCore),
                    edgeBottomChassis = GpuMesh.from(raw.edgeBottomChassis),
                    hardwareDetail = raw.hardwareDetail?.let(GpuMesh::from),
                    hardwareDetailMetallic = raw.hardwareDetailMetallic
                )
            }
        }

        private fun renderFrame() {
            val w = viewportW.coerceAtLeast(1)
            val h = viewportH.coerceAtLeast(1)
            GLES20.glViewport(0, 0, w, h)
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

            val instances = sceneInstances
            if (instances.isEmpty()) return

            val aspect = w.toFloat() / h.toFloat()
            val tanHalfFovY = 0.3057307f
            val camForW = fitHalfWidth / (tanHalfFovY * aspect.coerceAtLeast(0.25f))
            val camForH = fitHalfHeight / tanHalfFovY
            val camZ = maxOf(camForW, camForH).coerceIn(2.0f, 12.0f)

            Matrix.perspectiveM(projMatrix, 0, 34f, aspect, 0.25f, 30f)
            Matrix.setLookAtM(viewMatrix, 0, 0f, 0f, camZ, 0f, 0f, 0f, 0f, 1f, 0f)

            GLES20.glUseProgram(programId)
            GLES20.glUniform3f(uCameraPos, 0f, 0f, camZ)

            val sorted = instances.sortedBy { it.posZ }
            for (inst in sorted) {
                if (inst.alpha <= 0.01f) continue
                val chassis = getOrBuildChassis(inst.pass.assetType, inst.pass.formFactorIndex)
                val assets = getOrBuildPassAssets(inst.pass, inst.isArmed)

                // Exact viewport-aware projection bounds check: guarantees tapped & zoomed cards/keys NEVER clip on ANY phone screen!
                val depthToFront = (camZ - (inst.posZ + chassis.halfD * inst.scale)).coerceAtLeast(0.8f)
                val visibleHalfH = depthToFront * tanHalfFovY
                val visibleHalfW = visibleHalfH * aspect
                val extraHw = if (inst.pass.assetType == AssetType.CHIP) 0.020f else 0.014f
                val extraHh = if (inst.pass.assetType == AssetType.TAG) 0.072f else 0.020f
                val maxFitScaleW = (visibleHalfW * 0.92f) / (chassis.halfW + extraHw).coerceAtLeast(0.20f)
                val maxFitScaleH = (visibleHalfH * 0.86f) / (chassis.halfH + extraHh).coerceAtLeast(0.20f)
                val maxSafeScreenScale = minOf(maxFitScaleW, maxFitScaleH)

                val desiredScale = inst.scale * inst.focusZoom
                val effectiveScale = if (inst.focusZoom > 1.001f) {
                    // Smoothly zoom up to the exact screen-safe maximum without ever clipping left/right/top/bottom
                    val zoomT = ((inst.focusZoom - 1f) / 0.34f).coerceIn(0f, 1f)
                    val targetFocusedScale = minOf(desiredScale, maxSafeScreenScale)
                    inst.scale + (targetFocusedScale - inst.scale) * zoomT
                } else {
                    minOf(desiredScale, maxSafeScreenScale)
                }

                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, inst.posX, inst.posY, inst.posZ)
                inst.rotation.toRotationMatrix4x4(rotMatrix)
                Matrix.multiplyMM(tempMatrix, 0, modelMatrix, 0, rotMatrix, 0)
                System.arraycopy(tempMatrix, 0, modelMatrix, 0, 16)
                Matrix.scaleM(modelMatrix, 0, effectiveScale, effectiveScale, effectiveScale)

                Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, modelMatrix, 0)
                Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, tempMatrix, 0)

                GLES20.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
                GLES20.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
                GLES20.glUniform1f(uAlpha, inst.alpha)

                // 1. Textured, Normal-Mapped & PBR Metallic/Roughness Front Face (+Z)
                drawTexturedMesh(
                    mesh = chassis.frontCap,
                    albedoTex = assets.frontAlbedoTex,
                    normalTex = assets.frontNormalTex,
                    pbrTex = assets.frontPbrTex,
                    specular = assets.specularStrength,
                    shininess = assets.shininess,
                    normalSign = 1f
                )

                // 2. Textured, Normal-Mapped & PBR Metallic/Roughness Back Face (-Z)
                drawTexturedMesh(
                    mesh = chassis.backCap,
                    albedoTex = assets.backAlbedoTex,
                    normalTex = assets.backNormalTex,
                    pbrTex = assets.backPbrTex,
                    specular = (assets.specularStrength * 0.90f).coerceAtLeast(0.24f),
                    shininess = (assets.shininess * 0.90f).coerceAtLeast(18f),
                    normalSign = -1f
                )

                // 3. 45° Chamfered Glossy Bevel Rings
                val bevelColor = if (inst.isArmed) floatArrayOf(1.0f, 0.23f, 0.0f) else assets.inkColor
                drawSolidMesh(chassis.frontBevel, bevelColor, specular = 0.80f, shininess = 68f)
                drawSolidMesh(chassis.backBevel, bevelColor, specular = 0.74f, shininess = 60f)

                // 4. 3-Layer Machined Solid 3D Side Walls
                drawSolidMesh(chassis.edgeTopLip, assets.slabWallColor, specular = 0.48f, shininess = 32f)
                drawSolidMesh(chassis.edgeAccentCore, assets.accentColor, specular = 0.68f, shininess = 52f)
                drawSolidMesh(chassis.edgeBottomChassis, floatArrayOf(0.09f, 0.10f, 0.13f), specular = 0.36f, shininess = 24f)

                // 5. Form-Factor 3D Hardware Detail (Card grip ribs / Chip IC pins / Tag eyelet / Coin reeds)
                chassis.hardwareDetail?.let { hwMesh ->
                    val hwColor = if (chassis.hardwareDetailMetallic) {
                        floatArrayOf(0.84f, 0.81f, 0.72f)
                    } else {
                        floatArrayOf(0.05f, 0.06f, 0.08f)
                    }
                    drawSolidMesh(
                        hwMesh,
                        hwColor,
                        specular = if (chassis.hardwareDetailMetallic) 0.96f else 0.52f,
                        shininess = if (chassis.hardwareDetailMetallic) 92f else 38f
                    )
                }

                // 6. Optional Real 3D .obj EMV Smart Chip (dynamically anchored to detected EMV chip box!)
                if (inst.pass.assetType == AssetType.CARD && inst.pass.hasChip) {
                    chipMeshBuf?.let { chip ->
                        val chipAnchor = inst.pass.frontAnchors.firstOrNull { it.kind == AnchorKind.EMV_CHIP }
                        val chipX = if (chipAnchor != null && inst.pass.formFactorIndex != 3) {
                            (((chipAnchor.normX + chipAnchor.normW * 0.5f) * 2f - 1f) * chassis.halfW)
                                .coerceIn(-chassis.halfW * 0.78f, -chassis.halfW * 0.22f)
                        } else if (inst.pass.formFactorIndex == 3) {
                            -chassis.halfW * 0.50f
                        } else {
                            -chassis.halfW * 0.65f
                        }
                        val chipY = if (chipAnchor != null && inst.pass.formFactorIndex != 3) {
                            ((1f - (chipAnchor.normY + chipAnchor.normH * 0.5f) * 2f) * chassis.halfH)
                                .coerceIn(-chassis.halfH * 0.25f, chassis.halfH * 0.42f)
                        } else if (inst.pass.formFactorIndex == 3) {
                            chassis.halfH * 0.12f
                        } else {
                            chassis.halfH * 0.14f
                        }
                        val chipModel = FloatArray(16)
                        val chipTemp = FloatArray(16)
                        val chipMvp = FloatArray(16)
                        Matrix.translateM(chipModel, 0, modelMatrix, 0, chipX, chipY, chassis.halfD - 0.001f)
                        Matrix.multiplyMM(chipTemp, 0, viewMatrix, 0, chipModel, 0)
                        Matrix.multiplyMM(chipMvp, 0, projMatrix, 0, chipTemp, 0)
                        GLES20.glUniformMatrix4fv(uModel, 1, false, chipModel, 0)
                        GLES20.glUniformMatrix4fv(uMvp, 1, false, chipMvp, 0)
                        drawTexturedMesh(
                            mesh = chip,
                            albedoTex = chipAlbedoTex,
                            normalTex = chipNormalTex,
                            pbrTex = 0,
                            specular = 0.96f,
                            shininess = 104f,
                            normalSign = 1f
                        )
                        GLES20.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
                        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
                    }
                }

                // 7. Optional Real 3D .obj Back Magnetic Stripe (Landscape Cards only)
                if (inst.pass.assetType == AssetType.CARD && inst.pass.formFactorIndex != 3 && inst.pass.hasMagstripe) {
                    magstripeMeshBuf?.let { mag ->
                        val scaleX = chassis.halfW / Card3DMeshAssets.CARD_HALF_W
                        val magModel = FloatArray(16)
                        val magTemp = FloatArray(16)
                        val magMvp = FloatArray(16)
                        Matrix.translateM(magModel, 0, modelMatrix, 0, 0f, 0f, -chassis.halfD + 0.001f)
                        Matrix.scaleM(magModel, 0, scaleX * 0.96f, 1f, 1f)
                        Matrix.multiplyMM(magTemp, 0, viewMatrix, 0, magModel, 0)
                        Matrix.multiplyMM(magMvp, 0, projMatrix, 0, magTemp, 0)
                        GLES20.glUniformMatrix4fv(uModel, 1, false, magModel, 0)
                        GLES20.glUniformMatrix4fv(uMvp, 1, false, magMvp, 0)
                        drawSolidMesh(mag, floatArrayOf(0.06f, 0.07f, 0.09f), specular = 0.92f, shininess = 88f)
                        GLES20.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
                        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
                    }
                }

                // 8. Refined Low-Profile Tactile 3D Raised Front & Back Words & Numbers!
                assets.frontTextMesh?.let { txt ->
                    drawSolidMesh(txt, assets.inkColor, specular = 0.84f, shininess = 72f)
                }
                assets.backTextMesh?.let { txt ->
                    drawSolidMesh(txt, assets.inkColor, specular = 0.78f, shininess = 64f)
                }

                // 9. Real Physically Raised 3D Extruded Freehand User Drawings (Front & Back)!
                assets.frontFreehandPrimaryMesh?.let { fh ->
                    drawSolidMesh(fh, assets.inkColor, specular = 0.78f, shininess = 62f)
                }
                assets.frontFreehandAccentMesh?.let { fh ->
                    drawSolidMesh(fh, assets.accentColor, specular = 0.86f, shininess = 74f)
                }
                assets.backFreehandPrimaryMesh?.let { fh ->
                    drawSolidMesh(fh, assets.inkColor, specular = 0.74f, shininess = 58f)
                }
                assets.backFreehandAccentMesh?.let { fh ->
                    drawSolidMesh(fh, assets.accentColor, specular = 0.84f, shininess = 72f)
                }

                // 10. Real 3D Extruded Custom or Preset Symbol Mesh!
                assets.symbolPrimaryMesh?.let { sym ->
                    drawSolidMesh(sym, assets.inkColor, specular = 0.74f, shininess = 58f)
                }
                assets.symbolAccentMesh?.let { symAcc ->
                    drawSolidMesh(symAcc, assets.accentColor, specular = 0.86f, shininess = 74f)
                }

                // 11. Real 3D Extruded Front & Back 2D Code Meshes (QR, Data Matrix, Aztec) in crisp scan-grade black!
                val barcodeInk = floatArrayOf(0.05f, 0.06f, 0.09f)
                assets.frontQrMesh?.let { qr ->
                    drawSolidMesh(qr, barcodeInk, specular = 0.42f, shininess = 32f)
                }
                assets.backQrMesh?.let { qr ->
                    drawSolidMesh(qr, barcodeInk, specular = 0.42f, shininess = 32f)
                }
            }
        }

        private fun getOrBuildPassAssets(pass: WalletPass, isArmed: Boolean): CachedPassGpuAssets {
            val sig = buildString {
                append(pass.id).append('|').append(pass.title).append('|').append(pass.issuer).append('|')
                append(pass.subtitle).append('|').append(pass.primaryHex).append('|').append(pass.secondaryHex).append('|')
                append(pass.accentHex).append('|').append(pass.colorLayout.name).append('|').append(pass.skinStyle.name).append('|')
                append(pass.assetType.name).append('|').append(pass.formFactorIndex).append('|').append(pass.styleId).append('|')
                append(pass.patternMotif.name).append('|').append(pass.fontStyle.name).append('|').append(pass.language.name).append('|')
                append(pass.presetSymbolId).append('|').append(pass.customFrontText).append('|').append(pass.customBackText).append('|')
                append(pass.frontFreehandData.hashCode()).append('|').append(pass.backFreehandData.hashCode()).append('|')
                append(pass.keyAlgorithm).append('|').append(pass.keyHashHex).append('|')
                append(pass.hasChip).append('|').append(pass.hasMagstripe).append('|').append(pass.isNfcEnabled).append('|')
                append(pass.atc).append('|').append(pass.barcodeType.name).append('|').append(pass.barcodeValue).append('|')
                append(pass.backBarcodeType.name).append('|').append(pass.backBarcodeValue).append('|')
                append(pass.customSymbolData.hashCode()).append('|')
                append((pass.symbolPosX * 100f).toInt()).append('|')
                append((pass.symbolPosY * 100f).toInt()).append('|')
                append((pass.symbolScale * 100f).toInt()).append('|')
                append(pass.notes).append('|').append(pass.backNotes).append('|')
                append(pass.dbRibbonStyle).append('|').append(pass.dbIssuerPlacement).append('|').append(pass.dbSymbolStyle).append('|')
                append(pass.frontArtworkPath).append('|').append(pass.backArtworkPath).append('|')
                append(pass.useInpaintedArtwork).append('|').append(pass.detectedNetwork).append('|')
                append(pass.frontTextBlocks.hashCode()).append('|').append(pass.backTextBlocks.hashCode()).append('|')
                append(pass.frontAnchors.hashCode()).append('|').append(pass.backAnchors.hashCode()).append('|')
                append(pass.fields.hashCode()).append('|').append(pass.category.name).append('|').append(isArmed)
            }
            val existing = passCache[pass.id]
            if (existing != null && existing.signature == sig) {
                return existing
            }
            existing?.release()

            val form = AssetDesignCatalog.formFactorFor(pass.assetType, pass.formFactorIndex)
            val hw = form.halfWidth
            val hh = form.halfHeight
            val hd = form.halfDepth

            val bundle = Card3DTextureGenerator.generateCardTextures(appContext, pass, isArmed)
            val fAlb = uploadTexture(bundle.frontAlbedo)
            val fNrm = uploadTexture(bundle.frontNormal)
            val fPbr = uploadTexture(bundle.frontPbr)
            val bAlb = uploadTexture(bundle.backAlbedo)
            val bNrm = uploadTexture(bundle.backNormal)
            val bPbr = uploadTexture(bundle.backPbr)
            bundle.frontAlbedo.recycle()
            bundle.frontNormal.recycle()
            bundle.frontPbr.recycle()
            bundle.backAlbedo.recycle()
            bundle.backNormal.recycle()
            bundle.backPbr.recycle()

            // Refined tactile low-profile 3D polygonal meshes for ALL words, numbers & freehand drawings!
            val frontTextMesh = Card3DMeshAssets.buildExtrudedMaskMesh(
                maskBitmap = bundle.frontTextMask,
                halfW = hw, halfH = hh, halfD = hd,
                onBackFace = false, extrudeHeight = 0.0028f
            )?.let(GpuMesh::from)
            bundle.frontTextMask.recycle()

            val backTextMesh = Card3DMeshAssets.buildExtrudedMaskMesh(
                maskBitmap = bundle.backTextMask,
                halfW = hw, halfH = hh, halfD = hd,
                onBackFace = true, extrudeHeight = 0.0024f
            )?.let(GpuMesh::from)
            bundle.backTextMask.recycle()

            val fFreePrimMesh = bundle.frontFreehandPrimaryMask?.let { bmp ->
                val m = Card3DMeshAssets.buildExtrudedMaskMesh(bmp, hw, hh, hd, onBackFace = false, extrudeHeight = 0.0036f)?.let(GpuMesh::from)
                bmp.recycle()
                m
            }
            val fFreeAccMesh = bundle.frontFreehandAccentMask?.let { bmp ->
                val m = Card3DMeshAssets.buildExtrudedMaskMesh(bmp, hw, hh, hd, onBackFace = false, extrudeHeight = 0.0040f)?.let(GpuMesh::from)
                bmp.recycle()
                m
            }
            val bFreePrimMesh = bundle.backFreehandPrimaryMask?.let { bmp ->
                val m = Card3DMeshAssets.buildExtrudedMaskMesh(bmp, hw, hh, hd, onBackFace = true, extrudeHeight = 0.0036f)?.let(GpuMesh::from)
                bmp.recycle()
                m
            }
            val bFreeAccMesh = bundle.backFreehandAccentMask?.let { bmp ->
                val m = Card3DMeshAssets.buildExtrudedMaskMesh(bmp, hw, hh, hd, onBackFace = true, extrudeHeight = 0.0040f)?.let(GpuMesh::from)
                bmp.recycle()
                m
            }

            val hasFront2D = pass.barcodeType.is2DSquare && pass.barcodeValue.isNotBlank()
            val hasBack2D = pass.backBarcodeType.is2DSquare && pass.backBarcodeValue.isNotBlank()

            // Cards render custom & preset symbols FLAT as part of the base card model!
            // Compact Key Gen medallions (Chip, Tag, Coin) still get crisp centered relief emblems.
            val resolvedGlyph = if (pass.assetType != AssetType.CARD) {
                if (pass.presetSymbolId.isNotBlank()) {
                    PresetSymbolGlyphs.generate(pass.presetSymbolId)
                } else if (pass.customSymbolData.isNotBlank()) {
                    CardSymbolExtractor.decodeGlyph(pass.customSymbolData)
                } else null
            } else null

            val (symPrim, symAcc) = if (resolvedGlyph != null) {
                val (sx, sy, sSize) = when (pass.assetType) {
                    AssetType.COIN -> Triple(0f, hh * 0.07f, minOf(hw, hh) * 0.54f)
                    AssetType.CHIP -> Triple(0f, hh * 0.08f, minOf(hw, hh) * 0.54f)
                    AssetType.TAG -> Triple(0f, hh * 0.07f, minOf(hw, hh) * 0.58f)
                    AssetType.CARD -> Triple(0f, 0f, 0f)
                }
                if (sSize > 0.05f) {
                    val (m1, m2) = Card3DMeshAssets.buildExtrudedSymbolMeshes(
                        glyph = resolvedGlyph,
                        centerX = sx,
                        centerY = sy,
                        worldSize = sSize,
                        halfD = hd
                    )
                    Pair(m1?.let(GpuMesh::from), m2?.let(GpuMesh::from))
                } else Pair(null, null)
            } else Pair(null, null)

            val frontQr = if (hasFront2D) {
                val qrAnchor = if (pass.useInpaintedArtwork) {
                    pass.frontAnchors.firstOrNull { it.kind == AnchorKind.BARCODE_2D }
                } else null
                val (qx, qy, qSize) = if (qrAnchor != null && pass.assetType == AssetType.CARD && pass.formFactorIndex != 3) {
                    val cx = ((qrAnchor.normX + qrAnchor.normW * 0.5f) * 2f - 1f) * hw
                    val cy = (1f - (qrAnchor.normY + qrAnchor.normH * 0.5f) * 2f) * hh
                    val sz = (minOf(qrAnchor.normW * hw * 2f, qrAnchor.normH * hh * 2f) * 0.92f)
                        .coerceIn(minOf(hw, hh) * 0.28f, minOf(hw, hh) * 0.72f)
                    Triple(cx, cy, sz)
                } else if (pass.assetType == AssetType.CARD && pass.formFactorIndex != 3) {
                    if (pass.barcodeType == BarcodeType.DATA_MATRIX) {
                        Triple(hw * 0.72f, hh * 0.04f, minOf(hw, hh) * 0.42f)
                    } else {
                        Triple(hw * 0.65f, hh * 0.08f, minOf(hw, hh) * 0.56f)
                    }
                } else {
                    if (resolvedGlyph != null) Triple(0f, 0f, 0f) else Triple(0f, hh * 0.06f, minOf(hw, hh) * 0.60f)
                }
                if (qSize > 0.05f) {
                    Card3DMeshAssets.buildExtrudedQrMesh(
                        qrContent = pass.barcodeValue,
                        centerX = qx, centerY = qy, worldSize = qSize, halfD = hd,
                        onBackFace = false,
                        barcodeType = pass.barcodeType
                    )?.let(GpuMesh::from)
                } else null
            } else null

            val backQr = if (hasBack2D) {
                val qrAnchor = if (pass.useInpaintedArtwork) {
                    pass.backAnchors.firstOrNull { it.kind == AnchorKind.BARCODE_2D }
                } else null
                val (qx, qy, qSize) = if (qrAnchor != null && pass.assetType == AssetType.CARD && pass.formFactorIndex != 3) {
                    // Back cap X is mirrored relative to viewer facing -Z
                    val cx = (1f - (qrAnchor.normX + qrAnchor.normW * 0.5f) * 2f) * hw
                    val cy = (1f - (qrAnchor.normY + qrAnchor.normH * 0.5f) * 2f) * hh
                    val sz = (minOf(qrAnchor.normW * hw * 2f, qrAnchor.normH * hh * 2f) * 0.92f)
                        .coerceIn(minOf(hw, hh) * 0.28f, minOf(hw, hh) * 0.72f)
                    Triple(cx, cy, sz)
                } else if (pass.assetType == AssetType.CARD && pass.formFactorIndex != 3) {
                    Triple(-hw * 0.60f, -hh * 0.16f, minOf(hw, hh) * 0.60f)
                } else {
                    Triple(0f, -hh * 0.24f, minOf(hw, hh) * 0.56f)
                }
                Card3DMeshAssets.buildExtrudedQrMesh(
                    qrContent = pass.backBarcodeValue,
                    centerX = qx, centerY = qy, worldSize = qSize, halfD = hd,
                    onBackFace = true,
                    barcodeType = pass.backBarcodeType
                )?.let(GpuMesh::from)
            } else null

            val fresh = CachedPassGpuAssets(
                signature = sig,
                frontAlbedoTex = fAlb,
                frontNormalTex = fNrm,
                frontPbrTex = fPbr,
                backAlbedoTex = bAlb,
                backNormalTex = bNrm,
                backPbrTex = bPbr,
                primaryColor = bundle.primaryColor,
                secondaryColor = bundle.secondaryColor,
                accentColor = bundle.accentColor,
                inkColor = bundle.inkColor,
                slabWallColor = bundle.slabWallColor,
                specularStrength = bundle.specularStrength,
                shininess = bundle.shininess,
                frontTextMesh = frontTextMesh,
                backTextMesh = backTextMesh,
                frontFreehandPrimaryMesh = fFreePrimMesh,
                frontFreehandAccentMesh = fFreeAccMesh,
                backFreehandPrimaryMesh = bFreePrimMesh,
                backFreehandAccentMesh = bFreeAccMesh,
                symbolPrimaryMesh = symPrim,
                symbolAccentMesh = symAcc,
                frontQrMesh = frontQr,
                backQrMesh = backQr
            )
            passCache[pass.id] = fresh
            if (passCache.size > 8) {
                val oldestKey = passCache.keys.firstOrNull { it != pass.id }
                if (oldestKey != null) {
                    passCache.remove(oldestKey)?.release()
                }
            }
            return fresh
        }

        private fun drawTexturedMesh(
            mesh: GpuMesh,
            albedoTex: Int,
            normalTex: Int,
            pbrTex: Int,
            specular: Float,
            shininess: Float,
            normalSign: Float
        ) {
            GLES20.glUniform1i(uUseTexture, 1)
            GLES20.glUniform1i(uUseNormalMap, 1)
            GLES20.glUniform1i(uUsePbrMap, if (pbrTex != 0) 1 else 0)
            GLES20.glUniform1f(uSpecularStrength, specular)
            GLES20.glUniform1f(uShininess, shininess)
            GLES20.glUniform1f(uFaceNormalSign, normalSign)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, albedoTex)
            GLES20.glUniform1i(uAlbedoTex, 0)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, normalTex)
            GLES20.glUniform1i(uNormalTex, 1)

            if (pbrTex != 0) {
                GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, pbrTex)
                GLES20.glUniform1i(uPbrTex, 2)
            }

            bindAndDraw(mesh)
        }

        private fun drawSolidMesh(
            mesh: GpuMesh,
            rgb: FloatArray,
            specular: Float,
            shininess: Float
        ) {
            GLES20.glUniform1i(uUseTexture, 0)
            GLES20.glUniform1i(uUseNormalMap, 0)
            GLES20.glUniform1i(uUsePbrMap, 0)
            GLES20.glUniform3f(uBaseColor, rgb[0], rgb[1], rgb[2])
            GLES20.glUniform1f(uSpecularStrength, specular)
            GLES20.glUniform1f(uShininess, shininess)
            GLES20.glUniform1f(uFaceNormalSign, 1f)
            bindAndDraw(mesh)
        }

        private fun bindAndDraw(mesh: GpuMesh) {
            val stride = 8 * 4
            mesh.buffer.position(0)
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, stride, mesh.buffer)

            mesh.buffer.position(3)
            GLES20.glEnableVertexAttribArray(aNormal)
            GLES20.glVertexAttribPointer(aNormal, 3, GLES20.GL_FLOAT, false, stride, mesh.buffer)

            mesh.buffer.position(6)
            GLES20.glEnableVertexAttribArray(aUv)
            GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, stride, mesh.buffer)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.vertexCount)
        }

        private fun uploadTexture(bitmap: Bitmap): Int {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            val texId = ids[0]
            val isPot = bitmap.width > 0 && bitmap.height > 0 &&
                (bitmap.width and (bitmap.width - 1)) == 0 &&
                (bitmap.height and (bitmap.height - 1)) == 0
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLES20.glTexParameteri(
                GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_MIN_FILTER,
                if (isPot) GLES20.GL_LINEAR_MIPMAP_LINEAR else GLES20.GL_LINEAR
            )
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            if (isPot) GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
            return texId
        }

        private fun createShaderProgram(vSrc: String, fSrc: String): Int {
            val vs = compileShader(GLES20.GL_VERTEX_SHADER, vSrc)
            val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fSrc)
            val prog = GLES20.glCreateProgram()
            GLES20.glAttachShader(prog, vs)
            GLES20.glAttachShader(prog, fs)
            GLES20.glLinkProgram(prog)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            return prog
        }

        private fun compileShader(type: Int, src: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, src)
            GLES20.glCompileShader(shader)
            val status = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                Log.e(TAG, "Shader compile error: ${GLES20.glGetShaderInfoLog(shader)}")
            }
            return shader
        }

        private fun releaseGlResources() {
            passCache.values.forEach { it.release() }
            passCache.clear()
            chassisCache.clear()
            if (chipAlbedoTex != 0) GLES20.glDeleteTextures(1, intArrayOf(chipAlbedoTex), 0)
            if (chipNormalTex != 0) GLES20.glDeleteTextures(1, intArrayOf(chipNormalTex), 0)
            if (programId != 0) GLES20.glDeleteProgram(programId)
        }

        private fun releaseEgl() {
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
                if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
            }
            eglDisplay = EGL14.EGL_NO_DISPLAY
            eglContext = EGL14.EGL_NO_CONTEXT
            eglSurface = EGL14.EGL_NO_SURFACE
        }
    }

    private class GpuMesh(val buffer: FloatBuffer, val vertexCount: Int) {
        companion object {
            fun from(mesh: Mesh3D) = GpuMesh(mesh.toFloatBuffer(), mesh.vertexCount)
        }
    }

    private class ChassisBuffers(
        val halfW: Float,
        val halfH: Float,
        val halfD: Float,
        val frontCap: GpuMesh,
        val backCap: GpuMesh,
        val frontBevel: GpuMesh,
        val backBevel: GpuMesh,
        val edgeTopLip: GpuMesh,
        val edgeAccentCore: GpuMesh,
        val edgeBottomChassis: GpuMesh,
        val hardwareDetail: GpuMesh?,
        val hardwareDetailMetallic: Boolean
    )

    private class CachedPassGpuAssets(
        val signature: String,
        val frontAlbedoTex: Int,
        val frontNormalTex: Int,
        val frontPbrTex: Int,
        val backAlbedoTex: Int,
        val backNormalTex: Int,
        val backPbrTex: Int,
        val primaryColor: FloatArray,
        val secondaryColor: FloatArray,
        val accentColor: FloatArray,
        val inkColor: FloatArray,
        val slabWallColor: FloatArray,
        val specularStrength: Float,
        val shininess: Float,
        val frontTextMesh: GpuMesh?,
        val backTextMesh: GpuMesh?,
        val frontFreehandPrimaryMesh: GpuMesh?,
        val frontFreehandAccentMesh: GpuMesh?,
        val backFreehandPrimaryMesh: GpuMesh?,
        val backFreehandAccentMesh: GpuMesh?,
        val symbolPrimaryMesh: GpuMesh?,
        val symbolAccentMesh: GpuMesh?,
        val frontQrMesh: GpuMesh?,
        val backQrMesh: GpuMesh?
    ) {
        fun release() {
            GLES20.glDeleteTextures(
                6,
                intArrayOf(
                    frontAlbedoTex,
                    frontNormalTex,
                    frontPbrTex,
                    backAlbedoTex,
                    backNormalTex,
                    backPbrTex
                ),
                0
            )
        }
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec3 aPosition;
            attribute vec3 aNormal;
            attribute vec2 aUv;

            uniform mat4 uMvpMatrix;
            uniform mat4 uModelMatrix;

            varying vec3 vWorldPos;
            varying vec3 vWorldNormal;
            varying vec3 vWorldTangent;
            varying vec3 vWorldBitangent;
            varying vec2 vUv;

            void main() {
                vec4 wp = uModelMatrix * vec4(aPosition, 1.0);
                vWorldPos = wp.xyz;
                mat3 normalMat = mat3(uModelMatrix);
                vWorldNormal = normalize(normalMat * aNormal);
                vWorldTangent = normalize(normalMat * vec3(1.0, 0.0, 0.0));
                vWorldBitangent = normalize(normalMat * vec3(0.0, 1.0, 0.0));
                vUv = aUv;
                gl_Position = uMvpMatrix * vec4(aPosition, 1.0);
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;

            uniform int uUseTexture;
            uniform int uUseNormalMap;
            uniform int uUsePbrMap;
            uniform vec3 uBaseColor;
            uniform sampler2D uAlbedoTex;
            uniform sampler2D uNormalTex;
            uniform sampler2D uPbrTex;
            uniform float uSpecularStrength;
            uniform float uShininess;
            uniform float uAlpha;
            uniform vec3 uCameraPos;
            uniform float uFaceNormalSign;

            varying vec3 vWorldPos;
            varying vec3 vWorldNormal;
            varying vec3 vWorldTangent;
            varying vec3 vWorldBitangent;
            varying vec2 vUv;

            void main() {
                vec3 albedo = (uUseTexture == 1) ? texture2D(uAlbedoTex, vUv).rgb : uBaseColor;
                vec3 N = normalize(vWorldNormal);

                if (uUseNormalMap == 1) {
                    vec3 mapN = texture2D(uNormalTex, vUv).rgb * 2.0 - 1.0;
                    vec3 T = normalize(vWorldTangent) * uFaceNormalSign;
                    vec3 B = normalize(vWorldBitangent);
                    N = normalize(T * mapN.x + B * mapN.y + N * mapN.z);
                }

                vec3 V = normalize(uCameraPos - vWorldPos);
                float NdotV = max(dot(N, V), 0.0);

                vec3 L1 = normalize(vec3(-0.45, 0.72, 1.15));
                vec3 L2 = normalize(vec3(0.85, -0.35, 0.65));
                vec3 L3 = normalize(vec3(0.0, 0.90, -0.55));

                float diff1 = max(dot(N, L1), 0.0);
                float diff2 = max(dot(N, L2), 0.0);
                float diff3 = max(dot(N, L3), 0.0);

                vec3 H1 = normalize(L1 + V);
                vec3 H2 = normalize(L2 + V);

                if (uUsePbrMap == 1) {
                    vec2 pbr = texture2D(uPbrTex, vUv).rg;
                    float metallic = clamp(pbr.r, 0.0, 1.0);
                    float roughness = clamp(pbr.g, 0.08, 0.96);

                    // Physically-based Metallic/Roughness Fresnel & Microfacet Specular
                    vec3 F0 = mix(vec3(0.04), max(albedo, vec3(0.55)), metallic);
                    float schlick = pow(1.0 - NdotV, 4.0);
                    vec3 F = F0 + (vec3(1.0) - F0) * schlick;

                    float specExp = mix(124.0, 12.0, roughness * roughness);
                    float spec1 = pow(max(dot(N, H1), 0.0), specExp);
                    float spec2 = pow(max(dot(N, H2), 0.0), specExp * 0.72);
                    float specBoost = (1.0 - roughness * 0.78) * (0.45 + metallic * 0.95);

                    float kd = mix(1.0, 0.36, metallic);
                    vec3 ambient = albedo * (0.42 + metallic * 0.10);
                    vec3 diffuse = albedo * kd * (diff1 * 0.64 + diff2 * 0.22 + diff3 * 0.14);
                    vec3 specTint = mix(vec3(1.0, 0.99, 0.96), F0 * 1.15, metallic);
                    vec3 specular = (specTint * spec1 * 0.92 + vec3(0.82, 0.92, 1.0) * spec2 * 0.34) * specBoost;
                    vec3 rim = F * (0.16 + metallic * 0.38);

                    vec3 finalRgb = clamp(ambient + diffuse + specular + rim, 0.0, 1.0);
                    gl_FragColor = vec4(finalRgb, uAlpha);
                } else {
                    float spec1 = pow(max(dot(N, H1), 0.0), uShininess);
                    float spec2 = pow(max(dot(N, H2), 0.0), uShininess * 0.75);
                    float fresnel = pow(1.0 - NdotV, 3.0);

                    vec3 ambient = albedo * 0.44;
                    vec3 diffuse = albedo * (diff1 * 0.66 + diff2 * 0.22 + diff3 * 0.14);
                    vec3 specular = (vec3(1.0, 0.99, 0.96) * spec1 * 0.85 + vec3(0.82, 0.92, 1.0) * spec2 * 0.30) * uSpecularStrength;
                    vec3 rim = vec3(0.95, 0.98, 1.0) * fresnel * (0.14 + uSpecularStrength * 0.24);

                    vec3 finalRgb = clamp(ambient + diffuse + specular + rim, 0.0, 1.0);
                    gl_FragColor = vec4(finalRgb, uAlpha);
                }
            }
        """
    }
}
