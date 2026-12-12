package app.vsmobile.anki

import app.vsmobile.settings.AnkiPrefs

sealed class ConfigIssue(val message: String) {
    class DeckMissing(val deck: String) : ConfigIssue("Deck \"$deck\" not found in Anki")
    class NoteTypeMissing(val model: String) : ConfigIssue("Note type \"$model\" not found in Anki")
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
    if (prefs.deck !in decks) issues += ConfigIssue.DeckMissing(prefs.deck)
    if (prefs.noteType !in models) {
        issues += ConfigIssue.NoteTypeMissing(prefs.noteType)
    } else if (modelFields != null) {
        for ((role, field) in prefs.fields.mapped()) {
            if (field !in modelFields) issues += ConfigIssue.FieldMissing(role, field, prefs.noteType)
        }
    }
    return issues
}

/** Fails only if AnkiConnect itself fails; configuration problems are returned as issues. */
suspend fun checkAnkiConfig(client: AnkiConnect, prefs: AnkiPrefs): Result<List<ConfigIssue>> {
    val decks = client.deckNames().getOrElse { return Result.failure(it) }
    val models = client.modelNames().getOrElse { return Result.failure(it) }
    val fields = if (prefs.noteType in models) {
        client.modelFieldNames(prefs.noteType).getOrElse { return Result.failure(it) }
    } else {
        null
    }
    return Result.success(configIssues(decks, models, fields, prefs))
}
