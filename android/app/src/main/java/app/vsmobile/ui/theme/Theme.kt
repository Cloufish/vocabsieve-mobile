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
    val darkTheme = when (prefs.theme) {
        ThemeMode.AUTO -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    // minSdk is 29, so dynamic colour (Android 12+) needs a runtime check.
    val colorScheme = when {
        prefs.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> accentColorScheme(prefs.accent, darkTheme)
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}

/** A light or dark scheme with the accent's seed as `primary`; the other colours stay at the M3 baseline. */
fun accentColorScheme(accent: Accent, dark: Boolean): ColorScheme {
    val seed = Color(accent.seed)
    return if (dark) {
        darkColorScheme(
            primary = seed,
            onPrimary = Color.White,
            primaryContainer = lerp(seed, Color.Black, 0.4f),
            onPrimaryContainer = lerp(seed, Color.White, 0.8f),
        )
    } else {
        lightColorScheme(
            primary = seed,
            onPrimary = Color.White,
            primaryContainer = lerp(seed, Color.White, 0.8f),
            onPrimaryContainer = lerp(seed, Color.Black, 0.6f),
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
