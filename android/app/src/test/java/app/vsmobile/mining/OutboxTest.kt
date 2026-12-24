package app.vsmobile.mining

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.anki.AnkiClient
import app.vsmobile.anki.AnkiConnect
import app.vsmobile.anki.AnkiError
import app.vsmobile.anki.NewNote
import app.vsmobile.anki.Transport
import app.vsmobile.data.AppDatabase
import app.vsmobile.data.NoteDao
import app.vsmobile.data.NoteEntity
import app.vsmobile.data.NoteStatus
import app.vsmobile.settings.AnkiPrefs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.net.ConnectException
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

private class FakeAnki : Transport {
    @Volatile var reachable = true
    @Volatile var gate: CompletableDeferred<Unit>? = null
    val entered = AtomicInteger()
    val addBodies: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val requests = AtomicInteger()
    private val nextId = AtomicInteger(1000)

    /** After recording an addNote, throw a read timeout once (the reply was lost). */
    @Volatile var loseNextReply = false
    @Volatile var canAdd = true
    @Volatile var decks: List<String>? = listOf("Deck", "Global")
    val deckNamesCalls = AtomicInteger()
    @Volatile var canAddError: String? = null
    /** Ids findNotes answers with; the queries asked are kept. */
    @Volatile var found: List<Long> = emptyList()
    val queries: MutableList<String> = Collections.synchronizedList(mutableListOf())
    /** The note ids each deleteNotes asked for. */
    val deleted: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /** Called for each addNote with the sentence; return an error message to answer with an API error. */
    @Volatile var apiError: (String) -> String? = { null }

    override suspend fun post(url: String, body: String, timeoutMs: Int): String {
        requests.incrementAndGet()
        val req = Json.parseToJsonElement(body).jsonObject
        val action = req["action"]!!.jsonPrimitive.content
        if (!reachable) throw ConnectException("refused")
        return when (action) {
            "addNote" -> {
                entered.incrementAndGet()
                gate?.await()
                if (!reachable) throw ConnectException("refused")
                addBodies += body
                if (loseNextReply) { loseNextReply = false; throw java.net.SocketTimeoutException("Read timed out") }
                val sentence = req["params"]!!.jsonObject["note"]!!.jsonObject["fields"]!!.jsonObject["Sentence"]!!.jsonPrimitive.content
                val err = apiError(sentence)
                if (err != null) """{"result":null,"error":"$err"}""" else """{"result":${nextId.incrementAndGet()},"error":null}"""
            }
            "deckNames" -> { deckNamesCalls.incrementAndGet(); """{"result":[${decks!!.joinToString(",") { "\"$it\"" }}],"error":null}""" }
            "findNotes" -> { queries += req["params"]!!.jsonObject["query"]!!.jsonPrimitive.content; """{"result":${found},"error":null}""" }
            "deleteNotes" -> { deleted += req["params"]!!.jsonObject["notes"].toString(); """{"result":null,"error":null}""" }
            "canAddNotes" -> canAddError?.let { """{"result":null,"error":"$it"}""" } ?: """{"result":[$canAdd],"error":null}"""
            else -> error(action)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
class OutboxTest {
    private lateinit var db: AppDatabase
    private lateinit var dao: NoteDao
    private lateinit var transport: FakeAnki
    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private var enabled = true
    private var now = 1_000L

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        dao = db.noteDao()
        transport = FakeAnki()
        dir = Files.createTempDirectory("outbox").toFile()
        scope = CoroutineScope(Dispatchers.Default + Job())
        enabled = true
    }

    @After fun tearDown() {
        // Cancel and wait: work still running on a closed database fails later tests (SQLiteDatabase already closed).
        runBlocking { scope.coroutineContext[Job]!!.cancelAndJoin() }
        db.close()
        dir.deleteRecursively()
    }

    private fun outbox(globalDeck: String? = null) =
        Outbox(dao, AnkiConnect(transport) { "http://x" }, File(dir, "outbox"), { ++now }, scope, { enabled }, { globalDeck })

    private fun tmp(name: String, content: String = "data"): File = File(dir, name).also { it.writeText(content) }

    private fun draft(sentence: String = "Er kommt heute.", clip: Boolean = true) = NoteDraft(
        bookId = "b", bookTitle = "T", sentence = sentence, word = "kommen", definition1 = "d1", definition2 = "d2",
        clipFile = if (clip) tmp("clip-${sentence.hashCode()}.mp3") else null, imageFile = null, tags = listOf("vocabsieve"),
    )

    private fun <T> run(block: suspend () -> T): T = runBlocking { withTimeout(20_000) { block() } }

    private suspend fun waitUntil(cond: () -> Boolean) { while (!cond()) kotlinx.coroutines.delay(5) }

    private fun outboxFiles() = File(dir, "outbox").listFiles().orEmpty().toList()

    @Test fun enqueueSendsWhenReachable() = run {
        val ob = outbox()
        val id = ob.enqueue(draft(), AnkiPrefs(), "Deck", false)
        ob.retryNow()
        val n = dao.get(id)!!
        assertEquals(NoteStatus.SENT, n.status)
        assertNotNull(n.ankiNoteId)
        assertTrue(outboxFiles().isEmpty())
        val sent = Json.parseToJsonElement(transport.addBodies.single()).jsonObject["params"]!!.jsonObject["note"]!!.jsonObject
        assertEquals("Deck", sent["deckName"]!!.jsonPrimitive.content)
        val audio = sent["audio"]!!.jsonArray.single().jsonObject
        assertEquals("ZGF0YQ==", audio["data"]!!.jsonPrimitive.content)
        assertEquals("Sentence", audio["fields"]!!.jsonArray.single().jsonPrimitive.content)
        assertTrue(audio["filename"]!!.jsonPrimitive.content.matches(Regex("vsm_\\d+\\.mp3")))
    }

    @Test fun unreachableKeepsPending() = run {
        transport.reachable = false
        val ob = outbox()
        val id = ob.enqueue(draft(), AnkiPrefs(), "Deck", false)
        ob.retryNow()
        assertEquals(NoteStatus.PENDING, dao.get(id)!!.status)
        assertEquals(1, outboxFiles().size)
        transport.reachable = true
        ob.retryNow()
        assertEquals(NoteStatus.SENT, dao.get(id)!!.status)
        assertEquals(1, transport.addBodies.size)
        assertTrue(outboxFiles().isEmpty())
    }

    @Test fun unreachableStopsTheDrain() = run {
        transport.reachable = false
        val ob = outbox()
        dao.insert(row("A."))
        dao.insert(row("B."))
        ob.retryNow()
        assertEquals(2, transport.requests.get()) // the first unreachable answer ends the drain, after asking whether Anki is back
        assertEquals(listOf(NoteStatus.PENDING, NoteStatus.PENDING), dao.pendingIds().map { dao.get(it)!!.status })
    }

    @Test fun apiErrorMarksFailedAndContinues() = run {
        transport.apiError = { if (it == "A.") "model was not found" else null }
        val ob = outbox()
        val a = ob.enqueue(draft("A."), AnkiPrefs(), "Deck", false)
        val b = ob.enqueue(draft("B."), AnkiPrefs(), "Deck", false)
        ob.retryNow()
        assertEquals(NoteStatus.FAILED, dao.get(a)!!.status)
        assertEquals("model was not found", dao.get(a)!!.lastError)
        assertEquals(NoteStatus.SENT, dao.get(b)!!.status)
        assertEquals(1, outboxFiles().size) // the failed note keeps its clip for a retry
        transport.apiError = { null }
        ob.retryNow()
        assertEquals(NoteStatus.SENT, dao.get(a)!!.status)
    }

    @Test fun automaticDrainsStopRetryingAFailedNoteButRetryStillTries() = run {
        transport.apiError = { "model was not found" }
        val ob = outbox()
        val a = ob.enqueue(draft("A."), AnkiPrefs(), "Deck", false)
        repeat(MAX_AUTO_ATTEMPTS + 2) { ob.trySend().join() }
        assertEquals(MAX_AUTO_ATTEMPTS, dao.get(a)!!.attempts)
        assertEquals(NoteStatus.FAILED, dao.get(a)!!.status)
        transport.apiError = { null }
        ob.trySend().join()
        assertEquals(NoteStatus.FAILED, dao.get(a)!!.status) // left alone until the user taps Retry
        ob.retryNow()
        assertEquals(NoteStatus.SENT, dao.get(a)!!.status)
    }

    @Test fun concurrentTriggersSendOnce() = run {
        val gate = CompletableDeferred<Unit>()
        transport.gate = gate
        val ob = outbox()
        val a = dao.insert(row("A."))
        val b = dao.insert(row("B."))
        val jobs = List(3) { ob.trySend() }
        waitUntil { transport.entered.get() >= 1 }
        val more = List(3) { ob.trySend() } // while the first drain is suspended inside addNote
        kotlinx.coroutines.delay(100)
        assertEquals(1, transport.entered.get()) // the single in-flight request; nobody else got in
        gate.complete(Unit)
        (jobs + more).forEach { it.join() }
        assertEquals(2, transport.addBodies.size)
        assertEquals(setOf("A.", "B."), transport.addBodies.map {
            Json.parseToJsonElement(it).jsonObject["params"]!!.jsonObject["note"]!!.jsonObject["fields"]!!.jsonObject["Sentence"]!!.jsonPrimitive.content
        }.toSet())
        assertEquals(NoteStatus.SENT, dao.get(a)!!.status)
        assertEquals(NoteStatus.SENT, dao.get(b)!!.status)
    }

    @Test fun disabledStoresLocalOnly() = run {
        enabled = false
        val ob = outbox()
        val id = ob.enqueue(draft(), AnkiPrefs(), "Deck", false)
        ob.retryNow()
        val n = dao.get(id)!!
        assertEquals(NoteStatus.LOCAL_ONLY, n.status)
        assertEquals(0, transport.requests.get())
        assertEquals(0, outboxFiles().size) // no media is kept for a note that is never sent
        assertNull(n.audioPath)
        assertNull(n.imagePath)
    }

    @Test fun drainAsksTheSuspendingEnabledSourceBeforeSending() = run {
        val id = dao.insert(row("A."))
        var asked = 0
        val ob = Outbox(dao, AnkiConnect(transport) { "http://x" }, File(dir, "outbox"), { ++now }, scope, { asked++; kotlinx.coroutines.delay(20); false })
        ob.retryNow()
        assertTrue(asked > 0)
        assertEquals(0, transport.requests.get())
        assertEquals(NoteStatus.PENDING, dao.get(id)!!.status)
    }

    @Test fun survivesRestart() = run {
        val id = dao.insert(row("A.").copy(status = NoteStatus.SENDING))
        val ob = outbox() // a new process: nothing is in flight, the row was left SENDING
        ob.retryNow()
        assertEquals(NoteStatus.SENT, dao.get(id)!!.status)
        assertEquals(1, transport.addBodies.size)
    }

    @Test fun enqueueIsPersistedBeforeAnyNetworkAttempt() = run {
        val gate = CompletableDeferred<Unit>()
        transport.gate = gate
        val ob = outbox()
        val id = ob.enqueue(draft(), AnkiPrefs(), "Deck", false)
        waitUntil { transport.entered.get() >= 1 }
        val n = dao.get(id)!!
        assertEquals(NoteStatus.SENDING, n.status)
        assertTrue(File(n.audioPath!!).isFile)
        assertEquals("""["Sentence"]""", n.audioFieldsJson)
        gate.complete(Unit)
        ob.retryNow()
        assertEquals(NoteStatus.SENT, dao.get(id)!!.status)
    }

    @Test fun lostReplyDoesNotCreateADuplicate() = run {
        transport.loseNextReply = true // Anki records the note, the reply times out
        val ob = outbox()
        val id = dao.insert(row("A."))
        ob.retryNow()
        assertEquals(NoteStatus.PENDING, dao.get(id)!!.status)
        assertEquals(1, transport.addBodies.size)
        transport.canAdd = false // Anki already holds the note
        ob.retryNow()
        assertEquals(1, transport.addBodies.size)
        val n = dao.get(id)!!
        assertEquals(NoteStatus.FAILED, n.status)
        assertEquals("May already be in Anki — an earlier send got no reply. Check Anki before retrying.", n.lastError)
    }

    @Test fun resendAfterLostReplyGoesThroughWhenAnkiHasNoCopy() = run {
        val id = dao.insert(row("A.").copy(attempts = 1))
        val ob = outbox()
        ob.retryNow()
        assertEquals(NoteStatus.SENT, dao.get(id)!!.status)
        assertEquals(1, transport.addBodies.size)
    }

    @Test fun missingClipFailsTheNoteInsteadOfSendingWithoutAudio() = run {
        transport.reachable = false
        val ob = outbox()
        val id = ob.enqueue(draft(), AnkiPrefs(), "Deck", false)
        ob.retryNow()
        File(dao.get(id)!!.audioPath!!).delete()
        transport.reachable = true
        ob.retryNow()
        val n = dao.get(id)!!
        assertEquals(NoteStatus.FAILED, n.status)
        assertTrue(n.lastError!!.startsWith("Audio clip missing: vsm_"))
        assertEquals(0, transport.addBodies.size)
    }

    @Test fun anUnexpectedErrorNeverLeavesTheRowSending() = run {
        val id = dao.insert(row("A.").copy(fieldsJson = "not json"))
        val ob = outbox()
        ob.retryNow()
        assertEquals(NoteStatus.FAILED, dao.get(id)!!.status)
    }

    @Test fun aSentNoteIsReportedOnce() = run {
        val sent = Collections.synchronizedList(mutableListOf<Pair<String?, String>>())
        val ob = Outbox(dao, AnkiConnect(transport) { "http://x" }, File(dir, "outbox"), { ++now }, scope, { enabled }, onSent = { p, n -> sent += p to n.fields.getValue("Sentence") })
        transport.reachable = false
        ob.enqueue(draft("A."), AnkiPrefs(), "Deck", false, "p1")
        ob.retryNow()
        assertTrue(sent.isEmpty())
        transport.reachable = true
        ob.retryNow(); ob.retryNow()
        assertEquals(listOf("p1" to "A."), sent.toList())
    }

    /** Anki answers, but stops over one note each time. */
    @Test fun aNoteThatStopsAnkiDoesNotBlockTheOthers() = run {
        val added = Collections.synchronizedList(mutableListOf<String>())
        val base = AnkiConnect(transport) { "http://x" }
        val anki = object : AnkiClient by base {
            override suspend fun version() = Result.success(2)
            override suspend fun pinned() = this
            override suspend fun addNote(note: NewNote): Result<Long> {
                if ("bad" in note.fields.getValue("Sentence")) return Result.failure(AnkiError.Unreachable(java.io.IOException("stopped")))
                added += note.fields.getValue("Sentence")
                return Result.success(1)
            }
        }
        val ob = Outbox(dao, anki, File(dir, "outbox"), { ++now }, scope, { enabled })
        val bad = ob.enqueue(draft("bad"), AnkiPrefs(), "Deck", false)
        val good = ob.enqueue(draft("good"), AnkiPrefs(), "Deck", false)
        repeat(6) { ob.retryNow() }
        assertEquals(NoteStatus.FAILED, dao.get(bad)!!.status)
        assertEquals("stopped", dao.get(bad)!!.lastError)
        assertEquals(NoteStatus.SENT, dao.get(good)!!.status)
        assertEquals(1, added.size)
    }

    @Test fun deliberateDuplicateIsStillSentAfterAnOfflineAttempt() = run {
        val id = dao.insert(row("A.").copy(allowDuplicate = true))
        transport.reachable = false
        val ob = outbox()
        ob.retryNow()
        assertEquals(NoteStatus.PENDING, dao.get(id)!!.status)
        transport.reachable = true
        transport.canAdd = false // would be reported as a duplicate, but the user asked for it
        ob.retryNow()
        assertEquals(NoteStatus.SENT, dao.get(id)!!.status)
        assertEquals(1, transport.addBodies.size)
    }

    @Test fun precheckApiErrorFailsThatRowAndTheDrainContinues() = run {
        val a = dao.insert(row("A.").copy(attempts = 1))
        val b = dao.insert(row("B."))
        transport.canAddError = "collection is not available"
        val ob = outbox()
        ob.retryNow()
        assertEquals(NoteStatus.FAILED, dao.get(a)!!.status)
        assertEquals("collection is not available", dao.get(a)!!.lastError)
        assertEquals(NoteStatus.SENT, dao.get(b)!!.status)
        assertEquals(1, transport.addBodies.size)
    }

    @Test fun deleteSameWordDeletesTheNotesOfThatWord() = run {
        val ob = outbox()
        assertEquals(0, ob.deleteSameWord("vocabsieve-notes", "Word", "laufen").getOrThrow())
        assertTrue(transport.deleted.isEmpty())
        transport.found = listOf(7L, 9L)
        assertEquals(2, ob.deleteSameWord("vocabsieve-notes", "Word", "laufen").getOrThrow())
        assertEquals(listOf("[7,9]"), transport.deleted)
        assertEquals("\"note:vocabsieve-notes\" \"Word:laufen\"", transport.queries.last())
        assertEquals(0, ob.deleteSameWord("vocabsieve-notes", "", "laufen").getOrThrow()) // no Word field: nothing to go by
    }

    @Test fun aNoteForAWordAnkiAlreadyHasIsADuplicate() = run {
        val ob = outbox()
        val note = NoteBuilder.build(draft(clip = false), AnkiPrefs(), "Deck", null, null, null, null)
        assertEquals(true, ob.checkDuplicate(note, "Word"))
        transport.found = listOf(7L)
        assertEquals(false, ob.checkDuplicate(note, "Word"))
        assertTrue(transport.queries.last().startsWith("\"note:"))
        assertTrue(transport.queries.last().contains("\"Word:"))
    }

    @Test fun sameWordQueryEscapesWildcardsAndQuotes() {
        assertEquals("\"note:My \\\"type\\\"\" \"Word:a\\*b\\_c\"", sameWordQuery("My \"type\"", "Word", "a*b_c"))
    }

    @Test fun checkDuplicateMapsCanAddNotes() = run {
        val ob = outbox()
        val note = NoteBuilder.build(draft(clip = false), AnkiPrefs(), "Deck", null, null, null, null)
        transport.canAdd = false
        assertEquals(false, ob.checkDuplicate(note))
        transport.reachable = false
        assertNull(ob.checkDuplicate(note))
    }

    private val pronAnki = AnkiPrefs(fields = app.vsmobile.settings.FieldMap(pronunciation = "Pron"))

    @Test fun pronunciationSurvivesARestartAndIsSentWithTheClip() = run {
        transport.reachable = false
        val pron = tmp("0123abcd.ogg", "pron-bytes")
        val first = outbox()
        val id = first.enqueue(draft().copy(pronunciationFile = pron), pronAnki, "Deck", false)
        first.retryNow()
        val stored = dao.get(id)!!
        assertTrue(File(stored.pronPath!!).isFile)
        assertEquals("vs-pron-0123abcd.ogg", stored.pronFilename)
        assertEquals("""["Pron"]""", stored.pronFieldsJson)
        transport.reachable = true
        outbox().retryNow() // a new process: only Room and the outbox folder are left
        assertEquals(NoteStatus.SENT, dao.get(id)!!.status)
        val sent = Json.parseToJsonElement(transport.addBodies.single()).jsonObject["params"]!!.jsonObject["note"]!!.jsonObject
        val audio = sent["audio"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("Sentence"), audio[0]["fields"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("vs-pron-0123abcd.ogg", audio[1]["filename"]!!.jsonPrimitive.content)
        assertEquals(java.util.Base64.getEncoder().encodeToString("pron-bytes".toByteArray()), audio[1]["data"]!!.jsonPrimitive.content)
        assertEquals(listOf("Pron"), audio[1]["fields"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertTrue(outboxFiles().isEmpty())
    }

    @Test fun pronunciationWithoutAMappedFieldIsNotKept() = run {
        transport.reachable = false
        val id = outbox().enqueue(draft().copy(pronunciationFile = tmp("p.ogg")), AnkiPrefs(), "Deck", false)
        assertNull(dao.get(id)!!.pronPath)
        assertEquals(1, outboxFiles().size) // only the clip
    }

    @Test fun aMissingPronunciationFileFailsTheNote() = run {
        transport.reachable = false
        val ob = outbox()
        val id = ob.enqueue(draft().copy(pronunciationFile = tmp("p.ogg")), pronAnki, "Deck", false)
        File(dao.get(id)!!.pronPath!!).delete()
        transport.reachable = true
        ob.retryNow()
        val n = dao.get(id)!!
        assertEquals(NoteStatus.FAILED, n.status)
        assertTrue(n.lastError!!, n.lastError!!.startsWith("Pronunciation missing"))
    }

    private fun row(sentence: String) = NoteEntity(
        createdAt = 1, bookId = "b", word = "w", sentence = sentence, deck = "Deck", model = "vocabsieve-notes",
        fieldsJson = """{"Sentence":"$sentence"}""", tagsJson = """["vocabsieve"]""",
        audioPath = null, audioFilename = null, audioFieldsJson = "[]", imagePath = null, imageFilename = null,
        imageFieldsJson = "[]", allowDuplicate = false, status = NoteStatus.PENDING, ankiNoteId = null, lastError = null,
        updatedAt = 1,
    )

    @Test fun missingDeckIsSentToTheGlobalDeck() = run {
        transport.decks = listOf("Global")
        val ob = outbox("Global")
        val id = ob.enqueue(draft(), AnkiPrefs(), "Book::Deck", false)
        ob.retryNow()
        assertEquals(NoteStatus.SENT, dao.get(id)!!.status)
        assertTrue(transport.addBodies.single().contains("\"deckName\":\"Global\""))
        assertEquals("Book::Deck", dao.get(id)!!.deck)
    }

    @Test fun existingDeckIsSentToItsOwnDeck() = run {
        val ob = outbox("Global")
        ob.enqueue(draft(), AnkiPrefs(), "Deck", false)
        ob.retryNow()
        assertTrue(transport.addBodies.single().contains("\"deckName\":\"Deck\""))
    }

    @Test fun deckNamesIsAskedOncePerDrain() = run {
        transport.decks = listOf("Global")
        val ob = outbox("Global")
        transport.reachable = false
        ob.enqueue(draft("Eins."), AnkiPrefs(), "Deck", false)
        ob.enqueue(draft("Zwei."), AnkiPrefs(), "Deck", false)
        ob.retryNow()
        transport.reachable = true
        transport.deckNamesCalls.set(0)
        ob.retryNow()
        assertEquals(1, transport.deckNamesCalls.get())
        assertEquals(2, transport.addBodies.size)
    }

    @Test fun enqueueStoresTheProfileId() = run {
        transport.reachable = false
        val ob = outbox()
        val withProfile = ob.enqueue(draft("Eins."), AnkiPrefs(), "Deck", false, profileId = "2")
        val without = ob.enqueue(draft("Zwei."), AnkiPrefs(), "Deck", false)
        assertEquals("2", dao.get(withProfile)!!.profileId)
        assertNull(dao.get(without)!!.profileId)
    }

    @Test fun aNoteQueuedInProfileAFallsBackToAsDeckAfterSwitchingToB() = run {
        val file = File(dir, "settings.preferences_pb")
        val ds = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(produceFile = { file })
        val store = app.vsmobile.settings.ProfileStore(ds)
        val anki = app.vsmobile.settings.AnkiSettings(ds)
        store.migrateIfNeeded()
        val a = store.create("A", "fr")
        val b = store.create("B", "es")
        store.switchTo(b.id); anki.setDeck("Deck B")
        store.switchTo(a.id); anki.setDeck("Deck A")
        transport.decks = listOf("Deck A", "Deck B")
        transport.reachable = false
        val ob = Outbox(dao, AnkiConnect(transport) { "http://x" }, File(dir, "outbox"), { ++now }, scope, { enabled }, anki::deckFor)
        val id = ob.enqueue(draft(), AnkiPrefs(), "Gone::Book deck", false, profileId = a.id)
        ob.retryNow()
        store.switchTo(b.id)
        transport.reachable = true
        ob.retryNow()
        assertEquals(NoteStatus.SENT, dao.get(id)!!.status)
        assertTrue(transport.addBodies.single().contains("\"deckName\":\"Deck A\""))
    }

    @Test fun aNoteWithoutAProfileFallsBackToTheActiveDeck() = run {
        transport.decks = listOf("Active")
        val seen = mutableListOf<String?>()
        val ob = Outbox(dao, AnkiConnect(transport) { "http://x" }, File(dir, "outbox"), { ++now }, scope, { enabled }, { pid -> seen += pid; "Active" })
        ob.enqueue(draft(), AnkiPrefs(), "Gone::Book deck", false)
        ob.retryNow()
        assertEquals(listOf<String?>(null), seen)
        assertTrue(transport.addBodies.single().contains("\"deckName\":\"Active\""))
    }
}
