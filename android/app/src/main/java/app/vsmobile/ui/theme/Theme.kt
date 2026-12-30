package app.vsmobile.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.vsmobile.settings.Accent
import app.vsmobile.settings.InterfacePrefs
import app.vsmobile.settings.ThemeMode

@Composable
fun VsTheme(
    prefs: InterfacePrefs = InterfacePrefs(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val darkTheme = isDark(prefs.theme, isSystemInDarkTheme())
    // minSdk is 29, so dynamic colour (Android 12+) needs a runtime check.
    val colorScheme = when {
        prefs.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> accentColorScheme(prefs.accent, darkTheme)
    }
    CompositionLocalProvider(LocalDarkTheme provides darkTheme) {
        MaterialTheme(colorScheme = colorScheme, typography = VsTypography, shapes = VsShapes, content = content)
    }
}

/** Corners of cut paper: small on covers and marks, never more than an index card's on what lies on top of the page. */
private val VsShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp),
)

/** Resolves the theme mode against the system setting. */
fun isDark(mode: ThemeMode, systemDark: Boolean): Boolean = when (mode) {
    ThemeMode.AUTO -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/**
 * A light or dark scheme built from the accent. Light uses the seed as `primary`; dark lightens it toward white so it
 * keeps 3:1 contrast on dark surfaces. Secondary and tertiary are a muted tint of the same hue, not baseline purple.
 */
fun accentColorScheme(accent: Accent, dark: Boolean): ColorScheme {
    if (accent == Accent.DEFAULT) return if (dark) InkDark else InkLight
    if (accent == Accent.PAPER) return if (dark) PaperDark else PaperLight
    val seed = Color(accent.seed)
    val muted = Color(0xFF777777)
    return if (dark) {
        val primary = lerp(seed, Color.White, 0.45f)
        val secondary = lerp(primary, muted, 0.55f)
        darkColorScheme(
            primary = primary,
            onPrimary = Color(0xFF111111),
            primaryContainer = lerp(seed, Color.Black, 0.3f),
            onPrimaryContainer = lerp(seed, Color.White, 0.85f),
            secondary = secondary,
            onSecondary = Color(0xFF111111),
            secondaryContainer = lerp(secondary, Color.Black, 0.6f),
            onSecondaryContainer = lerp(secondary, Color.White, 0.8f),
            tertiary = secondary,
            onTertiary = Color(0xFF111111),
            tertiaryContainer = lerp(secondary, Color.Black, 0.6f),
            onTertiaryContainer = lerp(secondary, Color.White, 0.8f),
            inverseSurface = Color(0xFFE2E4E4), inverseOnSurface = Color(0xFF2B3031), inversePrimary = lerp(seed, Color.Black, 0.25f),
        )
    } else {
        val secondary = lerp(seed, muted, 0.55f)
        lightColorScheme(
            primary = seed,
            onPrimary = Color.White,
            primaryContainer = lerp(seed, Color.White, 0.8f),
            onPrimaryContainer = lerp(seed, Color.Black, 0.6f),
            secondary = secondary,
            onSecondary = Color.White,
            secondaryContainer = lerp(secondary, Color.White, 0.8f),
            onSecondaryContainer = lerp(secondary, Color.Black, 0.6f),
            tertiary = secondary,
            onTertiary = Color.White,
            tertiaryContainer = lerp(secondary, Color.White, 0.8f),
            onTertiaryContainer = lerp(secondary, Color.Black, 0.6f),
            inverseSurface = Color(0xFF2B3031), inverseOnSurface = Color(0xFFEFF1F1), inversePrimary = lerp(seed, Color.White, 0.6f),
        )
    }
}

/** Scales text (not layout dimensions) by [scale] on top of the system font scale, for [content] only. */
@Composable
fun ScaledText(scale: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val scaled = Density(density.density, density.fontScale * scale)
    CompositionLocalProvider(LocalDensity provides scaled, content = content)
}

/** Whether the app's theme (its own setting, then the system's) is dark; word colours follow it. */
val LocalDarkTheme = staticCompositionLocalOf { false }

/*
 * The default "Ink" scheme: blue-black fountain-pen ink on a cool, neutral page, with highlighter yellow
 * (tertiaryContainer) marking the line being read.
 */
private val InkLight = lightColorScheme(
    primary = Color(0xFF1F4E5F), onPrimary = Color.White,
    primaryContainer = Color(0xFFCFE3EA), onPrimaryContainer = Color(0xFF0B2A35),
    secondary = Color(0xFF55666C), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE4E6), onSecondaryContainer = Color(0xFF1A2629),
    tertiary = Color(0xFF7A6000), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE17A), onTertiaryContainer = Color(0xFF2E2400),
    background = Color(0xFFF6F7F5), onBackground = Color(0xFF1A1F21),
    surface = Color(0xFFF6F7F5), onSurface = Color(0xFF1A1F21),
    surfaceVariant = Color(0xFFDFE4E3), onSurfaceVariant = Color(0xFF41494B),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF0F2F0),
    surfaceContainer = Color(0xFFEAEDEB), surfaceContainerHigh = Color(0xFFE4E8E6),
    surfaceContainerHighest = Color(0xFFDEE2E0),
    outline = Color(0xFF71797B), outlineVariant = Color(0xFFC3CACB),
    // The app's messages: a strip of the ink itself.
    inverseSurface = Color(0xFF263034), inverseOnSurface = Color(0xFFEEF2F2), inversePrimary = Color(0xFF9BD0E2),
)

private val InkDark = darkColorScheme(
    primary = Color(0xFF8FC6D8), onPrimary = Color(0xFF003543),
    primaryContainer = Color(0xFF1F4E5F), onPrimaryContainer = Color(0xFFCFE3EA),
    secondary = Color(0xFFBDC8CB), onSecondary = Color(0xFF273235),
    secondaryContainer = Color(0xFF3D4A4E), onSecondaryContainer = Color(0xFFDCE4E6),
    tertiary = Color(0xFFE9C54A), onTertiary = Color(0xFF3D2F00),
    tertiaryContainer = Color(0xFF4F4000), onTertiaryContainer = Color(0xFFFFE17A),
    background = Color(0xFF121719), onBackground = Color(0xFFE0E4E5),
    surface = Color(0xFF121719), onSurface = Color(0xFFE0E4E5),
    surfaceVariant = Color(0xFF3F484B), onSurfaceVariant = Color(0xFFBFC8CB),
    surfaceContainerLowest = Color(0xFF0D1113), surfaceContainerLow = Color(0xFF191E20),
    surfaceContainer = Color(0xFF1D2325), surfaceContainerHigh = Color(0xFF272D2F),
    surfaceContainerHighest = Color(0xFF32383A),
    outline = Color(0xFF899295), outlineVariant = Color(0xFF3F484B),
    inverseSurface = Color(0xFFDDE3E4), inverseOnSurface = Color(0xFF1D2426), inversePrimary = Color(0xFF1F4E5F),
)

/*
 * "Paper": an e-reader sepia page, brown ink, a warmer highlighter. Dark is the same page by lamplight.
 */
private val PaperLight = lightColorScheme(
    primary = Color(0xFF7A4A28), onPrimary = Color.White,
    primaryContainer = Color(0xFFEBD3B5), onPrimaryContainer = Color(0xFF2E1A0B),
    secondary = Color(0xFF6E5D4B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6D9C2), onSecondaryContainer = Color(0xFF261C12),
    tertiary = Color(0xFF6F5A00), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF5CF4E), onTertiaryContainer = Color(0xFF2A2000),
    background = Color(0xFFF5ECD7), onBackground = Color(0xFF33281D),
    surface = Color(0xFFF5ECD7), onSurface = Color(0xFF33281D),
    surfaceVariant = Color(0xFFE5D8BF), onSurfaceVariant = Color(0xFF54473A),
    surfaceContainerLowest = Color(0xFFFBF5E8), surfaceContainerLow = Color(0xFFF0E5CD),
    surfaceContainer = Color(0xFFEBDFC5), surfaceContainerHigh = Color(0xFFE5D8BD),
    surfaceContainerHighest = Color(0xFFDFD1B5),
    outline = Color(0xFF85776A), outlineVariant = Color(0xFFD3C4AA),
    inverseSurface = Color(0xFF3B2F24), inverseOnSurface = Color(0xFFF8EFDD), inversePrimary = Color(0xFFE8C6A2),
)

private val PaperDark = darkColorScheme(
    primary = Color(0xFFE2BC94), onPrimary = Color(0xFF452A12),
    primaryContainer = Color(0xFF5E3C1F), onPrimaryContainer = Color(0xFFF6DCC0),
    secondary = Color(0xFFD5C4AD), onSecondary = Color(0xFF3A2E21),
    secondaryContainer = Color(0xFF524536), onSecondaryContainer = Color(0xFFF0E0C8),
    tertiary = Color(0xFFE8C34A), onTertiary = Color(0xFF3B2E00),
    tertiaryContainer = Color(0xFF574500), onTertiaryContainer = Color(0xFFFFE08A),
    background = Color(0xFF221D17), onBackground = Color(0xFFEADFCB),
    surface = Color(0xFF221D17), onSurface = Color(0xFFEADFCB),
    surfaceVariant = Color(0xFF4A4034), onSurfaceVariant = Color(0xFFD2C4AE),
    surfaceContainerLowest = Color(0xFF1B1712), surfaceContainerLow = Color(0xFF2A241D),
    surfaceContainer = Color(0xFF2F2821), surfaceContainerHigh = Color(0xFF3A322A),
    surfaceContainerHighest = Color(0xFF453C33),
    outline = Color(0xFF9C8F7E), outlineVariant = Color(0xFF4A4034),
    inverseSurface = Color(0xFFEADFCB), inverseOnSurface = Color(0xFF33281D), inversePrimary = Color(0xFF6E4122),
)
