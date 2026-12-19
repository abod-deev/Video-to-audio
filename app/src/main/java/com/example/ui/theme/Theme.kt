package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = BurnishedAmber,
    onPrimary = OnBurnishedAmber,
    primaryContainer = BurnishedAmberContainer,
    onPrimaryContainer = OnBurnishedAmberContainer,
    secondary = TitaniumSage,
    onSecondary = OnTitaniumSage,
    secondaryContainer = TitaniumSageContainer,
    onSecondaryContainer = OnTitaniumSageContainer,
    tertiary = VerifiedEmerald,
    onTertiary = OnVerifiedEmerald,
    tertiaryContainer = VerifiedEmeraldContainer,
    onTertiaryContainer = OnVerifiedEmeraldContainer,
    background = ObsidianBackground,
    onBackground = WarmAlabaster,
    surface = ObsidianBackground,
    onSurface = WarmAlabaster,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = BrushedSlate,
    surfaceContainerLowest = ObsidianSurfaceLowest,
    surfaceContainerLow = ObsidianSurfaceLow,
    surfaceContainer = ObsidianSurface,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    surfaceContainerHighest = ObsidianSurfaceHighest,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = StudioCrimson,
    onError = OnStudioCrimson,
    errorContainer = StudioCrimsonContainer,
    onErrorContainer = OnStudioCrimsonContainer,
)

private val LightColorScheme = lightColorScheme(
    primary = DeepBronze,
    onPrimary = OnDeepBronze,
    primaryContainer = DeepBronzeContainer,
    onPrimaryContainer = OnDeepBronzeContainer,
    secondary = DeepTeal,
    onSecondary = OnDeepTeal,
    secondaryContainer = DeepTealContainer,
    onSecondaryContainer = OnDeepTealContainer,
    tertiary = DeepEmerald,
    onTertiary = OnDeepEmerald,
    tertiaryContainer = DeepEmeraldContainer,
    onTertiaryContainer = OnDeepEmeraldContainer,
    background = PaperBackground,
    onBackground = EspressoInk,
    surface = PaperBackground,
    onSurface = EspressoInk,
    surfaceVariant = PaperSurfaceHigh,
    onSurfaceVariant = WarmStoneText,
    surfaceContainerLowest = PaperSurfaceLowest,
    surfaceContainerLow = PaperSurfaceLow,
    surfaceContainer = PaperSurface,
    surfaceContainerHigh = PaperSurfaceHigh,
    surfaceContainerHighest = PaperSurfaceHighest,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = DeepCrimson,
    onError = OnDeepCrimson,
    errorContainer = DeepCrimsonContainer,
    onErrorContainer = OnDeepCrimsonContainer,
)

val GhilafShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun GhilafTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = GhilafTypography,
        shapes = GhilafShapes,
        content = content,
    )
}
