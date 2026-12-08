package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val JaipurLightColorScheme = lightColorScheme(
    primary = RosePink,
    onPrimary = PureWhite,
    primaryContainer = BabyPink,
    onPrimaryContainer = DarkCharcoal,
    secondary = MintGreenText,
    onSecondary = PureWhite,
    secondaryContainer = MintGreen,
    onSecondaryContainer = MintGreenText,
    tertiary = RosePinkDark,
    onTertiary = PureWhite,
    tertiaryContainer = SoftPink,
    onTertiaryContainer = DarkCharcoal,
    background = PureWhite,
    onBackground = DarkCharcoal,
    surface = PureWhite,
    onSurface = DarkCharcoal,
    surfaceVariant = SoftPink,
    onSurfaceVariant = SecondaryGrey,
    surfaceContainerLowest = PureWhite,
    surfaceContainerLow = SoftPink,
    surfaceContainer = SoftPink,
    surfaceContainerHigh = BabyPink,
    outline = SoftPinkBorder,
    outlineVariant = BabyPink,
    error = AbsentText,
    onError = PureWhite,
    errorContainer = AbsentBg,
    onErrorContainer = AbsentText
)

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun JaipurArtJewellersTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = JaipurLightColorScheme,
        typography = Typography,
        shapes = AppShapes,
        content = content
    )
}
