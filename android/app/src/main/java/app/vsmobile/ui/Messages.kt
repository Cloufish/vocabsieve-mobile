package app.vsmobile.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity

/** The app's short messages ("Added to Anki"), above the player's controls when there are any: a message must not cover Play. */
@Composable
fun Messages(state: SnackbarHostState, controlsHeightPx: Int) {
    val controls = with(LocalDensity.current) { controlsHeightPx.toDp() }
    SnackbarHost(state, Modifier.padding(bottom = controls))
}
