package app.vsmobile.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

const val PRIVACY_POLICY_URL = "https://github.com/Cloufish/vocabsieve-mobile/blob/main/PRIVACY.md"
const val SOURCE_CODE_URL = "https://github.com/Cloufish/vocabsieve-mobile"
const val VOCABSIEVE_URL = "https://github.com/FreeLanguageTools/vocabsieve"

/**
 * The version, the privacy policy (Google Play wants it reachable inside the app), the licence and source (the GPL wants
 * both offered in the app) and whose work the app uses.
 */
@Composable
fun AboutScreen(
    version: String,
    /** The notices of the libraries, data and fonts in the app, one per line (assets/LICENSES-data.txt). */
    notices: String,
    onOpen: (url: String) -> Unit,
    modifier: Modifier = Modifier,
    /** Reads the text of the GPL that comes with the app. */
    licence: () -> String = { "" },
) {
    var showLicence by rememberSaveable { mutableStateOf(false) }
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("VocabSieve Mobile $version", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { onOpen(PRIVACY_POLICY_URL) }, Modifier.fillMaxWidth()) { Text("Privacy policy") }
        HorizontalDivider()
        Text("Licence", style = MaterialTheme.typography.titleMedium)
        Text(
            "Copyright © 2026 Cloufish. VocabSieve Mobile is free software: you may use, share and change it under the GNU General Public License, version 3. It comes with no warranty.",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedButton(onClick = { onOpen(SOURCE_CODE_URL) }, Modifier.fillMaxWidth()) { Text("Source code") }
        OutlinedButton(onClick = { showLicence = !showLicence }, Modifier.fillMaxWidth()) { Text(if (showLicence) "Hide the licence" else "Read the licence") }
        if (showLicence) {
            val text = remember { licence() }
            SelectionContainer { Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("licence-text")) }
        }
        HorizontalDivider()
        Text("Inspired by VocabSieve", style = MaterialTheme.typography.titleMedium)
        Text(
            "VocabSieve is the desktop sentence mining tool by FreeLanguageTools, also under the GPL, version 3. This app is a separate project and isn't affiliated with it.",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedButton(onClick = { onOpen(VOCABSIEVE_URL) }, Modifier.fillMaxWidth()) { Text("VocabSieve on GitHub") }
        HorizontalDivider()
        Text("Libraries, data and fonts", style = MaterialTheme.typography.titleMedium)
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (line in notices.lines().filter { it.isNotBlank() }) Text(line, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
