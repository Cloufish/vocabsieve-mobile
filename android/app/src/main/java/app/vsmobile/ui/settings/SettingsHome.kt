package app.vsmobile.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Settings index. */
@Composable
fun SettingsHome(
    onOpenProfiles: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenAnki: () -> Unit,
    onOpenInterface: () -> Unit,
    onOpenGeneral: () -> Unit,
    onOpenNetwork: () -> Unit,
    onOpenTracking: () -> Unit,
    onOpenMisc: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenProcessing: () -> Unit,
    onOpenLocalResources: () -> Unit,
    modifier: Modifier = Modifier,
    /** The active profile's name, shown under "Profiles". */
    activeProfile: String? = null,
) {
    Column(modifier) {
        ListItem(
            headlineContent = { Text("Profiles") },
            supportingContent = activeProfile?.let { name -> { Text("Active: $name") } },
            modifier = Modifier.clickable(onClick = onOpenProfiles),
        )
        HorizontalDivider()
        for ((label, open) in listOf(
            "General" to onOpenGeneral,
            "Sources" to onOpenSources,
            "Processing" to onOpenProcessing,
            "Anki" to onOpenAnki,
            "Network" to onOpenNetwork,
            "Tracking" to onOpenTracking,
            "Interface" to onOpenInterface,
            "Misc" to onOpenMisc,
            "Player" to onOpenPlayer,
            "Manage local resources" to onOpenLocalResources,
        )) {
            ListItem(headlineContent = { Text(label) }, modifier = Modifier.clickable(onClick = open))
            HorizontalDivider()
        }
    }
}
