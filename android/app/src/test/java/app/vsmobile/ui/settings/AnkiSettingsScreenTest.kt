package app.vsmobile.ui.settings

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.vsmobile.anki.AnkiConnect
import app.vsmobile.anki.AnkiDroidGateway
import app.vsmobile.anki.Transport
import app.vsmobile.settings.AnkiSettings
import app.vsmobile.settings.FieldMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.net.ConnectException

private object NoGateway : AnkiDroidGateway {
    override fun isInstalled() = false
    override fun hasPermission() = false
    override fun modelNames(): Map<Long, String>? = null
    override fun deckNames(): Map<Long, String>? = null
    override fun addCustomModel(name: String, fields: List<String>, front: String, back: String, css: String): Long? = null
    override fun addDeck(name: String): Long? = null
}

@RunWith(RobolectricTestRunner::class)
class AnkiSettingsScreenTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var file: File
    private lateinit var settings: AnkiSettings

    @Before fun setUp() {
        file = File.createTempFile("anki-screen", ".preferences_pb").also { it.delete() }
        settings = AnkiSettings(PreferenceDataStoreFactory.create(produceFile = { file }))
        settings.track(CoroutineScope(Dispatchers.Default))
    }

    @After fun tearDown() { file.delete() }

    private fun client(reply: (String) -> String) = AnkiConnect(object : Transport {
        override suspend fun post(url: String, body: String, timeoutMs: Int): String = reply(body)
    }) { "http://x" }

    private fun show(client: AnkiConnect) = rule.setContent {
        AnkiSettingsScreen(settings, client, NoGateway, CoroutineScope(Dispatchers.Default), onRecheckConfig = {}, onMessage = {})
    }

    @Test fun unreachableShowsStoredValuesAndNotice() {
        runBlocking { settings.setDeck("My::Stored Deck") }
        show(client { throw ConnectException("refused") })
        rule.waitUntil(5_000) { rule.onAllNodesWithText(LISTS_UNAVAILABLE, substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("My::Stored Deck").assertExists()
        rule.onNodeWithText("vocabsieve-notes").assertExists()
    }

    @Test fun mappingDropdownOffersDisabled() {
        runBlocking { settings.setFields(FieldMap("Sentence", "Word", "Definition", "Definition#2", "Pronunciation", "Image", "Sentence audio")) }
        show(client { body ->
            when {
                "modelFieldNames" in body -> """{"result":["Sentence","Word"],"error":null}"""
                "deckNames" in body -> """{"result":["D"],"error":null}"""
                else -> """{"result":["vocabsieve-notes"],"error":null}"""
            }
        })
        rule.waitForIdle()
        rule.onAllNodesWithText(DISABLED_LABEL).assertCountEquals(0)
        rule.onNodeWithTag("map-Definition#2").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText(DISABLED_LABEL).fetchSemanticsNodes().size == 1 }
    }

    @Test fun aMappedPronunciationWithNoSourceIsFlagged() {
        runBlocking { settings.setFields(FieldMap(pronunciation = "Pronunciation2")) }
        var opened = false
        rule.setContent {
            AnkiSettingsScreen(settings, client { throw ConnectException("refused") }, NoGateway, CoroutineScope(Dispatchers.Default), onRecheckConfig = {}, noPronSource = true, onOpenSources = { opened = true }, onMessage = {})
        }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("no-pron-source").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Open Sources").performScrollTo().performClick()
        assertTrue(opened)
    }

    @Test fun theSentenceAudioHintSaysWhereTheClipGoes() {
        runBlocking { settings.setFields(FieldMap(sentence = "Sentence", sentenceAudio = "")) }
        show(client { throw ConnectException("refused") })
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Off: the clip is added to the end of the Sentence field.").fetchSemanticsNodes().isNotEmpty() }
        runBlocking { settings.setFields(FieldMap(sentence = "Sentence", sentenceAudio = "Pronunciation")) }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("The clip goes into Pronunciation.").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun aBlankDeckIsWarnedAbout() {
        runBlocking { settings.setDeck("") }
        show(client { throw ConnectException("refused") })
        rule.waitUntil(5_000) { rule.onAllNodesWithText(NO_DECK_SETTING).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun decksAreFoundByAnyWordsOfTheirName() {
        val decks = listOf("Default", "Language Learning::Books::Der Marsianer", "Language Learning::Books::Momo")
        org.junit.Assert.assertEquals(listOf("Language Learning::Books::Der Marsianer"), matchingOptions(decks, "mars"))
        org.junit.Assert.assertEquals(listOf("Language Learning::Books::Momo"), matchingOptions(decks, "books MOMO"))
        org.junit.Assert.assertEquals(decks, matchingOptions(decks, ""))
        org.junit.Assert.assertEquals(emptyList<String>(), matchingOptions(decks, "krabat"))
    }

    @Test fun typingInTheDeckFieldListsOnlyTheDecksThatMatch() {
        runBlocking { settings.setDeck("Default") }
        show(client { body ->
            when {
                "deckNames" in body -> """{"result":["Default","L::Books::Der Marsianer","L::Books::Momo"],"error":null}"""
                "modelFieldNames" in body -> """{"result":[],"error":null}"""
                else -> """{"result":["vocabsieve-notes"],"error":null}"""
            }
        })
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("dropdown-Deck").fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(300) // the deck list arrives after the field
        rule.onNodeWithTag("dropdown-Deck").performTextReplacement("mars")
        rule.waitUntil(5_000) { rule.onAllNodesWithText("L::Books::Der Marsianer").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("L::Books::Momo").assertDoesNotExist()
        rule.onNodeWithText("L::Books::Der Marsianer").performClick()
        val deadline = System.currentTimeMillis() + 5_000
        while (runBlocking { settings.prefs.first().deck } != "L::Books::Der Marsianer" && System.currentTimeMillis() < deadline) Thread.sleep(50)
        org.junit.Assert.assertEquals("L::Books::Der Marsianer", runBlocking { settings.prefs.first().deck })
    }

    @Test fun aDeckSetIsNotWarnedAbout() {
        runBlocking { settings.setDeck("My::Deck") }
        show(client { throw ConnectException("refused") })
        rule.waitUntil(5_000) { rule.onAllNodesWithText("My::Deck").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(NO_DECK_SETTING).assertDoesNotExist()
    }

    @Test fun noFlagWhenASourceIsOn() {
        runBlocking { settings.setFields(FieldMap(pronunciation = "Pronunciation2")) }
        show(client { throw ConnectException("refused") })
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Field mapping").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("no-pron-source").assertDoesNotExist()
    }

    @Test fun theUrlIsShownOnlyForAnkiConnect() {
        show(client { throw ConnectException("refused") })
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Connection").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("api-url").assertDoesNotExist()
        rule.onNodeWithText("AnkiConnect").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("api-url").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("AnkiDroid").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("api-url").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun unsavedTagsAreFlushedWhenScreenLeaves() {
        var visible by mutableStateOf(true)
        val c = client { throw ConnectException("refused") }
        rule.setContent {
            if (visible) AnkiSettingsScreen(settings, c, NoGateway, CoroutineScope(Dispatchers.Default), onRecheckConfig = {}, onMessage = {})
        }
        rule.waitUntil(5_000) { rule.onAllNodesWithText(LISTS_UNAVAILABLE, substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("tags").performScrollTo().performTextReplacement("flushed-tag")
        visible = false
        rule.waitForIdle()
        val deadline = System.currentTimeMillis() + 5_000
        while (runBlocking { settings.prefs.first().tags } != "flushed-tag" && System.currentTimeMillis() < deadline) Thread.sleep(50)
        org.junit.Assert.assertEquals("flushed-tag", runBlocking { settings.prefs.first().tags })
    }
}
