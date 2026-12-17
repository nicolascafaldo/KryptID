package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.example.data.model.HudThemePreset

// Solid Mode Backgrounds
val LightSolidWhite = Color(0xFFFFFFFF)
val LightCardSurface = Color(0xFFF3F5F9)
val LightCardVariant = Color(0xFFE6EAF2)
val LightInk = Color(0xFF0B0D12)
val LightMutedInk = Color(0xFF475061)
val LightOutline = Color(0xFF1F2430)
val LightOutlineVariant = Color(0xFFD2D8E4)

val DarkCharcoalBg = Color(0xFF32363F)
val DarkCharcoalSurface = Color(0xFF3D424D)
val DarkCharcoalVariant = Color(0xFF494F5C)
val DarkInk = Color(0xFFFFFFFF)
val DarkMutedInk = Color(0xFFCED5E2)
val DarkOutline = Color(0xFF606878)
val DarkOutlineVariant = Color(0xFF4B5261)

// Bright Marathon Signature Graphic-Pop Accents
val MarathonVolt = Color(0xFFC8FF00)
val MarathonVermilion = Color(0xFFFF3B00)
val MarathonCobalt = Color(0xFF0057FF)
val MarathonCyan = Color(0xFF00ECFF)
val MarathonSolar = Color(0xFFFFE600)
val MarathonMagenta = Color(0xFFFF006E)
val MarathonMint = Color(0xFF00F5A0)
val MarathonIce = Color(0xFFF5F8FC)

// Bright High-Contrast Light Mode Accents (vivid on Solid White)
val LightMarathonVermilion = Color(0xFFFF3B00)
val LightMarathonCobalt = Color(0xFF0052FF)
val LightMarathonMagenta = Color(0xFFE6005C)
val LightMarathonTeal = Color(0xFF0099B8)
val LightMarathonAmber = Color(0xFFFF6D00)

fun colorSchemeForPreset(
    preset: HudThemePreset,
    darkTheme: Boolean = true
): ColorScheme {
    if (!darkTheme) {
        return when (preset) {
            HudThemePreset.MARATHON_TACTICAL -> lightColorScheme(
                primary = LightMarathonVermilion,
                onPrimary = Color.White,
                primaryContainer = MarathonVolt,
                onPrimaryContainer = LightInk,
                secondary = LightMarathonCobalt,
                onSecondary = Color.White,
                secondaryContainer = Color(0xFFD8E6FF),
                onSecondaryContainer = Color(0xFF002066),
                tertiary = LightMarathonTeal,
                onTertiary = Color.White,
                tertiaryContainer = Color(0xFFC8F7FF),
                onTertiaryContainer = Color(0xFF003540),
                background = LightSolidWhite,
                onBackground = LightInk,
                surface = LightCardSurface,
                onSurface = LightInk,
                surfaceVariant = LightCardVariant,
                onSurfaceVariant = LightMutedInk,
                outline = LightOutline,
                outlineVariant = LightOutlineVariant,
                error = Color(0xFFE5002B),
                onError = Color.White
            )

            HudThemePreset.SYNTH_FUSION -> lightColorScheme(
                primary = LightMarathonCobalt,
                onPrimary = Color.White,
                primaryContainer = MarathonVolt,
                onPrimaryContainer = LightInk,
                secondary = LightMarathonVermilion,
                onSecondary = Color.White,
                secondaryContainer = Color(0xFFFFDFD4),
                onSecondaryContainer = Color(0xFF661400),
                tertiary = LightMarathonMagenta,
                onTertiary = Color.White,
                tertiaryContainer = Color(0xFFFFD6E8),
                onTertiaryContainer = Color(0xFF5C0028),
                background = LightSolidWhite,
                onBackground = LightInk,
                surface = LightCardSurface,
                onSurface = LightInk,
                surfaceVariant = LightCardVariant,
                onSurfaceVariant = LightMutedInk,
                outline = LightOutline,
                outlineVariant = LightOutlineVariant,
                error = Color(0xFFE5002B),
                onError = Color.White
            )

            HudThemePreset.EDGERUNNERS_NEON -> lightColorScheme(
                primary = LightMarathonMagenta,
                onPrimary = Color.White,
                primaryContainer = MarathonSolar,
                onPrimaryContainer = LightInk,
                secondary = LightMarathonAmber,
                onSecondary = Color.White,
                secondaryContainer = Color(0xFFFFE4C4),
                onSecondaryContainer = Color(0xFF592400),
                tertiary = LightMarathonTeal,
                onTertiary = Color.White,
                tertiaryContainer = Color(0xFFC9F9F0),
                onTertiaryContainer = Color(0xFF003B32),
                background = LightSolidWhite,
                onBackground = LightInk,
                surface = LightCardSurface,
                onSurface = LightInk,
                surfaceVariant = LightCardVariant,
                onSurfaceVariant = LightMutedInk,
                outline = LightOutline,
                outlineVariant = LightOutlineVariant,
                error = Color(0xFFE5002B),
                onError = Color.White
            )

            HudThemePreset.TRON_GRID -> lightColorScheme(
                primary = LightMarathonTeal,
                onPrimary = Color.White,
                primaryContainer = Color(0xFFC4F6FF),
                onPrimaryContainer = LightInk,
                secondary = LightMarathonCobalt,
                onSecondary = Color.White,
                secondaryContainer = Color(0xFFD8E6FF),
                onSecondaryContainer = Color(0xFF002066),
                tertiary = LightMarathonAmber,
                onTertiary = Color.White,
                tertiaryContainer = Color(0xFFFFE4C4),
                onTertiaryContainer = Color(0xFF592400),
                background = LightSolidWhite,
                onBackground = LightInk,
                surface = LightCardSurface,
                onSurface = LightInk,
                surfaceVariant = LightCardVariant,
                onSurfaceVariant = LightMutedInk,
                outline = LightOutline,
                outlineVariant = LightOutlineVariant,
                error = Color(0xFFE5002B),
                onError = Color.White
            )
        }
    }

    return when (preset) {
        HudThemePreset.MARATHON_TACTICAL -> darkColorScheme(
            primary = MarathonVolt,
            onPrimary = LightInk,
            primaryContainer = Color(0xFF3E4A10),
            onPrimaryContainer = MarathonVolt,
            secondary = MarathonCyan,
            onSecondary = LightInk,
            secondaryContainer = Color(0xFF103F4D),
            onSecondaryContainer = MarathonCyan,
            tertiary = MarathonVermilion,
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFF541C0E),
            onTertiaryContainer = Color(0xFFFFB299),
            background = DarkCharcoalBg,
            onBackground = DarkInk,
            surface = DarkCharcoalSurface,
            onSurface = DarkInk,
            surfaceVariant = DarkCharcoalVariant,
            onSurfaceVariant = DarkMutedInk,
            outline = DarkOutline,
            outlineVariant = DarkOutlineVariant,
            error = MarathonVermilion,
            onError = Color.White
        )

        HudThemePreset.SYNTH_FUSION -> darkColorScheme(
            primary = MarathonVolt,
            onPrimary = LightInk,
            primaryContainer = Color(0xFF3E4A10),
            onPrimaryContainer = MarathonVolt,
            secondary = MarathonCyan,
            onSecondary = LightInk,
            secondaryContainer = Color(0xFF103F4D),
            onSecondaryContainer = MarathonCyan,
            tertiary = MarathonMagenta,
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFF541432),
            onTertiaryContainer = Color(0xFFFFA6CE),
            background = DarkCharcoalBg,
            onBackground = DarkInk,
            surface = DarkCharcoalSurface,
            onSurface = DarkInk,
            surfaceVariant = DarkCharcoalVariant,
            onSurfaceVariant = DarkMutedInk,
            outline = DarkOutline,
            outlineVariant = DarkOutlineVariant,
            error = MarathonVermilion,
            onError = Color.White
        )

        HudThemePreset.EDGERUNNERS_NEON -> darkColorScheme(
            primary = MarathonSolar,
            onPrimary = LightInk,
            primaryContainer = Color(0xFF4A430D),
            onPrimaryContainer = MarathonSolar,
            secondary = MarathonMagenta,
            onSecondary = Color.White,
            secondaryContainer = Color(0xFF541432),
            onSecondaryContainer = Color(0xFFFFA6CE),
            tertiary = MarathonMint,
            onTertiary = LightInk,
            tertiaryContainer = Color(0xFF0E4738),
            onTertiaryContainer = MarathonMint,
            background = DarkCharcoalBg,
            onBackground = DarkInk,
            surface = DarkCharcoalSurface,
            onSurface = DarkInk,
            surfaceVariant = DarkCharcoalVariant,
            onSurfaceVariant = DarkMutedInk,
            outline = DarkOutline,
            outlineVariant = DarkOutlineVariant,
            error = MarathonVermilion,
            onError = Color.White
        )

        HudThemePreset.TRON_GRID -> darkColorScheme(
            primary = MarathonCyan,
            onPrimary = LightInk,
            primaryContainer = Color(0xFF104252),
            onPrimaryContainer = MarathonCyan,
            secondary = MarathonIce,
            onSecondary = LightInk,
            secondaryContainer = Color(0xFF323C4A),
            onSecondaryContainer = MarathonIce,
            tertiary = MarathonVermilion,
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFF541C0E),
            onTertiaryContainer = Color(0xFFFFB299),
            background = DarkCharcoalBg,
            onBackground = DarkInk,
            surface = DarkCharcoalSurface,
            onSurface = DarkInk,
            surfaceVariant = DarkCharcoalVariant,
            onSurfaceVariant = DarkMutedInk,
            outline = DarkOutline,
            outlineVariant = DarkOutlineVariant,
            error = MarathonVermilion,
            onError = Color.White
        )
    }
}
