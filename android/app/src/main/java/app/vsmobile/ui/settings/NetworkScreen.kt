package app.vsmobile.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.dict.LookupLang
import app.vsmobile.dict.LookupResult
import app.vsmobile.settings.MiningPrefs
import app.vsmobile.settings.MiningSettings
import app.vsmobile.settings.Profile
import kotlinx.coroutines.launch

/** What the Test button shows for [r]. */
internal fun lingvaTestMessage(r: LookupResult): String = when (r) {
    is LookupResult.Found -> "Works"
    is LookupResult.Unavailable -> "Unavailable: ${r.reason}"
    is LookupResult.NotFound -> "Not found"
    is LookupResult.NotInstalled -> "Not installed"
}

/**
 * Where a word looked up in Google Translate goes, for the Sources screen. [direct]: this build may ask Google itself
 * (the Google Play build may not).
 */
internal fun googleTranslateNote(direct: Boolean, lingvaUrl: String): String = when {
    lingvaUrl.isNotBlank() -> "Sends the words you look up to your Lingva server."
    direct -> "Sends the words you look up to Google, through an address Google doesn't officially offer to apps. It may stop working."
    else -> "Needs a Lingva server, which passes the words you look up on to Google. Add its address in Settings → Network."
}

@Composable
fun NetworkScreen(
    miningSettings: MiningSettings,
    profile: Profile?,
    /** Looks "Haus" up on the Lingva server at the given URL. */
    testLingva: suspend (url: String, lang: LookupLang) -> LookupResult,
    modifier: Modifier = Modifier,
    /** This build may ask Google Translate itself; the Google Play build may not. */
    googleDirect: Boolean = true,
) {
    val mining by miningSettings.prefs.collectAsStateWithLifecycle(initialValue = MiningPrefs())
    val scope = rememberCoroutineScope()
    var url by remember(mining.lingvaUrl) { mutableStateOf(mining.lingvaUrl) }
    var result by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Lingva URL", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(value = url, onValueChange = { url = it; result = null }, singleLine = true, placeholder = { Text(if (googleDirect) "Empty: Google directly" else "https://…") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { scope.launch { miningSettings.setLingvaUrl(url) } }, enabled = url.trim().trimEnd('/') != mining.lingvaUrl) { Text("Save") }
            OutlinedButton(
                enabled = !testing,
                onClick = {
                    testing = true
                    result = "Testing…"
                    scope.launch {
                        val lang = LookupLang(profile?.lang ?: "de", profile?.translateTo ?: "en")
                        val r = testLingva(url.trim().trimEnd('/'), lang)
                        result = lingvaTestMessage(r)
                        testing = false
                    }
                },
            ) { Text("Test") }
            result?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
        Text(
            if (googleDirect) "Only used if you add Google Translate in Settings → Sources. Leave it empty to ask Google directly, or fill in your own Lingva server (for example a self-hosted one) so Google doesn't see your phone. No public Lingva server works at the moment."
            else "Google Translate (Settings → Sources) needs a Lingva server, for example one you host yourself. No public Lingva server works at the moment. For translations without one, download a dictionary in Settings → Manage local resources.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
