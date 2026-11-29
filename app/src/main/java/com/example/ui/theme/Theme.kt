package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class VidoraExtendedColors(
    val cardElevated: Color,
    val accentGlow: Color,
    val success: Color,
    val warning: Color,
    val subtleBorder: Color,
    val isDark: Boolean,
)

val LocalVidoraColors = staticCompositionLocalOf {
    VidoraExtendedColors(
        cardElevated = VidoraDarkSurfaceElevated,
        accentGlow = VidoraMintAccent,
        success = VidoraSuccess,
        warning = VidoraWarning,
        subtleBorder = VidoraDarkOutline,
        isDark = true,
    )
}

private val VidoraDarkColorScheme = darkColorScheme(
    primary = VidoraMintAccent,
    onPrimary = VidoraOnMintDark,
    primaryContainer = VidoraMintContainerDark,
    onPrimaryContainer = VidoraMintAccent,
    secondary = VidoraMintAccentPressed,
    onSecondary = VidoraOnMintDark,
    secondaryContainer = VidoraDarkSurfaceElevated,
    onSecondaryContainer = VidoraDarkTextPrimary,
    tertiary = VidoraMintAccent,
    onTertiary = VidoraOnMintDark,
    background = VidoraDarkBackground,
    onBackground = VidoraDarkTextPrimary,
    surface = VidoraDarkSurface,
    onSurface = VidoraDarkTextPrimary,
    surfaceVariant = VidoraDarkSurfaceElevated,
    onSurfaceVariant = VidoraDarkTextSecondary,
    surfaceContainerLowest = VidoraDarkBackground,
    surfaceContainerLow = Color(0xFF152033),
    surfaceContainer = VidoraDarkSurface,
    surfaceContainerHigh = VidoraDarkSurfaceElevated,
    surfaceContainerHighest = Color(0xFF2D3E57),
    outline = VidoraDarkOutline,
    outlineVariant = Color(0xFF263448),
    error = VidoraErrorDark,
    onError = Color(0xFF2B0B10),
    errorContainer = VidoraErrorContainerDark,
    onErrorContainer = VidoraErrorDark,
)

private val VidoraLightColorScheme = lightColorScheme(
    primary = VidoraLightAccent,
    onPrimary = VidoraOnMintLight,
    primaryContainer = VidoraMintContainerLight,
    onPrimaryContainer = Color(0xFF064E3B),
    secondary = VidoraMintAccentPressed,
    onSecondary = VidoraOnMintDark,
    secondaryContainer = VidoraLightSurfaceElevated,
    onSecondaryContainer = VidoraLightTextPrimary,
    tertiary = VidoraLightAccent,
    onTertiary = VidoraOnMintLight,
    background = VidoraLightBackground,
    onBackground = VidoraLightTextPrimary,
    surface = VidoraLightSurface,
    onSurface = VidoraLightTextPrimary,
    surfaceVariant = VidoraLightSurfaceElevated,
    onSurfaceVariant = VidoraLightTextSecondary,
    surfaceContainerLowest = VidoraLightSurface,
    surfaceContainerLow = VidoraLightBackground,
    surfaceContainer = VidoraLightSurface,
    surfaceContainerHigh = VidoraLightSurfaceElevated,
    surfaceContainerHighest = Color(0xFFE2E8F0),
    outline = VidoraLightOutline,
    outlineVariant = Color(0xFFE4E7EC),
    error = VidoraErrorLight,
    onError = Color.White,
    errorContainer = VidoraErrorContainerLight,
    onErrorContainer = VidoraErrorLight,
)

val VidoraShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun VidoraTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) VidoraDarkColorScheme else VidoraLightColorScheme
    val extendedColors = if (darkTheme) {
        VidoraExtendedColors(
            cardElevated = VidoraDarkSurfaceElevated,
            accentGlow = VidoraMintAccent,
            success = VidoraSuccess,
            warning = VidoraWarning,
            subtleBorder = VidoraDarkOutline,
            isDark = true,
        )
    } else {
        VidoraExtendedColors(
            cardElevated = VidoraLightSurfaceElevated,
            accentGlow = VidoraMintAccent,
            success = VidoraSuccessLight,
            warning = VidoraWarning,
            subtleBorder = VidoraLightOutline,
            isDark = false,
        )
    }

    CompositionLocalProvider(LocalVidoraColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = VidoraTypography,
            shapes = VidoraShapes,
            content = content,
        )
    }
}
