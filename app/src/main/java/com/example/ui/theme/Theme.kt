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
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class AmanahExtendedColors(
    val paid: Color = StatusPaid,
    val unpaid: Color = StatusUnpaid,
    val partial: Color = StatusPartial,
    val gold: Color = GoldTertiary
)

val LocalAmanahExtendedColors = staticCompositionLocalOf { AmanahExtendedColors() }

object AmanahThemeColors {
    val current: AmanahExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalAmanahExtendedColors.current
}

private val AmanahShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp)
)

private val AmanahLightColorScheme = lightColorScheme(
    primary = EmeraldPrimary,
    onPrimary = EmeraldOnPrimary,
    primaryContainer = EmeraldPrimaryContainer,
    onPrimaryContainer = EmeraldOnPrimaryContainer,
    secondary = EmeraldSecondary,
    onSecondary = EmeraldOnSecondary,
    secondaryContainer = EmeraldSecondaryContainer,
    onSecondaryContainer = EmeraldOnSecondaryContainer,
    tertiary = GoldTertiary,
    onTertiary = Color.White,
    tertiaryContainer = GoldTertiaryContainer,
    onTertiaryContainer = GoldOnTertiaryContainer,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant
)

private val AmanahDarkColorScheme = darkColorScheme(
    primary = EmeraldDarkPrimary,
    onPrimary = EmeraldDarkOnPrimary,
    primaryContainer = EmeraldPrimary,
    onPrimaryContainer = Color.White,
    secondary = EmeraldSecondaryContainer,
    onSecondary = EmeraldOnSecondaryContainer,
    secondaryContainer = Color(0xFF354B3F),
    onSecondaryContainer = Color(0xFFCEE9D8),
    tertiary = GoldTertiaryContainer,
    onTertiary = GoldOnTertiaryContainer,
    background = DarkBackground,
    onBackground = Color(0xFFE1E3DF),
    surface = DarkSurface,
    onSurface = Color(0xFFE1E3DF),
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant
)

@Composable
fun AmanahTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) AmanahDarkColorScheme else AmanahLightColorScheme
    val extendedColors = if (darkTheme) {
        AmanahExtendedColors(
            paid = StatusPaidDark,
            unpaid = StatusUnpaidDark,
            partial = StatusPartialDark,
            gold = GoldDarkAccent
        )
    } else {
        AmanahExtendedColors(
            paid = StatusPaid,
            unpaid = StatusUnpaid,
            partial = StatusPartial,
            gold = GoldTertiary
        )
    }

    CompositionLocalProvider(LocalAmanahExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = AmanahShapes,
            content = content
        )
    }
}
