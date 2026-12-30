package app.vsmobile.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Settings index, with a search over every setting's name. */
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
    onOpenHardcover: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    modifier: Modifier = Modifier,
    /** The active profile's name, shown under "Profiles". */
    activeProfile: String? = null,
) {
    val open: (SettingsPage) -> Unit = { page ->
        when (page) {
            SettingsPage.PROFILES -> onOpenProfiles()
            SettingsPage.GENERAL -> onOpenGeneral()
            SettingsPage.SOURCES -> onOpenSources()
            SettingsPage.PROCESSING -> onOpenProcessing()
            SettingsPage.ANKI -> onOpenAnki()
            SettingsPage.NETWORK -> onOpenNetwork()
            SettingsPage.TRACKING -> onOpenTracking()
            SettingsPage.INTERFACE -> onOpenInterface()
            SettingsPage.MISC -> onOpenMisc()
            SettingsPage.PLAYER -> onOpenPlayer()
            SettingsPage.LOCAL_RESOURCES -> onOpenLocalResources()
            SettingsPage.HARDCOVER -> onOpenHardcover()
            SettingsPage.ABOUT -> onOpenAbout()
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    Column(modifier.verticalScroll(rememberScrollState())) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search settings") },
            singleLine = true,
            trailingIcon = if (query.isEmpty()) null else { { TextButton(onClick = { query = "" }) { Text("Clear") } } },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("settings-search"),
        )
        if (query.isNotBlank()) {
            val hits = searchSettings(query)
            if (hits.isEmpty()) {
                ListItem(headlineContent = { Text("No settings match \"${query.trim()}\"") })
            }
            for (hit in hits) {
                ListItem(
                    headlineContent = { Text(hit.label) },
                    supportingContent = { Text(hit.page.title) },
                    leadingContent = { PageIcon(hit.page) },
                    modifier = Modifier.clickable { open(hit.page) }.testTag("settings-hit"),
                )
            }
            return@Column
        }
        PageRow(SettingsPage.PROFILES, activeProfile?.let { "Active: $it" } ?: SettingsPage.PROFILES.contents) { open(SettingsPage.PROFILES) }
        for (section in SettingsSection.entries) {
            Text(
                section.title,
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp).semantics { heading() },
            )
            for (page in SettingsPage.entries.filter { it.section == section }) PageRow(page, page.contents) { open(page) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PageRow(page: SettingsPage, contents: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PageIcon(page)
        Column(Modifier.padding(start = 16.dp)) {
            Text(page.title, style = MaterialTheme.typography.bodyLarge)
            Text(contents, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Not described: the page's name is next to it. */
@Composable
private fun PageIcon(page: SettingsPage) {
    Icon(painterResource(page.icon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("settings-icon"))
}
