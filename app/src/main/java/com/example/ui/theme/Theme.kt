package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = CeruleanPrimary,
    onPrimary = OnCeruleanPrimary,
    primaryContainer = CeruleanPrimaryContainer,
    onPrimaryContainer = OnCeruleanPrimaryContainer,
    secondary = SkySecondary,
    onSecondary = OnSkySecondary,
    secondaryContainer = SkySecondaryContainer,
    onSecondaryContainer = OnSkySecondaryContainer,
    tertiary = CyanTertiary,
    onTertiary = OnCyanTertiary,
    tertiaryContainer = CyanTertiaryContainer,
    onTertiaryContainer = OnCyanTertiaryContainer,
    background = AlabasterBackground,
    onBackground = InkSlate,
    surface = SurfaceWhite,
    onSurface = InkSlate,
    surfaceVariant = SurfaceVariantIce,
    onSurfaceVariant = InkSlateMuted,
    surfaceContainerLowest = SurfaceWhite,
    surfaceContainerLow = SurfaceContainerLow,
    surfaceContainer = SurfaceVariantIce,
    surfaceContainerHigh = SurfaceContainerHigh,
    outline = OutlineIce,
    outlineVariant = OutlineVariantIce,
    error = ErrorCrimson,
    errorContainer = ErrorContainerLight
)

private val DarkColorScheme = darkColorScheme(
    primary = SkyLightPrimary,
    onPrimary = OnCeruleanPrimaryContainer,
    primaryContainer = CeruleanPrimary,
    onPrimaryContainer = OnCeruleanPrimary,
    secondary = SkyLightSecondary,
    onSecondary = OnSkySecondaryContainer,
    secondaryContainer = OnSkySecondaryContainer,
    onSecondaryContainer = SkySecondaryContainer,
    background = DarkBackground,
    onBackground = DarkInk,
    surface = DarkSurface,
    onSurface = DarkInk,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkInkMuted,
    outline = DarkInkMuted
)

val StoreShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MrAliStoreTheme(
    darkTheme: Boolean = false, // Light theme is default as requested
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = StoreShapes,
            content = content
        )
    }
}
