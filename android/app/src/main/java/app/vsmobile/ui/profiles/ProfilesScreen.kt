package app.vsmobile.ui.profiles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.vsmobile.lang.languageInfo
import app.vsmobile.settings.Profile

/** The library app bar title: the active profile's name; tapping it opens the profile menu. */
@Composable
fun ProfileSwitcher(
    profiles: List<Profile>,
    active: Profile?,
    onSwitch: (id: String) -> Unit,
    onNew: () -> Unit,
    onManage: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Text(
            if (active == null) "" else "${active.name} ▾",
            modifier = Modifier.defaultMinSize(minWidth = 48.dp).clickable { open = true }.testTag("profile-switcher"),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (p in profiles) {
                DropdownMenuItem(
                    text = { Text(p.name) },
                    trailingIcon = if (p.id == active?.id) ({ Text("✓") }) else null,
                    onClick = {
                        open = false
                        if (p.id != active?.id) onSwitch(p.id)
                    },
                    modifier = Modifier.semantics { selected = p.id == active?.id }.testTag("profile-item-${p.id}"),
                )
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text("+ New profile…") }, onClick = { open = false; onNew() })
            DropdownMenuItem(text = { Text("Manage profiles") }, onClick = { open = false; onManage() })
        }
    }
}

/** Every profile as "name · language", with Edit and Delete; the last profile can't be deleted. */
@Composable
fun ProfilesScreen(
    profiles: List<Profile>,
    activeId: String?,
    onNew: () -> Unit,
    onEdit: (Profile) -> Unit,
    onDelete: (Profile) -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirming by remember { mutableStateOf<Profile?>(null) }
    Column(modifier.verticalScroll(rememberScrollState())) {
        for (p in profiles) {
            ListItem(
                headlineContent = { Text("${p.name} · ${languageInfo(p.lang).englishName}") },
                supportingContent = if (p.id == activeId) ({ Text("Active") }) else null,
                trailingContent = {
                    Row {
                        TextButton(onClick = { onEdit(p) }, modifier = Modifier.testTag("edit-${p.id}")) { Text("Edit") }
                        TextButton(
                            onClick = { confirming = p },
                            enabled = profiles.size > 1,
                            modifier = Modifier.testTag("delete-${p.id}"),
                        ) { Text("Delete") }
                    }
                },
            )
            HorizontalDivider()
        }
        TextButton(onClick = onNew, modifier = Modifier.padding(8.dp).testTag("profiles-new")) { Text("+ New profile…") }
    }
    confirming?.let { p ->
        AlertDialog(
            onDismissRequest = { confirming = null },
            text = { Text("Delete profile \"${p.name}\"? Its settings are removed; your books, notes and dictionaries stay.") },
            confirmButton = {
                TextButton(onClick = { confirming = null; onDelete(p) }, modifier = Modifier.testTag("delete-confirm")) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirming = null }) { Text("Cancel") } },
        )
    }
}
