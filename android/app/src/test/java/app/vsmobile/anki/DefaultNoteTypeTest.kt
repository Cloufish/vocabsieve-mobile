package app.vsmobile.anki

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeGateway(
    var installed: Boolean = true,
    var permission: Boolean = true,
    var models: Map<Long, String>? = emptyMap(),
    var decks: Map<Long, String>? = emptyMap(),
    var modelId: Long? = 42,
    var deckId: Long? = 7,
) : AnkiDroidGateway {
    var addModelCalls = 0
    var addDeckCalls = 0
    var addedName: String? = null
    var addedFields: List<String>? = null
    var addedFront: String? = null
    var addedBack: String? = null
    var addedCss: String? = null
    var addedDeck: String? = null

    override fun isInstalled() = installed
    override fun hasPermission() = permission
    override fun modelNames() = models
    override fun deckNames() = decks
    override fun addCustomModel(name: String, fields: List<String>, front: String, back: String, css: String): Long? {
        addModelCalls++
        addedName = name; addedFields = fields; addedFront = front; addedBack = back; addedCss = css
        return modelId
    }
    override fun addDeck(name: String): Long? {
        addDeckCalls++
        addedDeck = name
        return deckId
    }
}

class DefaultNoteTypeTest {
    @Test fun notInstalled() {
        val gw = FakeGateway(installed = false)
        assertEquals(DefaultModelResult.AnkiDroidMissing, createDefaultNoteType(gw, "D", "de"))
        assertEquals(0, gw.addModelCalls)
        assertEquals(0, gw.addDeckCalls)
    }

    @Test fun noPermission() {
        val gw = FakeGateway(permission = false)
        assertEquals(DefaultModelResult.PermissionNeeded, createDefaultNoteType(gw, "D", "de"))
        assertEquals(0, gw.addModelCalls)
    }

    @Test fun alreadyExists() {
        val gw = FakeGateway(models = mapOf(5L to "vocabsieve-notes"), decks = mapOf(1L to "D"))
        assertEquals(DefaultModelResult.AlreadyExists(deckCreated = false), createDefaultNoteType(gw, "D", "de"))
        assertEquals(0, gw.addModelCalls)
        assertEquals(0, gw.addDeckCalls)
    }

    @Test fun alreadyExistsStillCreatesMissingDeck() {
        val gw = FakeGateway(models = mapOf(5L to "vocabsieve-notes"), decks = mapOf(1L to "Other"))
        assertEquals(DefaultModelResult.AlreadyExists(deckCreated = true), createDefaultNoteType(gw, "D", "de"))
        assertEquals(0, gw.addModelCalls)
        assertEquals("D", gw.addedDeck)
    }

    @Test fun alreadyExistsWithRefusedDeckFails() {
        val gw = FakeGateway(models = mapOf(5L to "vocabsieve-notes"), deckId = null)
        assertEquals(DefaultModelResult.Failed("AnkiDroid couldn't create the deck"), createDefaultNoteType(gw, "D", "de"))
    }

    @Test fun createsModelAndMissingDeck() {
        val gw = FakeGateway(decks = mapOf(1L to "Other"))
        assertEquals(DefaultModelResult.Created(42, deckCreated = true), createDefaultNoteType(gw, "D", "de"))
        assertEquals("vocabsieve-notes", gw.addedName)
        assertEquals(DefaultNoteType.FIELDS, gw.addedFields)
        assertEquals(DefaultNoteType.forLanguage("de").front, gw.addedFront)
        assertEquals(DefaultNoteType.forLanguage("de").back, gw.addedBack)
        assertEquals(DefaultNoteType.forLanguage("de").css, gw.addedCss)
        assertEquals("D", gw.addedDeck)
    }

    @Test fun existingDeckIsNotRecreated() {
        val gw = FakeGateway(decks = mapOf(1L to "D"))
        assertEquals(DefaultModelResult.Created(42, deckCreated = false), createDefaultNoteType(gw, "D", "de"))
        assertEquals(0, gw.addDeckCalls)
    }

    @Test fun refusedModelIsFailureAndSkipsDeck() {
        val gw = FakeGateway(modelId = null)
        val r = createDefaultNoteType(gw, "D", "de")
        assertEquals(DefaultModelResult.Failed("AnkiDroid refused to create the note type"), r)
        assertEquals(0, gw.addDeckCalls)
    }

    @Test fun unreadableModelListIsFailureWithoutAdding() {
        val gw = FakeGateway(models = null)
        assertTrue(createDefaultNoteType(gw, "D", "de") is DefaultModelResult.Failed)
        assertEquals(0, gw.addModelCalls)
    }

    private val all = listOf("en", "fr", "de", "it", "es", "pt", "el", "nl", "pl", "zh", "ja", "ko", "vi", "ar")

    @Test fun onlyLanguagesThatNeedItHaveANoteTypeOfTheirOwn() {
        assertEquals(
            listOf("vocabsieve-notes-zh", "vocabsieve-notes-ja", "vocabsieve-notes-ko", "vocabsieve-notes-ar"),
            all.map(DefaultNoteType::nameFor).filter { it != "vocabsieve-notes" },
        )
        assertEquals("vocabsieve-notes-he", DefaultNoteType.nameFor("he"))
    }

    @Test fun everyNoteTypeShowsTheSameFields() {
        for (l in all) {
            val t = DefaultNoteType.forLanguage(l)
            assertTrue(l, "{{Sentence}}" in t.front && "{{Word}}" !in t.front)
            for (f in DefaultNoteType.FIELDS - "Sentence") assertEquals("$l $f", 1, t.back.split("{{$f}}").size - 1)
            assertTrue(l, "{{FrontSide}}" in t.back)
        }
    }

    @Test fun arabicCardsReadFromTheRightAndTheirDefinitionsByTheirOwnText() {
        val t = DefaultNoteType.forLanguage("ar")
        assertEquals("<div class=\"sentence\" lang=\"ar\" dir=\"rtl\">{{Sentence}}</div>", t.front)
        assertTrue("<div class=\"word\" lang=\"ar\" dir=\"rtl\">{{Word}}</div><div dir=\"auto\">{{Definition}}</div>" in t.back)
        assertTrue("Noto Naskh Arabic" in t.css && "text-align:start" in t.css)
    }

    @Test fun cardsWithChineseCharactersSayWhichLanguageTheyAre() {
        assertTrue("lang=\"zh-Hans\"" in DefaultNoteType.forLanguage("zh").front)
        assertTrue("lang=\"ja\"" in DefaultNoteType.forLanguage("ja").front)
        assertTrue("lang=\"ko\"" in DefaultNoteType.forLanguage("ko").front)
        assertTrue("word-break:keep-all" in DefaultNoteType.forLanguage("ko").css)
    }

    @Test fun aJapaneseNoteTypeIsAddedBesideTheOneThatIsThere() {
        val gw = FakeGateway(models = mapOf(5L to "vocabsieve-notes"), decks = mapOf(1L to "D"))
        assertEquals(DefaultModelResult.Created(42, deckCreated = false), createDefaultNoteType(gw, "D", "ja"))
        assertEquals("vocabsieve-notes-ja", gw.addedName)
        assertEquals(DefaultNoteType.FIELDS, gw.addedFields)
    }

    @Test fun fieldMapMapsEveryRoleToSameNamedField() {
        val m = DefaultNoteType.fieldMap()
        assertEquals("Sentence audio", m.sentenceAudio)
        assertEquals("Image", m.image)
        assertEquals("Pronunciation", m.pronunciation)
        assertEquals(DefaultNoteType.FIELDS - "Image", m.mapped().map { it.second })
    }
}
