package app.vsmobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.settings.InterfacePrefs
import app.vsmobile.ui.AppNav
import app.vsmobile.ui.theme.VsTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as VsApp).container
        setContent {
            val ui by container.interfaceSettings.prefs.collectAsStateWithLifecycle(InterfacePrefs())
            VsTheme(ui) { AppNav(container) }
        }
    }
}
