package app.vsmobile.anki

import app.vsmobile.settings.AnkiPrefs

sealed class ConfigIssue(val message: String) {
    object DeckBlank : ConfigIssue(NO_DECK_ISSUE)
    class DeckMissing(val deck: String) : ConfigIssue("Deck \"$deck\" not found in Anki")
    class NoteTypeMissing(val model: String) : ConfigIssue(
        "Note type \"$model\" not found in Anki" +
            // One of the app's own, which it can create itself.
            if (model.startsWith(DefaultNoteType.NAME)) ". Tap \"Use default note type\" in Settings \u2192 Anki to add it" else "",
    )
    class FieldMissing(val role: String, val field: String, val model: String) :
        ConfigIssue("Field \"$field\" ($role) not in note type \"$model\"")
}

/** [modelFields] is null when the note type does not exist (or was not fetched). */
fun configIssues(
    decks: List<String>,
    models: List<String>,
    modelFields: List<String>?,
    prefs: AnkiPrefs,
): List<ConfigIssue> {
    val issues = mutableListOf<ConfigIssue>()
    if (prefs.deck.isBlank()) issues += ConfigIssue.DeckBlank
    else if (prefs.deck !in decks) issues += ConfigIssue.DeckMissing(prefs.deck)
    if (prefs.noteType !in models) {
        issues += ConfigIssue.NoteTypeMissing(prefs.noteType)
    } else if (modelFields != null) {
        for ((role, field) in prefs.fields.mapped()) {
            if (field !in modelFields) issues += ConfigIssue.FieldMissing(role, field, prefs.noteType)
        }
    }
    return issues
}

/** Fails only if Anki can't be asked; configuration problems are returned as issues. */
suspend fun checkAnkiConfig(client: AnkiClient, prefs: AnkiPrefs): Result<List<ConfigIssue>> {
    val decks = client.deckNames().getOrElse { return Result.failure(it) }
    val models = client.modelNames().getOrElse { return Result.failure(it) }
    val fields = if (prefs.noteType in models) {
        client.modelFieldNames(prefs.noteType).getOrElse { return Result.failure(it) }
    } else {
        null
    }
    return Result.success(configIssues(decks, models, fields, prefs))
}

const val NO_DECK_ISSUE = "No deck set in Settings → Anki"
