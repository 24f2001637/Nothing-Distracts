package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.example.model.ThemePreference

private val NothingDarkColorScheme = darkColorScheme(
    primary = NothingRed,
    onPrimary = NothingPureWhite,
    primaryContainer = NothingRedDarkContainer,
    onPrimaryContainer = NothingWhite,
    secondary = NothingWhite,
    onSecondary = NothingBlack,
    secondaryContainer = NothingGraphite,
    onSecondaryContainer = NothingWhite,
    tertiary = NothingSilver,
    onTertiary = NothingBlack,
    background = NothingBlack,
    onBackground = NothingWhite,
    surface = NothingCarbon,
    onSurface = NothingWhite,
    surfaceVariant = NothingGraphite,
    onSurfaceVariant = NothingSilver,
    outline = NothingDarkBorder,
    outlineVariant = NothingCharcoal,
    error = NothingRed,
    onError = NothingPureWhite
)

private val NothingLightColorScheme = lightColorScheme(
    primary = NothingRed,
    onPrimary = NothingPureWhite,
    primaryContainer = NothingRedLightContainer,
    onPrimaryContainer = NothingRed,
    secondary = NothingInk,
    onSecondary = NothingPureWhite,
    secondaryContainer = NothingStone,
    onSecondaryContainer = NothingInk,
    tertiary = NothingSlate,
    onTertiary = NothingPureWhite,
    background = NothingPaper,
    onBackground = NothingInk,
    surface = NothingPureWhite,
    onSurface = NothingInk,
    surfaceVariant = NothingStone,
    onSurfaceVariant = NothingSlate,
    outline = NothingLightBorder,
    outlineVariant = NothingStone,
    error = NothingRed,
    onError = NothingPureWhite
)

val NothingShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(34.dp)
)

@Composable
fun NothingDistractsTheme(
    themePreference: ThemePreference = ThemePreference.DARK,
    content: @Composable () -> Unit
) {
    val useDark = when (themePreference) {
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = if (useDark) NothingDarkColorScheme else NothingLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = NothingTypography,
        shapes = NothingShapes,
        content = content
    )
}
