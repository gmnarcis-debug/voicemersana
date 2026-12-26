package red.line.mersana.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import red.line.mersana.domain.model.ThemeMode

@Immutable
data class MersanaSemanticColors(
    val isLight: Boolean,
    val activeFg: Color,
    val activeBg: Color,
    val deferredFg: Color,
    val deferredBg: Color,
    val inactiveFg: Color,
    val inactiveBg: Color,
    val dangerFg: Color,
    val dangerBg: Color,
    val cardShadowElevation: Dp
)

private val DarkSemanticColors = MersanaSemanticColors(
    isLight = false,
    activeFg = StatusActiveGreen,
    activeBg = StatusActiveGreenBg,
    deferredFg = StatusDeferredAmber,
    deferredBg = StatusDeferredAmberBg,
    inactiveFg = StatusInactiveSlate,
    inactiveBg = StatusInactiveSlateBg,
    dangerFg = MersanaRedBright,
    dangerBg = MersanaRedContainer,
    cardShadowElevation = 0.dp
)

private val LightSemanticColors = MersanaSemanticColors(
    isLight = true,
    activeFg = StatusActiveGreenLight,
    activeBg = StatusActiveGreenBgLight,
    deferredFg = StatusDeferredAmberLight,
    deferredBg = StatusDeferredAmberBgLight,
    inactiveFg = StatusInactiveSlateLight,
    inactiveBg = StatusInactiveSlateBgLight,
    dangerFg = StatusDangerRedLight,
    dangerBg = StatusDangerRedBgLight,
    cardShadowElevation = 2.dp
)

val LocalMersanaSemanticColors = staticCompositionLocalOf { LightSemanticColors }

private val ObsidianCrimsonScheme = darkColorScheme(
    primary = MersanaRed,
    onPrimary = TextPrimaryDark,
    primaryContainer = MersanaRedContainer,
    onPrimaryContainer = MersanaRedBright,
    secondary = TextSecondaryDark,
    onSecondary = ObsidianBg,
    secondaryContainer = ObsidianSurfaceHighest,
    onSecondaryContainer = TextPrimaryDark,
    tertiary = StatusDeferredAmber,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = ObsidianSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = TextSecondaryDark,
    outline = ObsidianBorder,
    outlineVariant = ObsidianSurfaceHighest,
    error = MersanaRedBright,
    onError = ObsidianBg
)

private val MidnightCyanScheme = darkColorScheme(
    primary = CyanAccent,
    onPrimary = MidnightBg,
    primaryContainer = CyanContainer,
    onPrimaryContainer = CyanAccentBright,
    secondary = TextSecondaryCyan,
    onSecondary = MidnightBg,
    secondaryContainer = MidnightSurfaceHigh,
    onSecondaryContainer = TextPrimaryCyan,
    tertiary = StatusDeferredAmber,
    onTertiary = MidnightBg,
    background = MidnightBg,
    onBackground = TextPrimaryCyan,
    surface = MidnightSurface,
    onSurface = TextPrimaryCyan,
    surfaceVariant = MidnightSurfaceHigh,
    onSurfaceVariant = TextSecondaryCyan,
    outline = MidnightBorder,
    outlineVariant = MidnightSurfaceHigh,
    error = MersanaRedBright,
    onError = MidnightBg
)

private val EmeraldStealthScheme = darkColorScheme(
    primary = EmeraldAccent,
    onPrimary = StealthBg,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = EmeraldAccentBright,
    secondary = TextSecondaryEmerald,
    onSecondary = StealthBg,
    secondaryContainer = StealthSurfaceHigh,
    onSecondaryContainer = TextPrimaryEmerald,
    tertiary = StatusDeferredAmber,
    onTertiary = StealthBg,
    background = StealthBg,
    onBackground = TextPrimaryEmerald,
    surface = StealthSurface,
    onSurface = TextPrimaryEmerald,
    surfaceVariant = StealthSurfaceHigh,
    onSurfaceVariant = TextSecondaryEmerald,
    outline = StealthBorder,
    outlineVariant = StealthSurfaceHigh,
    error = MersanaRedBright,
    onError = StealthBg
)

private val RoyalAmberScheme = darkColorScheme(
    primary = AmberAccent,
    onPrimary = RoyalBg,
    primaryContainer = AmberContainer,
    onPrimaryContainer = AmberAccentBright,
    secondary = TextSecondaryAmber,
    onSecondary = RoyalBg,
    secondaryContainer = RoyalSurfaceHigh,
    onSecondaryContainer = TextPrimaryAmber,
    tertiary = StatusActiveGreen,
    onTertiary = RoyalBg,
    background = RoyalBg,
    onBackground = TextPrimaryAmber,
    surface = RoyalSurface,
    onSurface = TextPrimaryAmber,
    surfaceVariant = RoyalSurfaceHigh,
    onSurfaceVariant = TextSecondaryAmber,
    outline = RoyalBorder,
    outlineVariant = RoyalSurfaceHigh,
    error = MersanaRedBright,
    onError = RoyalBg
)

private val MinimalLightScheme = lightColorScheme(
    primary = LightCrimson,
    onPrimary = LightSurface,
    primaryContainer = MersanaRedLightContainer,
    onPrimaryContainer = MersanaRedDark,
    secondary = TextSecondaryLight,
    onSecondary = LightSurface,
    secondaryContainer = LightSurfaceHigh,
    onSecondaryContainer = TextPrimaryLight,
    tertiary = StatusDeferredAmberLight,
    onTertiary = LightSurface,
    background = LightBg,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightSurfaceHigh,
    onSurfaceVariant = TextSecondaryLight,
    outline = LightBorder,
    outlineVariant = LightSurfaceHigh,
    error = StatusDangerRedLight,
    onError = LightSurface
)

data class ThemePreviewColors(
    val background: Color,
    val surface: Color,
    val primary: Color,
    val secondary: Color
)

fun previewColorsFor(mode: ThemeMode): ThemePreviewColors = when (mode) {
    ThemeMode.OBSIDIAN_CRIMSON -> ThemePreviewColors(ObsidianBg, ObsidianSurface, MersanaRed, ObsidianBorder)
    ThemeMode.MIDNIGHT_CYAN -> ThemePreviewColors(MidnightBg, MidnightSurface, CyanAccent, MidnightBorder)
    ThemeMode.EMERALD_STEALTH -> ThemePreviewColors(StealthBg, StealthSurface, EmeraldAccent, StealthBorder)
    ThemeMode.ROYAL_AMBER -> ThemePreviewColors(RoyalBg, RoyalSurface, AmberAccent, RoyalBorder)
    ThemeMode.MINIMAL_LIGHT -> ThemePreviewColors(LightBg, LightSurface, LightCrimson, LightBorder)
}

fun colorSchemeFor(mode: ThemeMode): ColorScheme = when (mode) {
    ThemeMode.OBSIDIAN_CRIMSON -> ObsidianCrimsonScheme
    ThemeMode.MIDNIGHT_CYAN -> MidnightCyanScheme
    ThemeMode.EMERALD_STEALTH -> EmeraldStealthScheme
    ThemeMode.ROYAL_AMBER -> RoyalAmberScheme
    ThemeMode.MINIMAL_LIGHT -> MinimalLightScheme
}

val MersanaShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MersanaTheme(
    themeMode: ThemeMode = ThemeMode.MINIMAL_LIGHT,
    content: @Composable () -> Unit
) {
    val semanticColors = if (themeMode.isDark) DarkSemanticColors else LightSemanticColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !themeMode.isDark
            insetsController.isAppearanceLightNavigationBars = !themeMode.isDark
        }
    }

    CompositionLocalProvider(LocalMersanaSemanticColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorSchemeFor(themeMode),
            typography = MersanaTypography,
            shapes = MersanaShapes,
            content = content
        )
    }
}
