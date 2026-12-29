package app.vsmobile.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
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
                HorizontalDivider()
            }
            return@Column
        }
        ListItem(
            headlineContent = { Text("Profiles") },
            supportingContent = activeProfile?.let { name -> { Text("Active: $name") } },
            leadingContent = { PageIcon(SettingsPage.PROFILES) },
            modifier = Modifier.clickable(onClick = onOpenProfiles),
        )
        HorizontalDivider()
        for (page in SettingsPage.entries.drop(1)) {
            ListItem(headlineContent = { Text(page.title) }, leadingContent = { PageIcon(page) }, modifier = Modifier.clickable { open(page) })
            HorizontalDivider()
        }
    }
}

/** Not described: the page's name is next to it. */
@Composable
private fun PageIcon(page: SettingsPage) {
    Icon(painterResource(page.icon), contentDescription = null, modifier = Modifier.testTag("settings-icon"))
}
