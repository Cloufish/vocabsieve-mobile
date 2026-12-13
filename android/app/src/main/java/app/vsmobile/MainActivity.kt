package app.vsmobile

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.settings.InterfacePrefs
import app.vsmobile.ui.AppNav
import app.vsmobile.ui.theme.VsTheme
import app.vsmobile.ui.theme.isDark

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as VsApp).container
        setContent {
            val ui by container.interfaceSettings.prefs.collectAsStateWithLifecycle(InterfacePrefs())
            val dark = isDark(ui.theme, isSystemInDarkTheme())
            // A forced theme can differ from the system one: keep the status/nav bar icons readable on it.
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
                    navigationBarStyle = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
                )
                onDispose {}
            }
            VsTheme(ui) { AppNav(container) }
        }
    }
}
