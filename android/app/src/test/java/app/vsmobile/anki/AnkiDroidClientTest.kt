package app.vsmobile.anki

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.util.Base64

/** Answers like AnkiDroid's CardContentProvider (v2.25.3) for the parts the client uses. */
class FakeAnkiDroid : ContentProvider() {
    class Row(val id: Long, val mid: Long, val flds: String, val tags: String = "")

    val notes = mutableListOf<Row>()
    val searches = mutableListOf<String?>()
    val selections = mutableListOf<String?>()
    val moved = mutableListOf<Pair<String, Long>>()
    val media = mutableListOf<Pair<String, String>>()
    var failure: RuntimeException? = null
    var moveFailure: RuntimeException? = null
    var found: List<Long> = emptyList()

    /** An error that can't cross the process border reaches the client as a null answer. */
    var silentFailure = false
    var badSearch: String? = null

    /** Answer the first search with nothing although these match. */
    var missedOnce: List<Long> = emptyList()
    var gate: java.util.concurrent.CountDownLatch? = null

    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor? {
        gate?.await()
        failure?.let { throw it }
        if (silentFailure) return null
        val c = MatrixCursor(projection!!)
        when (uri.pathSegments.joinToString("/").replace(Regex("\\d+"), "#")) {
            "notes/#" -> {}
            "notes" -> {
                searches += selection
                if (badSearch?.let { it in selection!! } == true) return null
                Regex(" or nid:(\\d+)$").find(selection!!)?.let { c.addRow(arrayOf(it.groupValues[1].toLong())); missedOnce.forEach { id -> c.addRow(arrayOf(id)) }; return c }
                if (found.isEmpty()) return null; found.forEach { c.addRow(arrayOf(it)) }
            }
            "notes_v#" -> {
                selections += selection
                val ids = Regex("id in \\((.*)\\)").find(selection!!)?.groupValues?.get(1)?.split(",")?.map { it.toLong() }
                val csum = Regex("csum = (\\d+)").find(selection)?.groupValues?.get(1)?.toLong()
                val mid = Regex("mid = (\\d+)").find(selection)?.groupValues?.get(1)?.toLong()
                if ("max(id)" in selection) { notes.maxByOrNull { it.id }?.let { c.addRow(arrayOf(it.id)) }; return c }
                notes.filter { n ->
                    (ids == null || n.id in ids) && (mid == null || n.mid == mid) &&
                        (csum == null || fieldChecksum(n.flds.substringBefore('\u001f')) == csum || args.orEmpty().any { n.flds.startsWith(it) })
                }.forEach { n -> c.addRow(projection.map { col -> when (col) { "_id" -> n.id; "mid" -> n.mid; else -> n.flds } }) }
            }
            "notes/#/cards" -> { c.addRow(arrayOf("0")); c.addRow(arrayOf("1")) }
            "models" -> {
                c.addRow(arrayOf<Any>(7L, "vocab", "Sentence\u001fWord\u001fAudio\u001fImage"))
                c.addRow(arrayOf<Any>(8L, "Basic", "Front\u001fBack"))
            }
            "decks" -> { c.addRow(arrayOf<Any>("Default", 1L, "false")); c.addRow(arrayOf<Any>("German::Books", 2L, "false")); c.addRow(arrayOf<Any>("Cram", 3L, "true")) }
            else -> throw IllegalArgumentException("uri $uri is not supported")
        }
        return c
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        failure?.let { throw it }
        if (uri.lastPathSegment == "media") {
            val file = Uri.parse(values!!.getAsString("file_uri"))
            media += values.getAsString("preferred_name") to context!!.contentResolver.openInputStream(file)!!.use { it.readBytes().decodeToString() }
            return Uri.parse("file:///" + values.getAsString("preferred_name") + "-stored." + file.path!!.substringAfterLast('.'))
        }
        val id = 100L + notes.size
        notes += Row(id, values!!.getAsLong("mid"), values.getAsString("flds"), values.getAsString("tags"))
        return Uri.withAppendedPath(uri, "$id")
    }

    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?): Int {
        moveFailure?.let { throw it }
        moved += uri.pathSegments.drop(1).joinToString("/") to values!!.getAsLong("deck_id")
        return 1
    }

    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun getType(uri: Uri): String? = null
}

@RunWith(RobolectricTestRunner::class)
class AnkiDroidClientTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var fake: FakeAnkiDroid
    private var installed = true
    private var allowed = true
    private val client = AnkiDroidClient(context, Dispatchers.Unconfined, { installed }, { allowed }, Uri::fromFile)

    @Before fun setUp() {
        fake = Robolectric.buildContentProvider(FakeAnkiDroid::class.java).create("com.ichi2.anki.flashcards").get()
    }

    private fun b64(s: String) = Base64.getEncoder().encodeToString(s.toByteArray())
    private fun note(sentence: String = "Er kommt.", deck: String = "German::Books", model: String = "vocab", dup: Boolean = false) =
        NewNote(deck, model, mapOf("Word" to "kommen", "Sentence" to sentence), listOf("vocabsieve", "Der Marsianer"), allowDuplicate = dup)

    private fun problemOf(r: Result<*>) = (r.exceptionOrNull() as AnkiError.Unreachable).problem

    @Test fun listsComeFromAnkiDroid() = runBlocking {
        assertTrue(client.version().isSuccess)
        assertEquals(listOf("Default", "German::Books", "Cram"), client.deckNames().getOrThrow())
        assertEquals(listOf("vocab", "Basic"), client.modelNames().getOrThrow())
        assertEquals(listOf("Front", "Back"), client.modelFieldNames("Basic").getOrThrow())
        assertTrue(client.modelFieldNames("gone").exceptionOrNull() is AnkiError.Api)
    }

    @Test fun searchIsPassedOnAndNoMatchIsAnEmptyList() = runBlocking {
        assertEquals(emptyList<Long>(), client.findNotes("prop:ivl>=14").getOrThrow())
        fake.found = listOf(3, 4)
        assertEquals(listOf(3L, 4L), client.findNotes("deck:\"A b\" prop:ivl<14").getOrThrow())
        assertEquals(listOf("prop:ivl>=14", "deck:\"A b\" prop:ivl<14"), fake.searches)
    }

    /** An empty list here would make the tracker forget every word. */
    @Test fun aFailedSearchIsNotAnEmptyList() = runBlocking {
        fake.notes += FakeAnkiDroid.Row(5, 7, "S\u001fW\u001f\u001f")
        assertEquals(emptyList<Long>(), client.findNotes("nothing").getOrThrow())
        fake.badSearch = "prop:"
        assertTrue(client.findNotes("prop:").exceptionOrNull() is AnkiError.Api)
        fake.badSearch = null
        fake.silentFailure = true
        assertEquals(AnkiProblem.NOT_SET_UP, problemOf(client.findNotes("nothing")))
        assertEquals(AnkiProblem.NOT_SET_UP, problemOf(client.version()))
        assertEquals(AnkiProblem.NOT_SET_UP, problemOf(client.deckNames()))
        assertEquals(AnkiProblem.NOT_SET_UP, problemOf(client.canAddNotes(listOf(note()))))
    }

    @Test fun notesInfoNamesTheFieldsAndSkipsDeletedNotes() = runBlocking {
        fake.notes += FakeAnkiDroid.Row(5, 7, "S\u001fW\u001f\u001f")
        val info = client.notesInfo(listOf(5, 6)).getOrThrow()
        assertEquals(listOf(NoteInfo(5, mapOf("Sentence" to "S", "Word" to "W", "Audio" to "", "Image" to ""), "vocab")), info)
        assertEquals(emptyList<NoteInfo>(), client.notesInfo(emptyList()).getOrThrow())
    }

    @Test fun manyNotesAreReadInParts() = runBlocking {
        client.notesInfo((1L..1200L).toList()).getOrThrow()
        assertEquals(3, fake.selections.size)
    }

    @Test fun addNotePutsFieldsInOrderAndCardsInTheDeck() = runBlocking {
        val id = client.addNote(note()).getOrThrow()
        val row = fake.notes.single()
        assertEquals(id, row.id)
        assertEquals("Er kommt.\u001fkommen\u001f\u001f", row.flds)
        assertEquals("vocabsieve Der_Marsianer", row.tags)
        assertEquals(listOf("100/cards/0" to 2L, "100/cards/1" to 2L), fake.moved)
    }

    @Test fun mediaIsStoredUnderTheNameAnkiDroidReturnsAndTheCopyIsDeleted() = runBlocking {
        val n = note().copy(
            audio = listOf(MediaAttachment("vsm_1.mp3", b64("sound"), listOf("Audio")), MediaAttachment("vsm_p.ogg", b64("pron"), listOf("Audio"))),
            picture = listOf(MediaAttachment("vsm_1.jpg", b64("pic"), listOf("Image"))),
        )
        client.addNote(n).getOrThrow()
        assertEquals(listOf("vsm_1" to "sound", "vsm_p" to "pron", "vsm_1" to "pic"), fake.media)
        assertEquals(
            "Er kommt.\u001fkommen\u001f[sound:vsm_1-stored.mp3][sound:vsm_p-stored.ogg]\u001f<img src=\"vsm_1-stored.jpg\">",
            fake.notes.single().flds,
        )
        assertEquals(0, File(context.cacheDir, "anki-media").listFiles().orEmpty().size)
    }

    @Test fun missingDeckOrNoteTypeAddsNothing() = runBlocking {
        val withAudio = note(deck = "gone").copy(audio = listOf(MediaAttachment("a.mp3", b64("x"), listOf("Audio"))))
        assertTrue(client.addNote(withAudio).exceptionOrNull() is AnkiError.Api)
        assertTrue(client.addNote(note(model = "gone")).exceptionOrNull() is AnkiError.Api)
        assertTrue(fake.notes.isEmpty() && fake.media.isEmpty())
    }

    /** Any failure here would make the outbox add the note again. */
    @Test fun aNoteWhoseCardsCantBeMovedIsStillReportedAsAdded() = runBlocking {
        fake.moveFailure = IllegalStateException("busy")
        assertEquals(100L, client.addNote(note()).getOrThrow())
        assertEquals(1, fake.notes.size)
    }

    @Test fun aFilteredDeckIsRefusedBeforeAnythingIsAdded() = runBlocking {
        assertTrue(client.addNote(note(deck = "Cram")).exceptionOrNull() is AnkiError.Api)
        assertTrue(fake.notes.isEmpty())
    }

    @Test fun aSentenceFollowedByItsAudioIsADuplicateToo() = runBlocking {
        val withAudio = note().copy(audio = listOf(MediaAttachment("a.mp3", b64("x"), listOf("Sentence"))))
        client.addNote(withAudio).getOrThrow()
        assertEquals(listOf(false, true), client.canAddNotes(listOf(withAudio, note("Er kommt"))).getOrThrow())
    }

    @Test fun aSearchThatMissedItsHitsIsAFailure() = runBlocking {
        fake.notes += FakeAnkiDroid.Row(5, 7, "S\u001fW\u001f\u001f")
        fake.missedOnce = listOf(3)
        assertTrue(client.findNotes("deck:x").exceptionOrNull() is AnkiError.Unreachable)
    }

    @Test fun aBusyAnkiDroidIsNotWaitedForForever() = runBlocking {
        val gate = java.util.concurrent.CountDownLatch(1)
        fake.gate = gate
        val quick = AnkiDroidClient(context, Dispatchers.IO, { true }, { true }, Uri::fromFile, readTimeoutMs = 50)
        assertTrue(quick.deckNames().exceptionOrNull() is AnkiError.Unreachable)
        assertTrue(quick.addNote(note()).exceptionOrNull() is AnkiError.Unreachable)
        gate.countDown()
        var ok = false
        repeat(100) { if (!ok) { ok = quick.deckNames().isSuccess; kotlinx.coroutines.delay(20) } }
        assertTrue(ok)
        assertTrue(fake.notes.isEmpty())
    }

    @Test fun duplicatesAreFoundByNoteTypeAndText() = runBlocking {
        fake.notes += FakeAnkiDroid.Row(5, 7, "Er <b>kommt</b>.\u001fw\u001f\u001f")
        fake.notes += FakeAnkiDroid.Row(6, 8, "Basic one\u001fback")
        val r = client.canAddNotes(
            listOf(note(), note(dup = true), note("Neu."), note("Basic one"), note(" ")),
        ).getOrThrow()
        assertEquals(listOf(false, true, true, true, true), r)
        // Not "false": that would be shown as a duplicate.
        assertTrue(client.canAddNotes(listOf(note(model = "gone"))).exceptionOrNull() is AnkiError.Api)
    }

    @Test fun eachProblemIsNamedAndKeepsNotesWaiting() = runBlocking {
        allowed = false
        assertEquals(AnkiProblem.NO_ACCESS, problemOf(client.addNote(note())))
        installed = false
        assertEquals(AnkiProblem.NOT_INSTALLED, problemOf(client.version()))
        assertEquals(AnkiProblem.NOT_INSTALLED, problemOf(client.guiBrowse("nid:1")))
        installed = true; allowed = true
        fake.failure = IllegalStateException("AnkiDroid storage is not configured")
        assertEquals(AnkiProblem.NOT_SET_UP, problemOf(client.version()))
        fake.failure = SecurityException("Permission not granted")
        assertEquals(AnkiProblem.NO_ACCESS, problemOf(client.findNotes("x")))
        fake.failure = IllegalArgumentException("bad search")
        assertEquals("bad search", (client.findNotes("x").exceptionOrNull() as AnkiError.Api).apiMessage)
    }

    @Test fun browserSearchIsEncoded() = runBlocking {
        client.guiBrowse("deck:\"A & B::C\" nid:5").getOrThrow()
        val intent = shadowOf(context as android.app.Application).nextStartedActivity
        assertEquals("com.ichi2.anki", intent.`package`)
        assertEquals("x-callback-url", intent.data!!.authority)
        assertEquals("deck:\"A & B::C\" nid:5", intent.data!!.getQueryParameter("search"))
    }

    @Test fun checksumIsAnkis() {
        // First 8 hex digits of sha1("test") = a94a8fe5...
        assertEquals(0xa94a8fe5L, fieldChecksum("test"))
        assertEquals(fieldChecksum("a & b c"), fieldChecksum("<b>a</b> &amp; b&nbsp;c"))
        assertFalse(fieldChecksum("<img src=\"a.jpg\">") == fieldChecksum("<img src=\"b.jpg\">"))
    }
}
