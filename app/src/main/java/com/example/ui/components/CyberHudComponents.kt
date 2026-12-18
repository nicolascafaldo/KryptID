package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contactless
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LocalActivity
import androidx.compose.material.icons.filled.Loyalty
import androidx.compose.material.icons.filled.PersonPin
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Wallet
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.BarcodeType
import com.example.data.model.CardColorLayout
import com.example.data.model.HoloSkinStyle
import com.example.data.model.PassCategory
import com.example.data.model.WalletPass
import com.example.graphics3d.Card3DInstanceState
import com.example.graphics3d.Card3DTextureView
import com.example.graphics3d.Quat3D
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.MarathonCobalt
import com.example.ui.theme.MarathonCyan
import com.example.ui.theme.MarathonSolar
import com.example.ui.theme.MarathonVermilion
import com.example.ui.theme.MarathonVolt
import com.example.ui.theme.OrbitronFontFamily
import com.example.util.BarcodeEngine
import com.example.util.CardSymbolExtractor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

fun iconForCategory(category: PassCategory): ImageVector = when (category) {
    PassCategory.WALLET_SHORTCUT -> Icons.Filled.Wallet
    PassCategory.CONTACTLESS_TOKEN -> Icons.Filled.Contactless
    PassCategory.TRANSIT_ACCESS -> Icons.Filled.Key
    PassCategory.BOARDING_PASS -> Icons.Filled.FlightTakeoff
    PassCategory.EVENT_TICKET -> Icons.Filled.LocalActivity
    PassCategory.LOYALTY_GIFT -> Icons.Filled.Loyalty
    PassCategory.PERSONAL_INFO -> Icons.Filled.PersonPin
}

@Composable
fun CyberGridBackdrop(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    )
}

@Composable
fun ChamferedHudPanel(
    modifier: Modifier = Modifier,
    borderColor: Color = MaterialTheme.colorScheme.outline,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    cutSize: Dp = 14.dp,
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(cutSize)
    Surface(
        modifier = modifier,
        shape = shape,
        color = containerColor,
        border = BorderStroke(2.dp, borderColor),
        tonalElevation = 0.dp,
        content = content
    )
}

/**
 * Stylized Marathon matte-graphic 3D embossed lettering & numbering.
 * Uses a crisp dual-step extruded relief wall + bright top-left bevel edge so characters
 * read as physically molded/stamped up off the chip surface.
 */
@Composable
fun EmbossedText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    faceColor: Color = Color(0xFF0B0D12),
    highlightColor: Color = Color.White.copy(alpha = 0.78f),
    sidewallColor: Color = Color(0xFF0B0D12).copy(alpha = 0.52f),
    shadowColor: Color = Color(0xFF0B0D12).copy(alpha = 0.34f),
    maxLines: Int = 1
) {
    Box(modifier = modifier) {
        Text(
            text = text,
            style = style,
            color = shadowColor,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.offset(x = 2.0.dp, y = 2.7.dp)
        )
        Text(
            text = text,
            style = style,
            color = sidewallColor,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.offset(x = 1.0.dp, y = 1.4.dp)
        )
        Text(
            text = text,
            style = style,
            color = highlightColor,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.offset(x = (-1.0).dp, y = (-1.0).dp)
        )
        Text(
            text = text,
            style = style,
            color = faceColor,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StylizedHardwareChip(
    inkColor: Color,
    coreColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(width = 44.dp, height = 32.dp)) {
        val corner = CornerRadius(7.dp.toPx(), 7.dp.toPx())
        drawRoundRect(
            color = Color(0xFF0B0D12).copy(alpha = 0.35f),
            topLeft = Offset(2.dp.toPx(), 2.5.dp.toPx()),
            size = size,
            cornerRadius = corner
        )
        drawRoundRect(
            color = Color(0xFFF6F8FB),
            size = size,
            cornerRadius = corner
        )
        val stroke = 2.dp.toPx()
        drawRoundRect(
            color = inkColor,
            size = size,
            cornerRadius = corner,
            style = Stroke(width = 2.2.dp.toPx())
        )
        drawLine(inkColor, Offset(size.width * 0.34f, 0f), Offset(size.width * 0.34f, size.height), stroke)
        drawLine(inkColor, Offset(size.width * 0.66f, 0f), Offset(size.width * 0.66f, size.height), stroke)
        drawLine(inkColor, Offset(0f, size.height * 0.38f), Offset(size.width * 0.34f, size.height * 0.38f), stroke)
        drawLine(inkColor, Offset(0f, size.height * 0.66f), Offset(size.width * 0.34f, size.height * 0.66f), stroke)
        drawLine(inkColor, Offset(size.width * 0.66f, size.height * 0.38f), Offset(size.width, size.height * 0.38f), stroke)
        drawLine(inkColor, Offset(size.width * 0.66f, size.height * 0.66f), Offset(size.width, size.height * 0.66f), stroke)
        drawRoundRect(
            color = coreColor,
            topLeft = Offset(size.width * 0.39f, size.height * 0.30f),
            size = Size(size.width * 0.22f, size.height * 0.40f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        )
    }
}

/**
 * 3D embossed QR code rendered natively on the card face in the exact same
 * multi-layer raised relief style (cast shadow + extruded sidewall + top-left bevel + solid face)
 * as EmbossedText.
 */
@Composable
private fun EmbossedQrCode(
    content: String,
    faceColor: Color,
    highlightColor: Color,
    sidewallColor: Color,
    shadowColor: Color,
    sizeDp: Dp = 66.dp,
    modifier: Modifier = Modifier
) {
    val qrMatrix = remember(content) { BarcodeEngine.encodeQrMatrix(content) } ?: return

    Canvas(modifier = modifier.size(sizeDp)) {
        val count = qrMatrix.size
        if (count <= 0) return@Canvas

        val pad = 3.dp.toPx()
        val usable = (size.minDimension - pad * 2f).coerceAtLeast(1f)
        val cell = usable / count.toFloat()
        val drawSize = Size(cell + 0.45f, cell + 0.45f)

        val shadowDx = 1.9.dp.toPx()
        val shadowDy = 2.5.dp.toPx()
        val wallDx = 1.0.dp.toPx()
        val wallDy = 1.3.dp.toPx()
        val hiDx = (-0.85).dp.toPx()
        val hiDy = (-0.85).dp.toPx()

        fun drawPass(dx: Float, dy: Float, color: Color) {
            for (y in 0 until count) {
                val top = pad + y * cell + dy
                for (x in 0 until count) {
                    if (qrMatrix.get(x, y)) {
                        drawRect(
                            color = color,
                            topLeft = Offset(pad + x * cell + dx, top),
                            size = drawSize
                        )
                    }
                }
            }
        }

        drawPass(shadowDx, shadowDy, shadowColor)
        drawPass(wallDx, wallDy, sidewallColor)
        drawPass(hiDx, hiDy, highlightColor)
        drawPass(0f, 0f, faceColor)
    }
}

/**
 * 3D embossed custom card symbol/emblem extracted offline from the photographed card
 * and translated into our Marathon matte-pop dual-tone raised relief style.
 */
@Composable
fun EmbossedCustomSymbol(
    glyphData: String,
    faceColor: Color,
    accentColor: Color,
    highlightColor: Color,
    sidewallColor: Color,
    shadowColor: Color,
    sizeDp: Dp = 54.dp,
    modifier: Modifier = Modifier
) {
    val glyph = remember(glyphData) { CardSymbolExtractor.decodeGlyph(glyphData) } ?: return

    Canvas(modifier = modifier.size(sizeDp)) {
        val count = glyph.size
        if (count <= 0) return@Canvas

        val pad = 3.dp.toPx()
        val usable = (size.minDimension - pad * 2f).coerceAtLeast(1f)
        val cell = usable / count.toFloat()
        val cellSize = Size(cell + 0.8f, cell + 0.8f)
        val corner = CornerRadius(cell * 0.36f, cell * 0.36f)

        val shadowDx = 2.0.dp.toPx()
        val shadowDy = 2.6.dp.toPx()
        val wallDx = 1.0.dp.toPx()
        val wallDy = 1.35.dp.toPx()
        val hiDx = (-0.9).dp.toPx()
        val hiDy = (-0.9).dp.toPx()

        fun drawLayer(dx: Float, dy: Float, colorPrimary: Color, colorSecondary: Color) {
            for (y in 0 until count) {
                val top = pad + y * cell + dy
                val rowOffset = y * count
                for (x in 0 until count) {
                    val level = glyph.pixels[rowOffset + x].toInt()
                    if (level > 0) {
                        drawRoundRect(
                            color = if (level == 2) colorSecondary else colorPrimary,
                            topLeft = Offset(pad + x * cell + dx, top),
                            size = cellSize,
                            cornerRadius = corner
                        )
                    }
                }
            }
        }

        drawLayer(shadowDx, shadowDy, shadowColor, shadowColor)
        drawLayer(wallDx, wallDy, sidewallColor, sidewallColor)
        drawLayer(hiDx, hiDy, highlightColor, highlightColor)
        drawLayer(0f, 0f, faceColor, accentColor)
    }
}

private fun formatEmbossedCardNumber(pass: WalletPass): String {
    val idField = pass.fields.entries.firstOrNull { (k, v) ->
        v.isNotBlank() && (
            k.contains("ID", ignoreCase = true) ||
                k.contains("NO", ignoreCase = true) ||
                k.contains("NUM", ignoreCase = true) ||
                k.contains("#") ||
                k.contains("CODE", ignoreCase = true) ||
                k.contains("CARD", ignoreCase = true) ||
                k.contains("MEMBER", ignoreCase = true) ||
                k.contains("ACCOUNT", ignoreCase = true) ||
                k.contains("KEY", ignoreCase = true) ||
                k.contains("HASH", ignoreCase = true)
            )
    }?.value?.trim()
    if (!idField.isNullOrBlank()) {
        return idField.uppercase().take(24)
    }
    if (pass.keyHashHex.isNotBlank()) {
        return pass.keyHashHex.trim().uppercase().take(24)
    }
    if (pass.category == PassCategory.CONTACTLESS_TOKEN && pass.virtualTokenId.isNotBlank()) {
        return pass.virtualTokenId.replace("-", "  ")
    }
    if (pass.category == PassCategory.WALLET_SHORTCUT) {
        return "SYS   ••••   ••••   PAY"
    }
    val cleanBarcode = pass.barcodeValue.filter { it.isLetterOrDigit() }.uppercase()
    if (cleanBarcode.length >= 6) {
        return cleanBarcode.take(16).chunked(4).joinToString("  ")
    }
    val cleanBackBarcode = pass.backBarcodeValue.filter { it.isLetterOrDigit() }.uppercase()
    if (cleanBackBarcode.length >= 6) {
        return cleanBackBarcode.take(16).chunked(4).joinToString("  ")
    }
    return ""
}

private data class MarathonCardPalette(
    val primary: Color,
    val secondary: Color,
    val accent: Color,
    val ink: Color,
    val badgeBg: Color,
    val badgeText: Color,
    val slabCore: Color,
    val slabWall: Color,
    val isBrightFace: Boolean
)

private fun resolveMarathonPalette(pass: WalletPass): MarathonCardPalette {
    // Faithfully preserve ALL 3 real colors extracted from the card photo (including dark obsidian & crisp chalk!)
    val primary = Color(pass.primaryHex)
    val secondary = Color(pass.secondaryHex)
    val accent = Color(pass.accentHex)

    val isBright = primary.luminance() > 0.36f
    val ink = if (isBright) Color(0xFF0B0D12) else Color(0xFFFFFFFF)
    val badgeBg = if (isBright) Color(0xFF0B0D12) else Color(0xFFFFFFFF)
    val badgeText = if (isBright) primary else Color(0xFF0B0D12)
    val slabWall = if (isBright) {
        lerp(primary, Color(0xFF0B0D12), 0.24f)
    } else {
        lerp(primary, Color(0xFFFFFFFF), 0.14f)
    }
    val resolvedCore = if (accent == primary) {
        if (secondary != primary) secondary else if (isBright) Color(0xFF0B0D12) else MarathonVolt
    } else {
        accent
    }

    return MarathonCardPalette(
        primary = primary,
        secondary = secondary,
        accent = accent,
        ink = ink,
        badgeBg = badgeBg,
        badgeText = badgeText,
        slabCore = resolvedCore,
        slabWall = slabWall,
        isBrightFace = isBright
    )
}

/**
 * Renders all 3 extracted card colors translated into sharp Marathon graphic-pop geometry
 * matching the photographed card's detected spatial color layout.
 */
private fun DrawScope.drawMarathonThreeColorBackground(
    layout: CardColorLayout,
    primary: Color,
    secondary: Color,
    accent: Color,
    seamInk: Color,
    mirrored: Boolean = false
) {
    val w = size.width
    val h = size.height
    val seam = 2.2.dp.toPx()

    // Base fill with primary color
    drawRect(color = primary)

    when (layout) {
        CardColorLayout.TRI_STRIPE -> {
            // Bold Marathon 3-color asymmetrical band system: Primary (left/main) + Secondary (right wedge) + Accent (racing stripe)
            val xTop = if (mirrored) w * 0.26f else w * 0.70f
            val xBot = if (mirrored) w * 0.40f else w * 0.56f
            val secPath = Path().apply {
                if (mirrored) {
                    moveTo(0f, 0f)
                    lineTo(xTop, 0f)
                    lineTo(xBot, h)
                    lineTo(0f, h)
                } else {
                    moveTo(xTop, 0f)
                    lineTo(w, 0f)
                    lineTo(w, h)
                    lineTo(xBot, h)
                }
                close()
            }
            drawPath(secPath, color = secondary)

            val stripeW = w * 0.068f
            val accPath = Path().apply {
                moveTo(xTop - stripeW * 0.5f, 0f)
                lineTo(xTop + stripeW * 0.5f, 0f)
                lineTo(xBot + stripeW * 0.5f, h)
                lineTo(xBot - stripeW * 0.5f, h)
                close()
            }
            drawPath(accPath, color = accent)
            drawLine(seamInk, Offset(xTop - stripeW * 0.5f, 0f), Offset(xBot - stripeW * 0.5f, h), seam)
            drawLine(seamInk, Offset(xTop + stripeW * 0.5f, 0f), Offset(xBot + stripeW * 0.5f, h), seam)
        }

        CardColorLayout.DIAGONAL_SLASH -> {
            val secPath = Path().apply {
                if (mirrored) {
                    moveTo(0f, 0f)
                    lineTo(w * 0.55f, 0f)
                    lineTo(0f, h * 0.85f)
                } else {
                    moveTo(w * 0.44f, h)
                    lineTo(w, h * 0.14f)
                    lineTo(w, h)
                }
                close()
            }
            drawPath(secPath, color = secondary)

            val ribbon = w * 0.065f
            val accPath = Path().apply {
                if (mirrored) {
                    moveTo(w * 0.55f - ribbon, 0f)
                    lineTo(w * 0.55f, 0f)
                    lineTo(0f, h * 0.85f)
                    lineTo(0f, h * 0.85f - ribbon * 0.85f)
                } else {
                    moveTo(w * 0.44f, h)
                    lineTo(w, h * 0.14f)
                    lineTo(w, h * 0.14f + ribbon * 0.85f)
                    lineTo(w * 0.44f + ribbon, h)
                }
                close()
            }
            drawPath(accPath, color = accent)
            drawPath(accPath, color = seamInk, style = Stroke(width = seam))
        }

        CardColorLayout.HORIZONTAL_SPLIT -> {
            val splitY = h * 0.62f
            val bandH = h * 0.085f
            drawRect(color = secondary, topLeft = Offset(0f, splitY), size = Size(w, h - splitY))
            drawRect(color = accent, topLeft = Offset(0f, splitY - bandH * 0.5f), size = Size(w, bandH))
            drawLine(seamInk, Offset(0f, splitY - bandH * 0.5f), Offset(w, splitY - bandH * 0.5f), seam)
            drawLine(seamInk, Offset(0f, splitY + bandH * 0.5f), Offset(w, splitY + bandH * 0.5f), seam)
        }

        CardColorLayout.VERTICAL_SPLIT -> {
            val splitX = if (mirrored) w * 0.34f else w * 0.66f
            val bandW = w * 0.055f
            if (mirrored) {
                drawRect(color = secondary, topLeft = Offset(0f, 0f), size = Size(splitX, h))
            } else {
                drawRect(color = secondary, topLeft = Offset(splitX, 0f), size = Size(w - splitX, h))
            }
            drawRect(color = accent, topLeft = Offset(splitX - bandW * 0.5f, 0f), size = Size(bandW, h))
            drawLine(seamInk, Offset(splitX - bandW * 0.5f, 0f), Offset(splitX - bandW * 0.5f, h), seam)
            drawLine(seamInk, Offset(splitX + bandW * 0.5f, 0f), Offset(splitX + bandW * 0.5f, h), seam)
        }

        CardColorLayout.FRAMED_INSET -> {
            // Bold Secondary perimeter frame + Primary recessed inner stage + Accent top-right corner tab
            val frame = 12.dp.toPx()
            drawRect(color = secondary)
            drawRoundRect(
                color = primary,
                topLeft = Offset(frame, frame),
                size = Size(w - frame * 2, h - frame * 2),
                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
            )
            drawRoundRect(
                color = seamInk,
                topLeft = Offset(frame, frame),
                size = Size(w - frame * 2, h - frame * 2),
                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                style = Stroke(width = seam)
            )
            val tabW = w * 0.24f
            val tabH = 9.dp.toPx()
            drawRect(color = accent, topLeft = Offset(w - frame - tabW, frame), size = Size(tabW, tabH))
            drawLine(seamInk, Offset(w - frame - tabW, frame + tabH), Offset(w - frame, frame + tabH), seam)
        }

        CardColorLayout.SOLID_BAND -> {
            // Dominant Primary face + bold Secondary lower graphic rail + vivid Accent racing corner stripe
            val railH = h * 0.14f
            drawRect(color = secondary, topLeft = Offset(0f, h - railH), size = Size(w, railH))
            drawLine(seamInk, Offset(0f, h - railH), Offset(w, h - railH), seam)
            val accW = w * 0.22f
            drawRect(color = accent, topLeft = Offset(w - accW, h - railH), size = Size(accW, railH))
            drawLine(seamInk, Offset(w - accW, h - railH), Offset(w - accW, h), seam)
        }
    }
}

@Composable
fun HoloPassCard(
    pass: WalletPass,
    modifier: Modifier = Modifier,
    isArmed: Boolean = false,
    @Suppress("UNUSED_PARAMETER") tiltFraction: Float = 0f,
    gyroRollDeg: Float = 0f,
    showBackFace: Boolean = false,
    elevationDp: Dp = 18.dp,
    slabThicknessDp: Dp = 15.dp,
    onClick: (() -> Unit)? = null,
    @Suppress("UNUSED_PARAMETER") onPrimaryAction: (() -> Unit)? = null
) {
    val palette = remember(pass.primaryHex, pass.secondaryHex, pass.accentHex, pass.category) {
        resolveMarathonPalette(pass)
    }
    val shape = RoundedCornerShape(16.dp)
    val graphicInk = Color(0xFF0B0D12)
    val outerBorderColor = if (isArmed) MarathonVermilion else graphicInk

    // Horizontal parallax shift of the thick 3D extruded slab as the phone tilts left/right
    val slabOffsetX = (-gyroRollDeg * 0.22f).coerceIn(-8f, 8f).dp

    val embossedNumber = remember(
        pass.id,
        pass.virtualTokenId,
        pass.barcodeValue,
        pass.backBarcodeValue,
        pass.fields,
        pass.category
    ) {
        formatEmbossedCardNumber(pass)
    }

    val embossHighlight = if (palette.isBrightFace) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.45f)
    val embossSidewall = if (palette.isBrightFace) Color(0xFF0B0D12).copy(alpha = 0.50f) else Color(0xFF0B0D12).copy(alpha = 0.88f)
    val embossShadow = if (palette.isBrightFace) Color(0xFF0B0D12).copy(alpha = 0.32f) else Color(0xFF0B0D12).copy(alpha = 0.60f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = slabThicknessDp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        // --- 1. THICK HEAVY EXTRUDED MARATHON HARDWARE SLAB (Shifts in X/Y with 3D tilt!) ---
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.586f)
                .offset(x = slabOffsetX, y = slabThicknessDp)
                .shadow(
                    elevation = elevationDp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = 0.45f),
                    spotColor = Color.Black.copy(alpha = 0.50f)
                )
                .clip(shape)
                .background(Color(0xFF161920))
                .border(width = 2.6.dp, color = graphicInk, shape = shape)
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.586f)
                .offset(x = slabOffsetX * 0.58f, y = slabThicknessDp * 0.58f)
                .clip(shape)
                .background(palette.slabCore)
                .border(width = 2.2.dp, color = graphicInk, shape = shape)
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.586f)
                .offset(x = slabOffsetX * 0.30f, y = slabThicknessDp * 0.30f)
                .clip(shape)
                .background(palette.slabWall)
                .border(width = 2.2.dp, color = graphicInk, shape = shape)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val bandTop = size.height - slabThicknessDp.toPx() * 0.85f
                val ribStroke = 2.4.dp.toPx()
                val count = 12
                val startX = size.width * 0.14f
                val endX = size.width * 0.86f
                val spacing = (endX - startX) / count
                for (i in 0..count) {
                    val x = startX + i * spacing
                    drawLine(
                        color = graphicInk,
                        start = Offset(x, bandTop),
                        end = Offset(x, size.height),
                        strokeWidth = ribStroke,
                        cap = StrokeCap.Round
                    )
                }
            }
        }

        // --- 2. TOP FACE (FRONT OR BACK WHEN FLIPPED IN 3D) ---
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.586f)
                .clip(shape)
                .background(palette.primary)
                .border(
                    width = if (isArmed) 3.4.dp else 2.8.dp,
                    color = outerBorderColor,
                    shape = shape
                )
        ) {
            if (showBackFace) {
                // Counter-mirror so back-of-card text/barcodes read left-to-right when parent is flipped 180°
                CardBackFaceContent(
                    pass = pass,
                    palette = palette,
                    embossedNumber = embossedNumber,
                    embossHighlight = embossHighlight,
                    embossSidewall = embossSidewall,
                    embossShadow = embossShadow,
                    graphicInk = graphicInk,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationY = 180f }
                )
            } else {
                CardFrontFaceContent(
                    pass = pass,
                    palette = palette,
                    isArmed = isArmed,
                    embossedNumber = embossedNumber,
                    embossHighlight = embossHighlight,
                    embossSidewall = embossSidewall,
                    embossShadow = embossShadow,
                    graphicInk = graphicInk
                )
            }
        }
    }
}

@Composable
private fun CardFrontFaceContent(
    pass: WalletPass,
    palette: MarathonCardPalette,
    isArmed: Boolean,
    embossedNumber: String,
    embossHighlight: Color,
    embossSidewall: Color,
    embossShadow: Color,
    graphicInk: Color
) {
    // Bold 3-Color Marathon Spatial Block Layout + Swiss-Industrial Line-Art Layer
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawMarathonThreeColorBackground(
            layout = pass.colorLayout,
            primary = palette.primary,
            secondary = palette.secondary,
            accent = palette.accent,
            seamInk = graphicInk,
            mirrored = false
        )

        val lineInk = palette.ink.copy(alpha = 0.20f)
        val strongInk = palette.ink.copy(alpha = 0.38f)
        val boldStroke = 2.4.dp.toPx()

        when (pass.skinStyle) {
            HoloSkinStyle.CIRCUIT_PRISM -> {
                drawLine(lineInk, Offset(size.width * 0.58f, 0f), Offset(size.width * 0.58f, size.height * 0.34f), boldStroke, StrokeCap.Round)
                drawLine(lineInk, Offset(size.width * 0.58f, size.height * 0.34f), Offset(size.width * 0.74f, size.height * 0.54f), boldStroke, StrokeCap.Round)
                drawLine(lineInk, Offset(size.width * 0.74f, size.height * 0.54f), Offset(size.width, size.height * 0.54f), boldStroke, StrokeCap.Round)
                drawCircle(strongInk, radius = 7.dp.toPx(), center = Offset(size.width * 0.74f, size.height * 0.54f), style = Stroke(width = boldStroke))
                for (i in 0..3) {
                    val bx = size.width * 0.74f + i * 14.dp.toPx()
                    drawLine(lineInk, Offset(bx, 0f), Offset(bx - 12.dp.toPx(), 20.dp.toPx()), 4.dp.toPx())
                }
            }

            HoloSkinStyle.MARATHON_GRID -> {
                val step = 32.dp.toPx()
                var gx = step
                while (gx < size.width) {
                    drawLine(lineInk, Offset(gx, 0f), Offset(gx, size.height), 1.8.dp.toPx())
                    gx += step
                }
                var gy = step
                while (gy < size.height) {
                    drawLine(lineInk, Offset(0f, gy), Offset(size.width, gy), 1.8.dp.toPx())
                    gy += step
                }
                val cx = size.width - 42.dp.toPx()
                val cy = size.height * 0.48f
                drawCircle(strongInk, radius = 15.dp.toPx(), center = Offset(cx, cy), style = Stroke(width = boldStroke))
                drawCircle(strongInk, radius = 4.dp.toPx(), center = Offset(cx, cy))
                drawLine(strongInk, Offset(cx - 22.dp.toPx(), cy), Offset(cx + 22.dp.toPx(), cy), boldStroke, StrokeCap.Round)
                drawLine(strongInk, Offset(cx, cy - 22.dp.toPx()), Offset(cx, cy + 22.dp.toPx()), boldStroke, StrokeCap.Round)
            }

            HoloSkinStyle.TRON_LASER -> {
                drawLine(lineInk, Offset(0f, size.height * 0.64f), Offset(size.width * 0.46f, size.height * 0.64f), 3.dp.toPx(), StrokeCap.Round)
                drawLine(lineInk, Offset(size.width * 0.46f, size.height * 0.64f), Offset(size.width * 0.60f, size.height * 0.42f), 3.dp.toPx(), StrokeCap.Round)
                drawLine(lineInk, Offset(size.width * 0.60f, size.height * 0.42f), Offset(size.width, size.height * 0.42f), 3.dp.toPx(), StrokeCap.Round)
                drawCircle(strongInk, radius = size.height * 0.28f, center = Offset(size.width * 0.86f, size.height * 0.28f), style = Stroke(width = boldStroke))
            }

            HoloSkinStyle.NEON_WAVE -> {
                for (i in 1..3) {
                    drawCircle(
                        color = lineInk,
                        radius = size.height * (0.28f * i),
                        center = Offset(size.width * 0.92f, size.height * 0.85f),
                        style = Stroke(width = 2.8.dp.toPx())
                    )
                }
            }

            HoloSkinStyle.CARBON_HEX -> {
                val dash = PathEffect.dashPathEffect(floatArrayOf(16f, 10f), 0f)
                for (i in 1..4) {
                    val y = size.height * (0.20f * i)
                    drawLine(lineInk, Offset(0f, y), Offset(size.width, y + 22f), 2.6.dp.toPx(), pathEffect = dash)
                }
            }
        }

        val inset = 9.dp.toPx()
        drawRoundRect(
            color = palette.ink.copy(alpha = 0.28f),
            topLeft = Offset(inset, inset),
            size = Size(size.width - inset * 2, size.height - inset * 2),
            cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
            style = Stroke(width = 2.dp.toPx())
        )

        val rivetR = 3.2.dp.toPx()
        listOf(
            Offset(size.width - 18.dp.toPx(), 18.dp.toPx()),
            Offset(18.dp.toPx(), size.height - 18.dp.toPx())
        ).forEach { pos ->
            drawCircle(palette.ink.copy(alpha = 0.85f), radius = rivetR, center = pos)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top Row: Bold Marathon Issuer Pill + Capability Icon (only shows Contactless if actually NFC/Bridge!)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = palette.badgeBg,
                shape = RoundedCornerShape(7.dp)
            ) {
                Text(
                    text = pass.issuer.uppercase(),
                    style = TextStyle(
                        fontFamily = OrbitronFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        letterSpacing = 1.4.sp
                    ),
                    color = palette.badgeText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isArmed) {
                    Surface(
                        color = MarathonVermilion,
                        shape = RoundedCornerShape(7.dp),
                        border = BorderStroke(1.8.dp, graphicInk)
                    ) {
                        Text(
                            text = "LIVE",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                Icon(
                    imageVector = when {
                        pass.isNfcEnabled || pass.category == PassCategory.WALLET_SHORTCUT -> Icons.Filled.Contactless
                        pass.barcodeType != BarcodeType.NONE || pass.backBarcodeType != BarcodeType.NONE -> Icons.Filled.QrCode2
                        else -> iconForCategory(pass.category)
                    },
                    contentDescription = pass.category.displayName,
                    tint = palette.ink,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // Middle Row: ONLY show Hardware Chip if pass.hasChip is true!
        // Show Extracted Custom Symbol (3D embossed Marathon style) and/or Front Embossed QR!
        val hasFrontQr = pass.barcodeType.is2DSquare && pass.barcodeValue.isNotBlank()
        val hasCustomSymbol = pass.customSymbolData.isNotBlank()

        Column(verticalArrangement = Arrangement.spacedBy(if (hasFrontQr) 6.dp else 10.dp)) {
            if (pass.hasChip || hasFrontQr || hasCustomSymbol) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (pass.hasChip) Arrangement.SpaceBetween else Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (pass.hasChip) {
                        StylizedHardwareChip(
                            inkColor = graphicInk,
                            coreColor = palette.slabCore
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (hasCustomSymbol) {
                            EmbossedCustomSymbol(
                                glyphData = pass.customSymbolData,
                                faceColor = palette.ink,
                                accentColor = palette.accent,
                                highlightColor = embossHighlight,
                                sidewallColor = embossSidewall,
                                shadowColor = embossShadow,
                                sizeDp = if (hasFrontQr) 46.dp else 58.dp
                            )
                        }

                        if (hasFrontQr) {
                            EmbossedQrCode(
                                content = pass.barcodeValue,
                                faceColor = palette.ink,
                                highlightColor = embossHighlight,
                                sidewallColor = embossSidewall,
                                shadowColor = embossShadow
                            )
                        }
                    }
                }
            }

            EmbossedText(
                text = embossedNumber,
                style = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    letterSpacing = 2.sp
                ),
                faceColor = palette.ink,
                highlightColor = embossHighlight,
                sidewallColor = embossSidewall,
                shadowColor = embossShadow
            )
        }

        // Bottom Row: Embossed Card Title + Embossed Industrial Stamp
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(modifier = Modifier.weight(1f)) {
                EmbossedText(
                    text = pass.title.uppercase(),
                    style = TextStyle(
                        fontFamily = OrbitronFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        letterSpacing = 1.1.sp
                    ),
                    faceColor = palette.ink,
                    highlightColor = embossHighlight,
                    sidewallColor = embossSidewall,
                    shadowColor = embossShadow
                )
            }

            val rightStamp = when {
                pass.isNfcEnabled -> "ATC ${"%03d".format(pass.atc)}"
                pass.fields.isNotEmpty() -> {
                    val first = pass.fields.entries.first()
                    "${first.key} ${first.value}".take(14)
                }
                else -> pass.category.shortLabel.uppercase()
            }
            EmbossedText(
                text = rightStamp.uppercase(),
                style = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    letterSpacing = 0.9.sp
                ),
                faceColor = palette.ink.copy(alpha = 0.92f),
                highlightColor = embossHighlight,
                sidewallColor = embossSidewall,
                shadowColor = embossShadow
            )
        }
    }
}

@Composable
private fun CardBackFaceContent(
    pass: WalletPass,
    palette: MarathonCardPalette,
    embossedNumber: String,
    embossHighlight: Color,
    embossSidewall: Color,
    embossShadow: Color,
    graphicInk: Color,
    modifier: Modifier = Modifier
) {
    val hasBackQr = pass.backBarcodeType.is2DSquare && pass.backBarcodeValue.isNotBlank()
    val hasBackLinear = pass.backBarcodeType != BarcodeType.NONE &&
        !pass.backBarcodeType.is2DSquare &&
        pass.backBarcodeValue.isNotBlank()

    Box(modifier = modifier) {
        // Mirrored 3-color Marathon layout on the card back + subtle technical border
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawMarathonThreeColorBackground(
                layout = pass.colorLayout,
                primary = palette.primary,
                secondary = palette.secondary,
                accent = palette.accent,
                seamInk = graphicInk,
                mirrored = true
            )
            val inset = 9.dp.toPx()
            drawRoundRect(
                color = palette.ink.copy(alpha = 0.25f),
                topLeft = Offset(inset, inset),
                size = Size(size.width - inset * 2, size.height - inset * 2),
                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                style = Stroke(width = 2.dp.toPx())
            )
        }

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Optional stylized magnetic stripe when detected or enabled
            if (pass.hasMagstripe) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 18.dp)
                        .height(34.dp)
                        .background(graphicInk)
                )
            } else {
                Spacer(modifier = Modifier.height(14.dp))
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = palette.badgeBg,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "BACK · ${pass.issuer.uppercase().take(18)}",
                            style = TextStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                letterSpacing = 1.1.sp
                            ),
                            color = palette.badgeText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }

                    if (embossedNumber.isNotBlank()) {
                        EmbossedText(
                            text = embossedNumber,
                            style = TextStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                letterSpacing = 1.6.sp
                            ),
                            faceColor = palette.ink,
                            highlightColor = embossHighlight,
                            sidewallColor = embossSidewall,
                            shadowColor = embossShadow
                        )
                    }

                    val backCopy = pass.backNotes.ifBlank {
                        if (hasBackLinear) "${pass.backBarcodeType.displayName}: ${pass.backBarcodeValue}"
                        else pass.notes.ifBlank { pass.subtitle }
                    }
                    if (backCopy.isNotBlank()) {
                        Text(
                            text = backCopy,
                            style = TextStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 10.sp
                            ),
                            color = palette.ink.copy(alpha = 0.85f),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (hasBackQr) {
                    Spacer(modifier = Modifier.size(10.dp))
                    EmbossedQrCode(
                        content = pass.backBarcodeValue,
                        faceColor = palette.ink,
                        highlightColor = embossHighlight,
                        sidewallColor = embossSidewall,
                        shadowColor = embossShadow,
                        sizeDp = 70.dp
                    )
                }
            }

            if (hasBackLinear) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White)
                        .border(2.dp, graphicInk, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${pass.backBarcodeType.displayName.uppercase()}  ·  ${pass.backBarcodeValue}",
                        style = TextStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            letterSpacing = 1.sp
                        ),
                        color = graphicInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

/**
 * Independent 3D orientation controller for a single card/chip/tag/coin.
 * Always initializes presenting the front face (Quat3D.IDENTITY) and allows unrestricted
 * free 3D rotation in ANY direction (horizontal, vertical, diagonal) with zero gyroscope coupling.
 *
 * Tap-to-Focus-and-Zoom Face Lock:
 * - Tapping when unlocked smoothly focuses squarely onto whichever face (front or back) is currently
 *   facing the user, zooms larger, and locks rotation on that face.
 * - Tapping again returns to the standard view and re-enables free 3D rotation.
 */
@Stable
class Card3DRotationController(
    private val scope: CoroutineScope
) {
    var rotation by mutableStateOf(Quat3D.IDENTITY)
        private set

    var isFaceLocked by mutableStateOf(false)
        private set

    var focusZoom by mutableStateOf(1f)
        private set

    val isShowingBack: Boolean
        get() = rotation.isShowingBack()

    private var animJob: Job? = null
    private var zoomJob: Job? = null

    fun rotateByDrag(dxPx: Float, dyPx: Float, degPerPx: Float = 0.44f) {
        if (isFaceLocked) return
        animJob?.cancel()
        rotation = rotation.rotateByScreenDrag(dxPx, dyPx, degPerPx)
    }

    fun toggleFaceFocusLock() {
        if (!isFaceLocked) {
            val targetFace = if (rotation.isShowingBack()) Quat3D.BACK_FACE else Quat3D.IDENTITY
            isFaceLocked = true
            animateTo(targetFace)
            animateZoomTo(1.34f)
        } else {
            isFaceLocked = false
            animateZoomTo(1.0f)
        }
    }

    fun unlockAndReset() {
        isFaceLocked = false
        animateZoomTo(1.0f)
        animateTo(Quat3D.IDENTITY)
    }

    fun animateToFront() {
        isFaceLocked = false
        animateZoomTo(1.0f)
        animateTo(Quat3D.IDENTITY)
    }

    fun animateFlipFrontBack() {
        val target = if (isShowingBack) Quat3D.IDENTITY else Quat3D.BACK_FACE
        animateTo(target)
    }

    fun animateTo(target: Quat3D) {
        animJob?.cancel()
        val start = rotation
        animJob = scope.launch {
            val progress = Animatable(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.84f, stiffness = 240f)
            ) {
                rotation = Quat3D.slerp(start, target, value)
            }
            rotation = target
        }
    }

    private fun animateZoomTo(targetZoom: Float) {
        zoomJob?.cancel()
        val startZoom = focusZoom
        zoomJob = scope.launch {
            val anim = Animatable(startZoom)
            anim.animateTo(
                targetValue = targetZoom,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 240f)
            ) {
                focusZoom = value
            }
            focusZoom = targetZoom
        }
    }
}

@Composable
fun rememberCard3DRotationController(key: Any? = Unit): Card3DRotationController {
    val scope = rememberCoroutineScope()
    return remember(key) { Card3DRotationController(scope) }
}

/**
 * Real Hardware-Accelerated OpenGL ES 3D Asset Model Stage.
 * Always presents the front face initially, supports free 360° rotation in ANY direction,
 * and supports Tap-to-Focus-and-Zoom Face Lock (tap to zoom & lock onto front/back face;
 * tap again to return to standard view and unlock rotation).
 */
@Composable
fun Interactive3DCardStage(
    pass: WalletPass,
    isArmed: Boolean = false,
    controller: Card3DRotationController = rememberCard3DRotationController(pass.id),
    modifier: Modifier = Modifier
) {
    val currentRotation = controller.rotation
    val currentZoom = controller.focusZoom
    val locked = controller.isFaceLocked

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1.30f)
            .pointerInput(controller) {
                detectTapGestures(
                    onTap = { controller.toggleFaceFocusLock() },
                    onDoubleTap = { controller.unlockAndReset() }
                )
            }
            .pointerInput(controller) {
                detectDragGestures { change, dragAmount ->
                    if (!controller.isFaceLocked) {
                        change.consume()
                        controller.rotateByDrag(dragAmount.x, dragAmount.y)
                    }
                }
            }
    ) {
        AndroidView(
            factory = { ctx -> Card3DTextureView(ctx) },
            update = { view ->
                view.updateScene(
                    instances = listOf(
                        Card3DInstanceState(
                            pass = pass,
                            isArmed = isArmed,
                            posX = 0f,
                            posY = 0f,
                            posZ = 0f,
                            rotation = currentRotation,
                            scale = 1.0f,
                            focusZoom = currentZoom,
                            alpha = 1.0f
                        )
                    ),
                    fitHalfW = 1.16f,
                    fitHalfH = 0.96f
                )
            },
            modifier = Modifier.fillMaxSize()
        )

        if (locked) {
            Surface(
                color = Color(0xD90B0D12),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.5.dp, MarathonVolt),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 6.dp)
            ) {
                Text(
                    text = if (controller.isShowingBack) "BACK FOCUSED · TAP TO UNLOCK" else "FRONT FOCUSED · TAP TO UNLOCK",
                    style = MaterialTheme.typography.labelSmall,
                    color = MarathonVolt,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
fun BarcodeMatrixView(
    content: String,
    type: BarcodeType,
    modifier: Modifier = Modifier
) {
    if (content.isBlank() || type == BarcodeType.NONE) return

    var bitmap by remember(content, type) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(content, type) {
        bitmap = withContext(Dispatchers.Default) {
            BarcodeEngine.generateBarcodeBitmap(content, type, 720, 720)
        }
    }

    val accent = MaterialTheme.colorScheme.outline
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White)
                .border(2.5.dp, accent, RoundedCornerShape(14.dp))
                .padding(14.dp),
            contentAlignment = Alignment.Center
        ) {
            val bmp = bitmap
            if (bmp != null) {
                val isSquare = type.is2DSquare
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "${type.displayName} scannable barcode",
                    contentScale = ContentScale.Fit,
                    modifier = if (isSquare) {
                        Modifier.size(200.dp)
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                    }
                )
            } else {
                Text(
                    text = "Encoding ${type.displayName}...",
                    color = Color.Black,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "${type.displayName.uppercase()}  ·  $content",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun NfcPulseField(
    accentColor: Color,
    isLive: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "nfc_pulse")
    val pulse1 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "p1"
    )
    val pulse2 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, delayMillis = 600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "p2"
    )
    val pulse3 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, delayMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "p3"
    )

    Box(modifier = modifier.size(168.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val maxR = size.minDimension / 2f
            if (isLive) {
                listOf(pulse1, pulse2, pulse3).forEach { p ->
                    drawCircle(
                        color = accentColor.copy(alpha = (1f - p) * 0.82f),
                        radius = maxR * p,
                        style = Stroke(width = 3.5.dp.toPx())
                    )
                }
            } else {
                drawCircle(
                    color = accentColor.copy(alpha = 0.30f),
                    radius = maxR * 0.65f,
                    style = Stroke(width = 2.6.dp.toPx())
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = accentColor.copy(alpha = 0.18f),
            border = BorderStroke(2.4.dp, accentColor),
            modifier = Modifier.size(72.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.Contactless,
                    contentDescription = "NFC Contactless Field",
                    tint = accentColor,
                    modifier = Modifier.size(38.dp)
                )
            }
        }
    }
}
