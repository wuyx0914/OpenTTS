package dev.wuyx.opentts.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.activity.compose.LocalActivity
import dev.wuyx.opentts.data.ThemeMode

/**
 * "Signal" palette: warm paper and ink with one committed orange for action and selection.
 * Light roles carry ≥4.5:1 for text (primary #C2410C on paper 4.6:1, secondary text 6.4:1);
 * dark roles use a lifted orange (#FF8A4C, 8.1:1 on #111010) so the accent does not vibrate.
 */
private val Light = lightColorScheme(
    primary = Color(0xFFC2410C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFBE3D4),
    onPrimaryContainer = Color(0xFF7C2D12),
    secondary = Color(0xFF6F6458),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6DFD3),
    onSecondaryContainer = Color(0xFF3B332B),
    tertiary = Color(0xFF0F766E),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD5F2EC),
    onTertiaryContainer = Color(0xFF043F3A),
    background = Color(0xFFF4EFE6),
    onBackground = Color(0xFF1C1917),
    surface = Color(0xFFFBF8F2),
    onSurface = Color(0xFF1C1917),
    surfaceVariant = Color(0xFFE8E1D5),
    onSurfaceVariant = Color(0xFF5C554D),
    outline = Color(0xFF8C8378),
    outlineVariant = Color(0xFFDAD2C5),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF6F1E9),
    surfaceContainer = Color(0xFFEFE9DF),
    surfaceContainerHigh = Color(0xFFE8E1D5),
    surfaceContainerHighest = Color(0xFFE1D9CC),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    inverseSurface = Color(0xFF2E2A26),
    inverseOnSurface = Color(0xFFF6F1E9),
    inversePrimary = Color(0xFFFF8A4C),
    surfaceTint = Color(0xFFC2410C),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFFF8A4C),
    onPrimary = Color(0xFF1A0D05),
    primaryContainer = Color(0xFF4A2410),
    onPrimaryContainer = Color(0xFFFFD6BE),
    secondary = Color(0xFFC9BFB2),
    onSecondary = Color(0xFF2E2823),
    secondaryContainer = Color(0xFF3B332B),
    onSecondaryContainer = Color(0xFFE6DFD3),
    tertiary = Color(0xFF5EEAD4),
    onTertiary = Color(0xFF02201C),
    tertiaryContainer = Color(0xFF0F4C45),
    onTertiaryContainer = Color(0xFFC8F5EC),
    background = Color(0xFF111010),
    onBackground = Color(0xFFEFE9E1),
    surface = Color(0xFF1A1816),
    onSurface = Color(0xFFEFE9E1),
    surfaceVariant = Color(0xFF2D2926),
    onSurfaceVariant = Color(0xFFAFA69A),
    outline = Color(0xFF756D65),
    outlineVariant = Color(0xFF332F2C),
    surfaceContainerLowest = Color(0xFF0B0A0A),
    surfaceContainerLow = Color(0xFF181615),
    surfaceContainer = Color(0xFF1E1B19),
    surfaceContainerHigh = Color(0xFF282421),
    surfaceContainerHighest = Color(0xFF332E2A),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFEFE9E1),
    inverseOnSurface = Color(0xFF2E2A26),
    inversePrimary = Color(0xFFC2410C),
    surfaceTint = Color(0xFFFF8A4C),
)

/** System face throughout; hierarchy comes from weight and size. CJK body text gets a taller leading than Latin defaults. */
private val AppTypography = Typography(
    displaySmall = TextStyle(fontWeight = FontWeight.Bold, fontSize = 44.sp, lineHeight = 48.sp, letterSpacing = (-1).sp, fontFeatureSettings = "tnum"),
    headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.25).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.1).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.1.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp),
)

/** Monospace with tabular figures for anything technical: RTF, ports, URLs, regex, logs, durations. */
val MonoMedium = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 20.sp, fontFeatureSettings = "tnum")
val MonoSmall = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp, fontFeatureSettings = "tnum")
val MonoLarge = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp, fontFeatureSettings = "tnum")

/** Controls are 10, panels 16, sheets 24: nested corners stay concentric (panel 16 = inner 10 + 6 dp inset). */
val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun OpenTtsTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val scheme = if (dark) Dark else Light
    // System bar icons follow the app theme, not the system appearance (a dark app theme on a light system needs light icons).
    val view = LocalView.current
    val activity = LocalActivity.current
    LaunchedEffect(dark, activity) {
        activity?.window?.let { w ->
            WindowCompat.getInsetsController(w, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes, content = content)
}
