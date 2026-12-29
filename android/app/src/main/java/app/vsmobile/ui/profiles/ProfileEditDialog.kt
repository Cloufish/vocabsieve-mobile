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
import app.vsmobile.lang.SUPPORTED_LANGUAGES
import app.vsmobile.lang.TokenizerMode
import app.vsmobile.lang.languageInfo
import app.vsmobile.settings.Profile
import java.util.Locale

/** "French (fr)": how the language pickers show a language. */
internal fun languageLabel(code: String) = "${languageInfo(code).englishName} ($code)"

/** [SUPPORTED_LANGUAGES] (the common languages first) whose label contains [query], ignoring case. */
internal fun searchLanguages(query: String): List<String> {
    val q = query.trim().lowercase(Locale.ROOT)
    return SUPPORTED_LANGUAGES.filter { q.isEmpty() || languageLabel(it).lowercase(Locale.ROOT).contains(q) }
}

/**
 * Creates ([initial] null) or edits a profile: name, language and translate-to. A new profile's name follows the
 * chosen language until the user types one.
 */
@Composable
fun ProfileEditDialog(
    initial: Profile?,
    /** Names of the existing profiles; a new name must differ from them (the edited profile's own name aside). */
    existingNames: List<String>,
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
                lang?.let { LanguageNote(it) }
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

/** How words are found in a language that doesn't put spaces between them; other languages need no note. */
@Composable
private fun LanguageNote(lang: String) {
    val info = languageInfo(lang)
    if (info.tokenizer != TokenizerMode.SPACED) {
        Text(
            "Words are found with the built-in ${info.englishName} word list. A dictionary added in Manage local resources finds more." +
                // Its definition service has no Chinese section on the pages of single characters.
                if (lang == "zh") " For Chinese, download one there and add it in Sources: Wiktionary online leaves out words of one character." else "",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
