package app.vsmobile.ui.profiles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.vsmobile.lang.LemmaSource
import app.vsmobile.lang.PackState
import app.vsmobile.lang.SUPPORTED_LANGUAGES
import app.vsmobile.lang.TokenizerMode
import app.vsmobile.lang.languageInfo
import app.vsmobile.settings.Profile
import java.util.Locale

/** Approximate download size in MB of each language's word-form list (michmech/lemmatization-lists, 2026-12). */
private val PACK_SIZE_MB = mapOf("fr" to 5, "es" to 11, "it" to 8, "ru" to 21)

/** "French (fr)": how the language pickers show a language. */
internal fun languageLabel(code: String) = "${languageInfo(code).englishName} ($code)"

/** [SUPPORTED_LANGUAGES] (the common languages first) whose label contains [query], ignoring case. */
internal fun searchLanguages(query: String): List<String> {
    val q = query.trim().lowercase(Locale.ROOT)
    return SUPPORTED_LANGUAGES.filter { q.isEmpty() || languageLabel(it).lowercase(Locale.ROOT).contains(q) }
}

private fun megabytes(bytes: Long) = String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))

/**
 * Creates ([initial] null) or edits a profile: name, language and translate-to. A new profile's name follows the
 * chosen language until the user types one. [packs] is [app.vsmobile.lang.LanguagePacks.state].
 */
@Composable
fun ProfileEditDialog(
    initial: Profile?,
    /** Names of the existing profiles; a new name must differ from them (the edited profile's own name aside). */
    existingNames: List<String>,
    packs: Map<String, PackState>,
    onDownload: (code: String) -> Unit,
    onSave: (name: String, lang: String, translateTo: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var nameEdited by remember { mutableStateOf(initial != null) }
    var lang by remember { mutableStateOf(initial?.lang) }
    var translateTo by remember { mutableStateOf(initial?.translateTo ?: "en") }
    val trimmed = name.trim()
    val duplicate = existingNames.any { it.equals(trimmed, ignoreCase = true) && !it.equals(initial?.name, ignoreCase = true) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(if (initial == null) "New profile" else "Edit profile", style = MaterialTheme.typography.headlineSmall)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; nameEdited = true },
                    label = { Text("Name") },
                    singleLine = true,
                    isError = duplicate,
                    supportingText = if (duplicate) ({ Text("A profile with this name already exists") }) else null,
                    modifier = Modifier.fillMaxWidth().testTag("profile-name"),
                )
                LanguagePicker(
                    label = "Language",
                    selected = lang,
                    tag = "lang",
                    onSelect = { code ->
                        lang = code
                        if (!nameEdited) name = languageInfo(code).englishName
                    },
                )
                lang?.let { LanguageNote(it, packs, onDownload) }
                LanguagePicker(label = "Translate to", selected = translateTo, tag = "translate", onSelect = { translateTo = it })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    TextButton(
                        onClick = { lang?.let { onSave(trimmed, it, translateTo) } },
                        enabled = lang != null && trimmed.isNotEmpty() && !duplicate,
                        modifier = Modifier.testTag("profile-save"),
                    ) { Text(if (initial == null) "Create" else "Save") }
                }
            }
        }
    }
}

/** The chosen language, or (while choosing) a search field over a list of languages. */
@Composable
private fun LanguagePicker(label: String, selected: String?, tag: String, onSelect: (String) -> Unit) {
    var choosing by remember { mutableStateOf(selected == null) }
    var query by remember { mutableStateOf("") }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$label: ${selected?.let(::languageLabel) ?: "choose one"}",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            if (!choosing) TextButton(onClick = { choosing = true }, modifier = Modifier.testTag("$tag-change")) { Text("Change") }
        }
        if (choosing) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search languages") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("$tag-search"),
            )
            Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                for (code in searchLanguages(query)) {
                    Text(
                        languageLabel(code),
                        modifier = Modifier.fillMaxWidth()
                            .clickable { onSelect(code); choosing = false; query = "" }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                    )
                }
            }
        }
    }
}

/** The word-form download for a downloadable language, or how CJK words become selectable. */
@Composable
private fun LanguageNote(lang: String, packs: Map<String, PackState>, onDownload: (String) -> Unit) {
    val info = languageInfo(lang)
    val src = info.lemmaSource
    val hint = MaterialTheme.colorScheme.onSurfaceVariant
    if (src is LemmaSource.Downloadable) {
        val what = "${info.englishName} word forms"
        val approxMb = PACK_SIZE_MB[src.code]
        when (val state = packs[src.code] ?: PackState.NotInstalled) {
            PackState.Installed -> Text("$what installed", color = hint, style = MaterialTheme.typography.bodyMedium)
            PackState.NotInstalled -> TextButton(onClick = { onDownload(src.code) }, modifier = Modifier.testTag("pack-download")) {
                Text("Download $what" + (approxMb?.let { " (~$it MB)" } ?: ""))
            }
            is PackState.Downloading -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Downloading $what… ${megabytes(state.bytes)}", style = MaterialTheme.typography.bodyMedium)
                if (approxMb != null) {
                    LinearProgressIndicator(
                        progress = { (state.bytes / (approxMb * 1024f * 1024f)).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            is PackState.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Couldn't download $what: ${state.message}",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onDownload(src.code) }, modifier = Modifier.testTag("pack-retry")) { Text("Retry") }
            }
        }
    } else if (info.tokenizer == TokenizerMode.CJK) {
        Text(
            "Import a ${info.englishName} dictionary (e.g. JMdict / CC-CEDICT) in Manage local resources to select words",
            color = hint,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
