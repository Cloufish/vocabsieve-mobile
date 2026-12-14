package app.vsmobile.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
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
    CompositionLocalProvider(LocalDarkTheme provides darkTheme) { MaterialTheme(colorScheme = colorScheme, content = content) }
}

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
