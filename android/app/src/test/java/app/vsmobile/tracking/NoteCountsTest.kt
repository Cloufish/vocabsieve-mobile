package app.vsmobile.tracking

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.anki.NoteInfo
import app.vsmobile.lang.LemmatizerRegistry
import app.vsmobile.lang.languageInfo
import app.vsmobile.settings.FieldMatch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NoteCountsTest {
    private val registry = LemmatizerRegistry { ApplicationProvider.getApplicationContext<Context>().assets.open(it) }
    private val keys = WordKeys(languageInfo("de"), registry.forLanguage("de"))

    private fun note(vararg f: Pair<String, String>, model: String = "M") = NoteInfo(1, mapOf(*f), model)

    private fun count(vararg notes: NoteInfo, maturity: Maturity = Maturity.MATURE, chosen: Map<String, FieldMatch> = emptyMap()): Map<String, WordRecord> =
        runBlocking {
            val into = HashMap<String, WordRecord>()
            addNotes(into, notes.toList(), maturity, chosen, keys)
            into
        }

    @Test fun defaultFieldsAreWordThenTermAndSentenceThenContextThenExample() {
        assertEquals(FieldMatch("Word", "Sentence"), matchFor("M", setOf("Word", "Term", "Sentence", "Context"), emptyMap()))
        assertEquals(FieldMatch("Term", "Context"), matchFor("M", setOf("Term", "Context", "Example"), emptyMap()))
        assertEquals(FieldMatch("Term", "Example"), matchFor("M", setOf("Term", "Example"), emptyMap()))
        assertEquals(FieldMatch("", ""), matchFor("M", setOf("Front", "Back"), emptyMap()))
    }

    @Test fun aChosenEmptyFieldIgnoresAndAMissingOneIsIgnored() {
        val chosen = mapOf("M" to FieldMatch(word = "", context = "Gone"))
        assertEquals(FieldMatch("", ""), matchFor("M", setOf("Word", "Sentence", "Gone2"), chosen))
        assertEquals(FieldMatch("Word", "Sentence"), matchFor("Other", setOf("Word", "Sentence"), chosen))
        // A half-chosen note type falls back to the default for the part not chosen.
        assertEquals(FieldMatch("Word", "Ctx"), matchFor("M", setOf("Word", "Ctx"), mapOf("M" to FieldMatch(context = "Ctx"))))
    }

    @Test fun aChosenFieldTheNoteLacksDoesNotThrow() {
        val r = count(note("Word" to "Haus"), chosen = mapOf("M" to FieldMatch("Nope", "Nada")))
        assertEquals(emptyMap<String, WordRecord>(), r)
    }

    @Test fun targetIsExcludedFromContext() {
        val r = count(note("Word" to "Haus", "Sentence" to "Das <b>Haus</b> und die Häuser"))
        assertEquals(1, r.getValue("haus").matureTgt)
        assertEquals(0, r.getValue("haus").matureCtx)
        assertEquals(1, r.getValue("und").matureCtx)
        assertEquals(0, r.getValue("und").matureTgt)
    }

    @Test fun youngCountsGoToYoungColumns() {
        val r = count(note("Word" to "Haus", "Sentence" to "und"), maturity = Maturity.YOUNG)
        assertEquals(1, r.getValue("haus").youngTgt)
        assertEquals(1, r.getValue("und").youngCtx)
        assertEquals(0, r.getValue("und").matureCtx)
    }

    @Test fun aWordCountsOncePerSentenceButOncePerNote() {
        val one = count(note("Sentence" to "und Haus und"))
        assertEquals(1, one.getValue("und").matureCtx)
        val two = count(note("Sentence" to "und"), note("Sentence" to "und"))
        assertEquals(2, two.getValue("und").matureCtx)
    }

    @Test fun tagsDoNotJoinWordsAndSoundsGiveNoKey() {
        val r = count(note("Sentence" to "Vorder<br>grund [sound:x.mp3]"))
        assertEquals(setOf("vorder", "grund"), r.keys)
    }

    @Test fun clozeKeepsItsAnswer() {
        val r = count(note("Sentence" to "Das {{c1::Haus::Gebäude}} ist {{c2::groß}}"))
        assertEquals(setOf("der", "sein", "haus", "groß"), r.keys)
    }

    @Test fun nestedClozesKeepTheirAnswers() {
        val r = count(note("Sentence" to "{{c1::Haus {{c2::groß}}::hint}} Wald"))
        assertEquals(setOf("haus", "groß", "wald"), r.keys)
    }

    @Test fun anUnbalancedClozeDoesNotLoop() {
        assertEquals("{{c1::Haus", cleanField("{{c1::Haus"))
    }

    @Test fun aPhraseAsWordIsDropped() {
        val r = count(note("Word" to "ins Haus gehen"))
        assertFalse(r.values.any { it.matureTgt > 0 })
        assertEquals(emptyMap<String, WordRecord>(), r)
    }

    @Test fun theWordFieldIsCleanedLikeTheContext() {
        val r = count(note("Word" to "<div><b>Haus</b></div>&nbsp;[sound:a.mp3]", "Sentence" to "Haus"))
        assertEquals(1, r.getValue("haus").matureTgt)
        assertEquals(0, r.getValue("haus").matureCtx)
    }
}
