package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.example.data.model.BarcodeType
import com.example.data.model.HoloSkinStyle
import com.example.data.model.PassCategory
import com.example.data.model.WalletPass
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.MarathonCobalt
import com.example.ui.theme.MarathonCyan
import com.example.ui.theme.MarathonSolar
import com.example.ui.theme.MarathonVermilion
import com.example.ui.theme.MarathonVolt
import com.example.ui.theme.OrbitronFontFamily
import com.example.util.BarcodeEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
        // Outer cast drop shadow on card surface
        Text(
            text = text,
            style = style,
            color = shadowColor,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.offset(x = 2.0.dp, y = 2.7.dp)
        )
        // Tight extruded lower-right sidewall for physical stamped thickness
        Text(
            text = text,
            style = style,
            color = sidewallColor,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.offset(x = 1.0.dp, y = 1.4.dp)
        )
        // Crisp top-left raised bevel highlight edge
        Text(
            text = text,
            style = style,
            color = highlightColor,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.offset(x = (-1.0).dp, y = (-1.0).dp)
        )
        // Clean solid matte raised top face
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
        // Offset graphic shadow
        drawRoundRect(
            color = Color(0xFF0B0D12).copy(alpha = 0.35f),
            topLeft = Offset(2.dp.toPx(), 2.5.dp.toPx()),
            size = size,
            cornerRadius = corner
        )
        // Crisp bright chalk-titanium graphic pad fill
        drawRoundRect(
            color = Color(0xFFF6F8FB),
            size = size,
            cornerRadius = corner
        )
        // Bold Marathon graphic line-art contact pads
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
 * 3D embossed QR code rendered natively on the card front in the exact same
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
    modifier: Modifier = Modifier
) {
    val qrMatrix = remember(content) { BarcodeEngine.encodeQrMatrix(content) } ?: return

    Canvas(modifier = modifier.size(66.dp)) {
        val count = qrMatrix.size
        if (count <= 0) return@Canvas

        // Keep slight padding inside the canvas so cast shadow and top-left bevel never clip
        val pad = 3.dp.toPx()
        val usable = (size.minDimension - pad * 2f).coerceAtLeast(1f)
        val cell = usable / count.toFloat()
        // Tiny overlap (0.45px) fuses adjacent modules cleanly while preserving crisp corners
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

        // 1. Cast drop shadow on the chip face
        drawPass(shadowDx, shadowDy, shadowColor)
        // 2. Tight extruded sidewall giving physical raised thickness
        drawPass(wallDx, wallDy, sidewallColor)
        // 3. Crisp top-left raised bevel highlight
        drawPass(hiDx, hiDy, highlightColor)
        // 4. Clean solid matte raised top face
        drawPass(0f, 0f, faceColor)
    }
}

private fun formatEmbossedCardNumber(pass: WalletPass): String {
    if (pass.virtualTokenId.isNotBlank()) {
        return pass.virtualTokenId.replace("-", "  ")
    }
    val idField = pass.fields.entries.firstOrNull { (k, v) ->
        v.isNotBlank() && (
            k.contains("ID", ignoreCase = true) ||
                k.contains("NO", ignoreCase = true) ||
                k.contains("NUM", ignoreCase = true) ||
                k.contains("#") ||
                k.contains("CODE", ignoreCase = true)
            )
    }?.value?.trim()
    if (!idField.isNullOrBlank()) {
        return idField.uppercase().take(24)
    }
    if (pass.category == PassCategory.WALLET_SHORTCUT) {
        return "SYS   ••••   ••••   PAY"
    }
    val cleanBarcode = pass.barcodeValue.filter { it.isLetterOrDigit() }.uppercase()
    if (cleanBarcode.length >= 6) {
        return cleanBarcode.take(16).chunked(4).joinToString("  ")
    }
    val hexSeed = pass.id.replace("-", "").uppercase().take(12)
    return "KID  ${hexSeed.chunked(4).joinToString("  ")}"
}

private data class MarathonCardPalette(
    val faceTop: Color,
    val faceBottom: Color,
    val ink: Color,
    val badgeBg: Color,
    val badgeText: Color,
    val slabCore: Color,
    val slabWall: Color,
    val isBrightFace: Boolean
)

/**
 * Resolves a pass's stored hex colors into a bright, vivid Marathon graphic-pop palette.
 * Legacy dark-navy cards already saved in an encrypted vault are automatically lifted into
 * crisp high-luminance Marathon colorways so every card pops with unmistakable visual energy.
 */
private fun resolveMarathonPalette(pass: WalletPass): MarathonCardPalette {
    val rawPrimary = Color(pass.primaryHex)
    val rawSecondary = Color(pass.secondaryHex)
    val rawAccent = Color(pass.accentHex)

    val (topColor, bottomColor, coreStripe) = if (rawPrimary.luminance() < 0.14f) {
        // Lift legacy dark card bases into bright signature Marathon graphic colorways
        when (pass.category) {
            PassCategory.WALLET_SHORTCUT -> Triple(MarathonVolt, Color(0xFFB5F200), Color(0xFF0B0D12))
            PassCategory.CONTACTLESS_TOKEN -> Triple(MarathonCyan, Color(0xFF00C4FF), MarathonVolt)
            PassCategory.TRANSIT_ACCESS -> Triple(MarathonVermilion, Color(0xFFFF5E1A), MarathonVolt)
            PassCategory.BOARDING_PASS -> Triple(Color(0xFFF3F6FA), Color(0xFFE1E8F2), MarathonCobalt)
            PassCategory.EVENT_TICKET -> Triple(MarathonCobalt, Color(0xFF2B74FF), MarathonVolt)
            PassCategory.LOYALTY_GIFT -> Triple(MarathonSolar, Color(0xFFFFD000), MarathonVermilion)
            PassCategory.PERSONAL_INFO -> Triple(Color(0xFFE8FFF4), Color(0xFFCCFFE8), Color(0xFF0B0D12))
        }
    } else {
        Triple(rawPrimary, rawSecondary, rawAccent)
    }

    val isBright = topColor.luminance() > 0.38f
    val ink = if (isBright) Color(0xFF0B0D12) else Color(0xFFFFFFFF)
    val badgeBg = if (isBright) Color(0xFF0B0D12) else Color(0xFFFFFFFF)
    val badgeText = if (isBright) topColor else Color(0xFF0B0D12)
    val slabWall = if (isBright) {
        lerp(topColor, Color(0xFF0B0D12), 0.24f)
    } else {
        lerp(topColor, Color(0xFF0B0D12), 0.34f)
    }
    val resolvedCore = if (coreStripe == topColor) {
        if (isBright) Color(0xFF0B0D12) else MarathonVolt
    } else {
        coreStripe
    }

    return MarathonCardPalette(
        faceTop = topColor,
        faceBottom = bottomColor,
        ink = ink,
        badgeBg = badgeBg,
        badgeText = badgeText,
        slabCore = resolvedCore,
        slabWall = slabWall,
        isBrightFace = isBright
    )
}

@Composable
fun HoloPassCard(
    pass: WalletPass,
    modifier: Modifier = Modifier,
    isArmed: Boolean = false,
    @Suppress("UNUSED_PARAMETER") tiltFraction: Float = 0f,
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

    val embossedNumber = remember(pass.id, pass.virtualTokenId, pass.barcodeValue, pass.category) {
        formatEmbossedCardNumber(pass)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = slabThicknessDp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        // --- 1. THICK HEAVY EXTRUDED MARATHON HARDWARE CHIP BODY ---
        // Grounded solid matte base block with bold black graphic ink border
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.586f)
                .offset(y = slabThicknessDp)
                .shadow(
                    elevation = elevationDp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = 0.45f),
                    spotColor = Color.Black.copy(alpha = 0.50f)
                )
                .clip(shape)
                .background(Color(0xFF161920))
                .border(
                    width = 2.6.dp,
                    color = graphicInk,
                    shape = shape
                )
        )

        // Bright graphic accent core band laminated inside the thick slab
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.586f)
                .offset(y = slabThicknessDp * 0.58f)
                .clip(shape)
                .background(palette.slabCore)
                .border(
                    width = 2.2.dp,
                    color = graphicInk,
                    shape = shape
                )
        )

        // Upper colored hardware collar with bold milled grip ticks
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.586f)
                .offset(y = slabThicknessDp * 0.30f)
                .clip(shape)
                .background(palette.slabWall)
                .border(
                    width = 2.2.dp,
                    color = graphicInk,
                    shape = shape
                )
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

        // --- 2. BRIGHT MATTE MARATHON TOP FACE WITH THICK GRAPHIC LINE ART ---
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.586f)
                .clip(shape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(palette.faceTop, palette.faceBottom),
                        start = Offset(0f, 0f),
                        end = Offset(720f, 520f)
                    )
                )
                .border(
                    width = if (isArmed) 3.4.dp else 2.8.dp,
                    color = outerBorderColor,
                    shape = shape
                )
        ) {
            // Bold Marathon Swiss-Industrial Graphic Line-Art Layer (crisp matte vector feel)
            Canvas(modifier = Modifier.fillMaxSize()) {
                val lineInk = palette.ink.copy(alpha = 0.22f)
                val strongInk = palette.ink.copy(alpha = 0.42f)
                val boldStroke = 2.6.dp.toPx()

                when (pass.skinStyle) {
                    HoloSkinStyle.CIRCUIT_PRISM -> {
                        // Bold geometric signal trace + registration node
                        drawLine(lineInk, Offset(size.width * 0.58f, 0f), Offset(size.width * 0.58f, size.height * 0.34f), boldStroke, StrokeCap.Round)
                        drawLine(lineInk, Offset(size.width * 0.58f, size.height * 0.34f), Offset(size.width * 0.74f, size.height * 0.54f), boldStroke, StrokeCap.Round)
                        drawLine(lineInk, Offset(size.width * 0.74f, size.height * 0.54f), Offset(size.width, size.height * 0.54f), boldStroke, StrokeCap.Round)
                        drawCircle(strongInk, radius = 7.dp.toPx(), center = Offset(size.width * 0.74f, size.height * 0.54f), style = Stroke(width = boldStroke))
                        // Marathon diagonal hazard bars at top-right edge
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
                        // Iconic Marathon crosshair target ring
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

                // Thick Swiss-industrial recessed inner frame border
                val inset = 9.dp.toPx()
                drawRoundRect(
                    color = palette.ink.copy(alpha = 0.28f),
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - inset * 2, size.height - inset * 2),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx())
                )

                // Bold Marathon corner rivet dots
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
                // Top Row: Bold Marathon Issuer Pill + Contactless Glyph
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
                            imageVector = if (pass.isNfcEnabled || pass.category == PassCategory.WALLET_SHORTCUT) {
                                Icons.Filled.Contactless
                            } else if (pass.barcodeType != BarcodeType.NONE) {
                                Icons.Filled.QrCode2
                            } else {
                                iconForCategory(pass.category)
                            },
                            contentDescription = pass.category.displayName,
                            tint = palette.ink,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // Middle Row: Hardware Chip (+ Front Embossed QR when present) & Full-Width Embossed Numbering
                val hasFrontQr = pass.barcodeType == BarcodeType.QR_CODE && pass.barcodeValue.isNotBlank()
                val embossHighlight = if (palette.isBrightFace) {
                    Color.White.copy(alpha = 0.85f)
                } else {
                    Color.White.copy(alpha = 0.45f)
                }
                val embossSidewall = if (palette.isBrightFace) {
                    Color(0xFF0B0D12).copy(alpha = 0.50f)
                } else {
                    Color(0xFF0B0D12).copy(alpha = 0.88f)
                }
                val embossShadow = if (palette.isBrightFace) {
                    Color(0xFF0B0D12).copy(alpha = 0.32f)
                } else {
                    Color(0xFF0B0D12).copy(alpha = 0.60f)
                }

                Column(verticalArrangement = Arrangement.spacedBy(if (hasFrontQr) 6.dp else 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StylizedHardwareChip(
                            inkColor = graphicInk,
                            coreColor = palette.slabCore
                        )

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
                val isSquare = type == BarcodeType.QR_CODE || type == BarcodeType.AZTEC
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
