package app.vsmobile.mining

import app.vsmobile.settings.AnkiPrefs
import app.vsmobile.settings.FieldMap
import org.junit.Assert.assertEquals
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
}
