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
    onOpenSources: () -> Unit,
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
        ListItem(headlineContent = { Text("Player") }, modifier = Modifier.clickable(onClick = onOpenPlayer))
        HorizontalDivider()
        ListItem(headlineContent = { Text("Anki") }, modifier = Modifier.clickable(onClick = onOpenAnki))
        HorizontalDivider()
        ListItem(headlineContent = { Text("Interface") }, modifier = Modifier.clickable(onClick = onOpenInterface))
        HorizontalDivider()
        ListItem(headlineContent = { Text("Sources") }, modifier = Modifier.clickable(onClick = onOpenSources))
        HorizontalDivider()
        ListItem(headlineContent = { Text("Manage local resources") }, modifier = Modifier.clickable(onClick = onOpenLocalResources))
        HorizontalDivider()
    }
}
