package app.vsmobile.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Settings index; A4 adds further tabs to this list. */
@Composable
fun SettingsHome(onOpenPlayer: () -> Unit, onOpenAnki: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        ListItem(headlineContent = { Text("Player") }, modifier = Modifier.clickable(onClick = onOpenPlayer))
        HorizontalDivider()
        ListItem(headlineContent = { Text("Anki") }, modifier = Modifier.clickable(onClick = onOpenAnki))
        HorizontalDivider()
    }
}
