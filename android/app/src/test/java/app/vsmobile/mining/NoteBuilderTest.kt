package app.vsmobile.mining

import app.vsmobile.settings.AnkiPrefs
import app.vsmobile.settings.FieldMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteBuilderTest {
    private val draft = NoteDraft(
        bookId = "b", bookTitle = "Der Marsianer", sentence = "Er kommt heute.", word = "kommen",
        definition1 = "to come", definition2 = "to arrive", pronunciationHtml = "<i>ˈkɔmən</i>",
        clipFile = null, imageFile = null, tags = listOf("vocabsieve", "Der_Marsianer"),
    )

    private fun build(d: NoteDraft = draft, anki: AnkiPrefs = AnkiPrefs(), audio: String? = "QQ==", image: String? = "Qg==") =
        NoteBuilder.build(d, anki, "Deck", "vsm_1.mp3", "vsm_1.jpg", audio, image)

    @Test fun boldsAndCapitalizes() {
        assertEquals("Er <b>kommt</b> heute.", NoteBuilder.formatSentence("er kommt heute.", "kommt", true, true))
    }

    @Test fun boldsOnlyWholeWordFirstOccurrence() {
        assertEquals(
            "Das Haus, das <b>Häuser</b> hat",
            NoteBuilder.formatSentence("Das Haus, das Häuser hat", "Häuser", true, false),
        )
        assertEquals("Das <b>Haus</b> und das Haus", NoteBuilder.formatSentence("Das Haus und das Haus", "haus", true, false))
        assertEquals("Das Haus", NoteBuilder.formatSentence("Das Haus", "Hau", true, false))
        assertEquals("Das Haus", NoteBuilder.formatSentence("Das Haus", "Maus", true, false))
    }

    @Test fun boldOffAndMultiWordSelection() {
        assertEquals("er kommt", NoteBuilder.formatSentence("er kommt", "kommt", false, false))
        assertEquals(
            "Er <b>fängt … an</b>",
            NoteBuilder.formatSentence("Er fängt … an", "fängt … an", true, false),
        )
    }

    @Test fun selectionStartBoldsExactlyThatSpanInUnspacedText() {
        val s = "昨日りんごを食べました"
        assertEquals("昨日りんごを<b>食べました</b>", NoteBuilder.formatSentence(s, "食べました", true, false, selectionStart = 6))
        assertEquals(s, NoteBuilder.formatSentence(s, "食べました", true, false)) // no offset: the word-boundary search finds nothing
        assertEquals("学生は<b>学</b>校へ", NoteBuilder.formatSentence("学生は学校へ", "学", true, false, selectionStart = 3))
        assertEquals("<b>学</b>生は学校へ", NoteBuilder.formatSentence("学生は学校へ", "学", true, false, selectionStart = 0))
    }

    @Test fun selectionStartPicksTheTappedOccurrenceInSpacedText() {
        assertEquals("Das Haus und das <b>Haus</b>", NoteBuilder.formatSentence("Das Haus und das Haus", "Haus", true, false, selectionStart = 17))
        assertEquals("Er <b>kommt</b> heute.", NoteBuilder.formatSentence("er kommt heute.", "kommt", true, true, selectionStart = 3))
        assertEquals("er kommt heute.", NoteBuilder.formatSentence("er kommt heute.", "kommt", false, false, selectionStart = 3))
    }

    @Test fun editedSentenceFallsBackToTheSearch() {
        // The offset no longer points at the selection: the old whole-word search is used.
        assertEquals("Gestern <b>kommt</b> er", NoteBuilder.formatSentence("Gestern kommt er", "kommt", true, false, selectionStart = 3))
        assertEquals("Gestern kommt er", NoteBuilder.formatSentence("Gestern kommt er", "geht", true, false, selectionStart = 3))
        assertEquals("kurz", NoteBuilder.formatSentence("kurz", "kommt", true, false, selectionStart = 3))
        assertEquals("今日は寒い", NoteBuilder.formatSentence("今日は寒い", "食べました", true, false, selectionStart = 6))
    }

    @Test fun capitalisingThatChangesLengthKeepsTheOffsetOnTheSelection() {
        assertEquals("SSx <b>kommt</b>", NoteBuilder.formatSentence("ßx kommt", "kommt", true, true, selectionStart = 3))
    }

    @Test fun bookTagReplacesWhitespaceRuns() {
        assertEquals("Der_Marsianer", NoteBuilder.bookTag("Der  Marsianer"))
    }

    @Test fun defaultMappingPutsAudioOnSentenceField() {
        val n = build()
        assertEquals(listOf("Sentence"), n.audio.single().fields)
        assertEquals("QQ==", n.audio.single().base64)
        assertEquals("Er kommt heute.", n.fields["Sentence"])
        assertEquals("kommen", n.fields["Word"])
        assertEquals("to come", n.fields["Definition"])
        assertEquals("to arrive", n.fields["Definition#2"])
        assertTrue("Pronunciation" !in n.fields)
        assertTrue(n.picture.isEmpty())
        assertEquals("vocabsieve-notes", n.model)
        assertEquals("Deck", n.deck)
    }

    @Test fun sentenceAudioFieldTakesTheAudio() {
        val n = build(anki = AnkiPrefs(fields = FieldMap(sentenceAudio = "Audio")))
        assertEquals(listOf("Audio"), n.audio.single().fields)
    }

    @Test fun imageAttachedOnlyWhenMapped() {
        val n = build(anki = AnkiPrefs(fields = FieldMap(image = "Picture", pronunciation = "Pron")))
        assertEquals(listOf("Picture"), n.picture.single().fields)
        assertEquals("", n.fields["Picture"])
        assertEquals("<i>ˈkɔmən</i>", n.fields["Pron"])
    }

    @Test fun noMediaWithoutBase64() {
        val n = build(audio = null, image = null)
        assertTrue(n.audio.isEmpty() && n.picture.isEmpty())
    }

    private fun pronDraft() = draft.copy(pronunciationFile = java.io.File("/tmp/0123abcd.ogg"))

    @Test fun pronunciationIsAttachedAfterTheClipOnItsMappedField() {
        val n = NoteBuilder.build(pronDraft(), AnkiPrefs(fields = FieldMap(pronunciation = "Pron")), "Deck", "vsm_1.mp3", null, "QQ==", null, pronBase64 = "UA==")
        assertEquals(listOf("vsm_1.mp3", "vs-pron-0123abcd.ogg"), n.audio.map { it.filename })
        assertEquals(listOf(listOf("Sentence"), listOf("Pron")), n.audio.map { it.fields })
        assertEquals("UA==", n.audio[1].base64)
    }

    @Test fun pronunciationIsNotAttachedWhenTheFieldIsUnmapped() {
        val n = NoteBuilder.build(pronDraft(), AnkiPrefs(), "Deck", "vsm_1.mp3", null, "QQ==", null, pronBase64 = "UA==")
        assertEquals(listOf("vsm_1.mp3"), n.audio.map { it.filename })
    }

    @Test fun pronunciationNeedsItsBase64() {
        val n = NoteBuilder.build(pronDraft(), AnkiPrefs(fields = FieldMap(pronunciation = "Pron")), "Deck", "vsm_1.mp3", null, "QQ==", null)
        assertEquals(listOf("vsm_1.mp3"), n.audio.map { it.filename })
    }

    @Test fun unverifiedAddsTag() {
        assertEquals(listOf("vocabsieve", "Der_Marsianer"), build().tags)
        assertEquals(listOf("vocabsieve", "Der_Marsianer", "vs-unverified"), build(draft.copy(unverified = true)).tags)
    }

    @Test fun deckHelpers() {
        assertEquals("G", resolveDeck("G", null))
        assertEquals("O", resolveDeck("G", "O"))
        assertEquals(
            "Language Learning::German::GERMAN Sentence Mining::Books::Testbuch",
            suggestedBookDeck("Language Learning::German::GERMAN Sentence Mining::Books::Der Marsianer", "Testbuch"),
        )
        assertEquals("Deck::Testbuch", suggestedBookDeck("Deck", "Testbuch"))
    }

    @Test fun aDeckNamesTheBookWhenItHasEveryWordOfItsTitle() {
        val deck = "Language Learning::German::GERMAN Sentence Mining::Books::Der Marsianer"
        assertTrue(deckNamesBook(deck, "Der Marsianer"))
        assertTrue(deckNamesBook(deck.lowercase(), "Der Marsianer"))
        assertTrue(deckNamesBook("Books::Das Jesus-Video", "Andreas Eschbach - Das Jesus-Video"))
        assertTrue(deckNamesBook("Books::Flammender Zorn", "10 Flammender Zorn"))
        assertTrue(deckNamesBook("Books::Nemesis Töchter", "Tara-Louise Wittwer - Nemesis' Töchter [Ungekürzt]"))
        assertTrue(deckNamesBook("Books::1984", "1984"))
        assertFalse(deckNamesBook(deck, "Andreas Eschbach - Das Jesus-Video"))
        assertFalse(deckNamesBook("Books::Der Marsianer", "Der Mars"))
        assertFalse(deckNamesBook("", "Der Marsianer"))
    }
}

class NoteBuilderEscapeTest {
    @Test fun sentenceAndWordAreEscapedBeforeBolding() {
        assertEquals("<b>a &lt; b</b> &amp; c", NoteBuilder.formatSentence("a < b & c", "a < b", true, false))
        assertEquals("a &lt; <b>b</b> &amp; c", NoteBuilder.formatSentence("a < b & c", "b", true, false))
        assertEquals("a &lt; b &amp; c", NoteBuilder.formatSentence("a < b & c", "", false, false))
        val d = NoteDraft(
            bookId = "b", bookTitle = "T", sentence = "x", word = "a < b & c", definition1 = "", definition2 = "",
            clipFile = null, imageFile = null, tags = emptyList(),
        )
        val note = NoteBuilder.build(d, AnkiPrefs(), "Deck", null, null, null, null)
        assertEquals("a &lt; b &amp; c", note.fields["Word"])
    }

    @Test fun aSeparatedParticleIsBoldedToo() {
        assertEquals(
            "Er <b>fängt</b> morgen <b>an</b>.",
            NoteBuilder.formatSentence("er fängt morgen an.", "fängt", bold = true, capitalize = true, selectionStart = 3, alsoBold = 16..17),
        )
        assertEquals("Er fängt morgen an.", NoteBuilder.formatSentence("Er fängt morgen an.", "fängt", bold = false, capitalize = false, alsoBold = 16..17))
    }
}
