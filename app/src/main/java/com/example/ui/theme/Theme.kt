package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class ThemePreference {
    DARK,
    LIGHT,
    SYSTEM,
}

private val UniversDarkColorScheme = darkColorScheme(
    primary = AuroraCyan,
    onPrimary = ObsidianVoid,
    primaryContainer = AuroraCyanDark,
    onPrimaryContainer = AuroraCyan,
    secondary = CelestialIndigo,
    onSecondary = ObsidianVoid,
    secondaryContainer = CelestialIndigoDark,
    onSecondaryContainer = StarlightWhite,
    tertiary = StarlightGold,
    onTertiary = ObsidianVoid,
    tertiaryContainer = StarlightGoldDark,
    onTertiaryContainer = StarlightGold,
    background = ObsidianVoid,
    onBackground = StarlightWhite,
    surface = ObsidianVoid,
    onSurface = StarlightWhite,
    surfaceVariant = ObsidianSurface,
    onSurfaceVariant = StarlightMuted,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = ObsidianDeep,
    surfaceContainer = ObsidianSurface,
    surfaceContainerHigh = ObsidianSurfaceElevated,
    surfaceContainerHighest = ObsidianSurfaceHighest,
    outline = NebulaOutline,
    outlineVariant = NebulaOutlineVariant,
    error = NovaError,
    onError = ObsidianVoid,
    errorContainer = NovaErrorContainer,
    onErrorContainer = NovaError,
)

private val UniversLightColorScheme = lightColorScheme(
    primary = DeepTeal,
    onPrimary = DaylightSurface,
    primaryContainer = DeepTealContainer,
    onPrimaryContainer = DeepTeal,
    secondary = RoyalIndigo,
    onSecondary = DaylightSurface,
    secondaryContainer = RoyalIndigoContainer,
    onSecondaryContainer = InkPrimary,
    tertiary = WarmAmber,
    onTertiary = DaylightSurface,
    tertiaryContainer = WarmAmberContainer,
    onTertiaryContainer = WarmAmber,
    background = DaylightCanvas,
    onBackground = InkPrimary,
    surface = DaylightCanvas,
    onSurface = InkPrimary,
    surfaceVariant = DaylightSurfaceLow,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = DaylightSurface,
    surfaceContainerLow = DaylightSurfaceLow,
    surfaceContainer = DaylightSurface,
    surfaceContainerHigh = DaylightSurfaceHigh,
    surfaceContainerHighest = DaylightSurfaceHighest,
    outline = InkOutline,
    outlineVariant = InkOutlineVariant,
    error = DaylightError,
    onError = DaylightSurface,
    errorContainer = DaylightErrorContainer,
    onErrorContainer = DaylightError,
)

val UniversShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun UniversAiTheme(
    themePreference: ThemePreference = ThemePreference.DARK,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themePreference) {
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (darkTheme) UniversDarkColorScheme else UniversLightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = UniversShapes,
        content = content,
    )
}
