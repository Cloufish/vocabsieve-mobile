package app.vsmobile.anki

import app.vsmobile.settings.AnkiPrefs
import app.vsmobile.settings.FieldMap
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ConfigCheckTest {
    private val prefs = AnkiPrefs()
    private val allFields = listOf("Sentence", "Word", "Definition", "Definition#2")

    private fun messages(
        decks: List<String> = listOf(prefs.deck),
        models: List<String> = listOf(prefs.noteType),
        fields: List<String>? = allFields,
        p: AnkiPrefs = prefs,
    ) = configIssues(decks, models, fields, p).map { it.message }

    @Test fun allPresentGivesNoIssues() = assertTrue(messages().isEmpty())

    @Test fun deckMissing() = assertEquals(
        listOf("Deck \"Language Learning::German::GERMAN Sentence Mining::Books::Der Marsianer\" not found in Anki"),
        messages(decks = listOf("Default")),
    )

    @Test fun aBlankDeckIsReportedAsNotSet() {
        assertEquals(listOf(NO_DECK_ISSUE), messages(p = prefs.copy(deck = "")))
        assertEquals(listOf(NO_DECK_ISSUE), messages(p = prefs.copy(deck = "  ")))
    }

    @Test fun noteTypeMissingHasNoFieldIssues() = assertEquals(
        listOf("Note type \"vocabsieve-notes\" not found in Anki. Tap \"Use default note type\" in Settings → Anki to add it"),
        messages(models = listOf("Basic"), fields = null),
    )

    @Test fun missingFieldIsReported() = assertEquals(
        listOf("Field \"Definition#2\" (Definition#2) not in note type \"vocabsieve-notes\""),
        messages(fields = listOf("Sentence", "Word", "Definition")),
    )

    @Test fun disabledMappingIsNotChecked() = assertTrue(messages(fields = allFields).none { "Pronunciation" in it })

    @Test fun sentenceAudioMissingUsesRoleLabel() = assertEquals(
        listOf("Field \"Audio\" (Sentence audio) not in note type \"vocabsieve-notes\""),
        messages(p = prefs.copy(fields = FieldMap(sentenceAudio = "Audio"))),
    )

    private fun client(reply: (String) -> String) = AnkiConnect(object : Transport {
        override suspend fun post(url: String, body: String, timeoutMs: Int): String = reply(body)
    }) { "http://x" }

    @Test fun checkFetchesFieldsOnlyWhenNoteTypeExists() = runBlocking {
        var fieldCalls = 0
        val c = client { body ->
            when {
                "\"deckNames\"" in body -> """{"result":["Default"],"error":null}"""
                "\"modelNames\"" in body -> """{"result":["Basic"],"error":null}"""
                else -> { fieldCalls++; """{"result":[],"error":null}""" }
            }
        }
        val issues = checkAnkiConfig(c, prefs).getOrThrow()
        assertEquals(2, issues.size)
        assertEquals(0, fieldCalls)
    }

    @Test fun ankiConnectFailureIsFailure() = runBlocking {
        val c = AnkiConnect(object : Transport {
            override suspend fun post(url: String, body: String, timeoutMs: Int): String = throw IOException("down")
        }) { "http://x" }
        assertTrue(checkAnkiConfig(c, prefs).exceptionOrNull() is AnkiError.Unreachable)
    }
}
