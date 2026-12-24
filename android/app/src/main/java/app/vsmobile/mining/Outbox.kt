package app.vsmobile.mining

import app.vsmobile.anki.AnkiClient
import app.vsmobile.anki.AnkiError
import app.vsmobile.anki.MediaAttachment
import app.vsmobile.anki.NewNote
import app.vsmobile.data.NoteDao
import app.vsmobile.data.NoteEntity
import app.vsmobile.data.NoteStatus
import app.vsmobile.settings.AnkiPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.UUID

private const val MAYBE_SENT = "May already be in Anki — an earlier send got no reply. Check Anki before retrying."
private const val MAX_STOPS = 5

/** Automatic drains (app start, foreground, Anki back) give a failed note this many tries in all; Retry always tries. */
internal const val MAX_AUTO_ATTEMPTS = 3
private const val RETRY_MS = 2_000L

/**
 * Persistent queue of mined notes. A note is written to Room (with its media copied under [files]) before any
 * network attempt, so it survives a crash or an unreachable Anki; [trySend] drains the queue, one drain at a time.
 */
class Outbox(
    private val dao: NoteDao,
    private val client: AnkiClient,
    private val files: File,
    private val clock: () -> Long,
    private val scope: CoroutineScope,
    private val ankiEnabled: suspend () -> Boolean,
    /**
     * The global deck of the note's profile (the active profile's for a null or deleted profile); a note whose own deck
     * Anki lacks is sent there. Null disables the fallback.
     */
    private val globalDeck: suspend (profileId: String?) -> String? = { null },
    /** Suspends until the startup profile migration is done; the first drain waits for it (see AppContainer.ready). */
    private val awaitReady: suspend () -> Unit = {},
    /** A note reached Anki: its profile, and the note with its fields. Must return at once. */
    private val onSent: (profileId: String?, note: NewNote) -> Unit = { _, _ -> },
) {
    private val drainLock = Mutex()
    private val queueLock = Any()
    private var queued: Job? = null
    private var recovered = false

    /**
     * Stores the note (PENDING, or LOCAL_ONLY when Anki is disabled) and triggers a send. Returns the row id.
     * [profileId] is the profile the note was mined in: its deck is the fallback when Anki lacks [deck].
     */
    suspend fun enqueue(draft: NoteDraft, anki: AnkiPrefs, deck: String, allowDuplicate: Boolean, profileId: String? = null): Long {
        val createdAt = clock()
        val sendable = ankiEnabled()
        // A note that is never sent (Anki off) keeps no media: the files would stay forever.
        val audioName = draft.clipFile?.takeIf { sendable }?.let { "vsm_$createdAt.mp3" }
        val imageName = draft.imageFile?.takeIf { sendable }?.let { "vsm_$createdAt.${it.extension.ifEmpty { "jpg" }}" }
        // Empty base64 describes the attachments (which fields they go to) without loading the files.
        val note = NoteBuilder.build(
            draft, anki, deck,
            audioFilename = audioName, imageFilename = imageName,
            audioBase64 = audioName?.let { "" }, imageBase64 = imageName?.let { "" },
            pronBase64 = if (sendable) "" else null,
        )
        val pronAttachment = note.audio.firstOrNull { it.filename.startsWith(PRON_FILE_PREFIX) }
        val clipAttachment = note.audio.firstOrNull { !it.filename.startsWith(PRON_FILE_PREFIX) }
        val (audioPath, imagePath, pronPath) = withContext(Dispatchers.IO) {
            files.mkdirs()
            val prefix = "$createdAt-${UUID.randomUUID().toString().take(8)}"
            val a = draft.clipFile?.takeIf { audioName != null }?.let { File(files, "$prefix-$audioName").also { dst -> it.copyTo(dst, overwrite = true) } }
            val i = draft.imageFile?.takeIf { imageName != null }?.let { File(files, "$prefix-$imageName").also { dst -> it.copyTo(dst, overwrite = true) } }
            val p = draft.pronunciationFile?.takeIf { pronAttachment != null }?.let { File(files, "$prefix-${pronAttachment!!.filename}").also { dst -> it.copyTo(dst, overwrite = true) } }
            Triple(a?.path, i?.path, p?.path)
        }
        val id = dao.insert(
            NoteEntity(
                createdAt = createdAt,
                bookId = draft.bookId,
                word = draft.word,
                sentence = draft.sentence,
                deck = deck,
                model = note.model,
                fieldsJson = JsonObject(note.fields.mapValues { JsonPrimitive(it.value) }).toString(),
                tagsJson = strings(note.tags),
                audioPath = audioPath,
                audioFilename = audioName,
                audioFieldsJson = strings(clipAttachment?.fields.orEmpty()),
                imagePath = imagePath,
                imageFilename = imageName,
                imageFieldsJson = strings(note.picture.firstOrNull()?.fields.orEmpty()),
                allowDuplicate = allowDuplicate,
                status = if (sendable) NoteStatus.PENDING else NoteStatus.LOCAL_ONLY,
                ankiNoteId = null,
                lastError = null,
                updatedAt = createdAt,
                profileId = profileId,
                pronPath = pronPath,
                pronFilename = pronPath?.let { pronAttachment?.filename },
                pronFieldsJson = strings(pronAttachment?.fields.orEmpty()),
            ),
        )
        trySend()
        return id
    }

    /** True when the note can be added, false for a duplicate, null when unknown (unreachable or error). */
    /**
     * True when [note] may be added, false when Anki already has it (by its first field, or a note of the same type
     * whose [wordField] holds the same word), null when Anki can't be asked.
     */
    /** Deletes the notes of [model] whose [wordField] holds [word] (as stored, HTML-escaped); returns how many. */
    suspend fun deleteSameWord(model: String, wordField: String, word: String): Result<Int> {
        if (wordField.isEmpty() || word.isBlank()) return Result.success(0)
        val ids = client.findNotes(sameWordQuery(model, wordField, word.trim())).getOrElse { return Result.failure(it) }
        if (ids.isEmpty()) return Result.success(0)
        return client.deleteNotes(ids).map { ids.size }
    }

    suspend fun checkDuplicate(note: NewNote, wordField: String = ""): Boolean? {
        val canAdd = client.canAddNotes(listOf(note)).getOrNull()?.firstOrNull() ?: return null
        if (!canAdd) return false
        val word = note.fields[wordField]?.trim().orEmpty()
        if (wordField.isEmpty() || word.isEmpty()) return true
        val ids = client.findNotes(sameWordQuery(note.model, wordField, word)).getOrNull() ?: return true
        return ids.isEmpty()
    }

    /**
     * Starts a drain. A drain already waiting for the lock covers this trigger, so a burst of triggers causes at
     * most one running plus one queued drain. The returned job completes when the covering drain is done.
     */
    fun trySend(): Job = synchronized(queueLock) {
        queued?.let { return it }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            drainLock.withLock {
                synchronized(queueLock) { queued = null }
                drain()
            }
        }
        queued = job
        job.start()
        job
    }

    /** Also retries failed notes that automatic drains gave up on. */
    suspend fun retryNow() {
        retryAll = true
        trySend().join()
    }

    @Volatile private var retryAll = false

    private suspend fun drain() {
        awaitReady()
        if (!recovered) {
            // A SENDING row can only be left over from a dead process; this runs before any claim of this one.
            dao.resetSending(clock())
            recovered = true
        }
        if (!ankiEnabled()) return
        // One Anki for the whole drain: the checks of a note must not ask another one than the add.
        val anki = client.pinned()
        val decks = DeckNames()
        val ids = if (retryAll) { retryAll = false; dao.pendingIds() } else dao.autoRetryIds(MAX_AUTO_ATTEMPTS)
        for (id in ids) {
            if (dao.claim(id, clock()) == 0) continue
            val keepGoing = try {
                send(id, anki, decks)
            } catch (e: CancellationException) {
                withContext(NonCancellable) { runCatching { dao.release(id, clock()) } }
                throw e
            } catch (e: Exception) {
                // Never leave a claimed row SENDING: record the problem (or at least give the row back).
                withContext(NonCancellable) {
                    runCatching { dao.markFailed(id, e.message ?: e.javaClass.simpleName, clock()) }
                        .onFailure { runCatching { dao.release(id, clock()) } }
                }
                true
            }
            if (!keepGoing) return
        }
    }

    /** Sends one claimed row. Returns false when the drain should stop (Anki unreachable). */
    private suspend fun send(id: Long, anki: AnkiClient, decks: DeckNames): Boolean {
        val row = dao.get(id) ?: return true
        var note = toNewNote(row)
        val global = globalDeck(row.profileId)
        if (global != null && global != row.deck) {
            val names = decks.get(anki)
            if (names.exceptionOrNull() is AnkiError.Unreachable) {
                dao.release(id, clock())
                return false
            }
            if (names.getOrNull()?.let { row.deck !in it } == true) note = note.copy(deck = global)
        }
        if (row.attempts > 1 && !row.allowDuplicate) {
            // An earlier send may have reached Anki without us seeing the reply (timeout, killed process).
            // A deliberate duplicate can't be told apart from its earlier copy, so it skips this check.
            val check = anki.canAddNotes(listOf(note))
            val err = check.exceptionOrNull()
            when {
                err is AnkiError.Unreachable -> {
                    dao.release(id, clock())
                    return false
                }
                err != null -> {
                    dao.markFailed(id, err.message ?: err.javaClass.simpleName, clock())
                    return true
                }
                check.getOrThrow().firstOrNull() == false -> {
                    dao.markFailed(id, MAYBE_SENT, clock())
                    return true
                }
            }
        }
        val result = anki.addNote(note)
        val err = result.exceptionOrNull()
        when {
            err == null -> {
                if (dao.markSent(id, result.getOrThrow(), clock()) == 1) {
                    row.audioPath?.let { File(it).delete() }
                    row.imagePath?.let { File(it).delete() }
                    row.pronPath?.let { File(it).delete() }
                }
                onSent(row.profileId, note)
            }
            err is AnkiError.Unreachable -> {
                // Anki answers again at once: it stopped over this note. Nothing else would trigger the next try, and a
                // note that stops Anki every time must not block the ones behind it.
                if (anki.version().isSuccess) {
                    if (row.attempts >= MAX_STOPS) {
                        dao.markFailed(id, err.message ?: err.javaClass.simpleName, clock())
                        return true
                    }
                    if (!row.allowDuplicate) scope.launch { delay(RETRY_MS); trySend() }
                }
                dao.release(id, clock())
                return false
            }
            else -> dao.markFailed(id, err.message ?: err.javaClass.simpleName, clock())
        }
        return true
    }

    private suspend fun toNewNote(n: NoteEntity): NewNote = withContext(Dispatchers.IO) {
        fun media(path: String?, name: String?, fieldsJson: String, kind: String): List<MediaAttachment> {
            if (path == null) return emptyList()
            val file = File(path)
            if (!file.isFile) throw IOException("$kind missing: ${name ?: file.name}")
            val fields = parseStrings(fieldsJson)
            if (name == null || fields.isEmpty()) return emptyList()
            return listOf(MediaAttachment(name, Base64.getEncoder().encodeToString(file.readBytes()), fields))
        }
        NewNote(
            deck = n.deck,
            model = n.model,
            fields = Json.parseToJsonElement(n.fieldsJson).jsonObject.mapValues { it.value.jsonPrimitive.content },
            tags = parseStrings(n.tagsJson),
            audio = media(n.audioPath, n.audioFilename, n.audioFieldsJson, "Audio clip") +
                media(n.pronPath, n.pronFilename, n.pronFieldsJson, "Pronunciation"),
            picture = media(n.imagePath, n.imageFilename, n.imageFieldsJson, "Image"),
            allowDuplicate = n.allowDuplicate,
        )
    }

    private fun strings(list: List<String>): String = JsonArray(list.map(::JsonPrimitive)).toString()
    private fun parseStrings(json: String): List<String> =
        Json.parseToJsonElement(json).jsonArray.map { it.jsonPrimitive.content }
}

/** Anki's deck list, asked for at most once per drain (on the first row that needs it). */
private class DeckNames {
    private var result: Result<List<String>>? = null
    suspend fun get(client: AnkiClient): Result<List<String>> = result ?: client.deckNames().also {
        // An unreachable answer ends the drain, so only successes and other failures are worth keeping.
        result = it
    }
}

/** An Anki search for notes of [model] whose [field] is exactly [word] (case aside; wildcards escaped). */
internal fun sameWordQuery(model: String, field: String, word: String): String {
    fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("*", "\\*").replace("_", "\\_")
    return "\"note:${esc(model)}\" \"${esc(field)}:${esc(word)}\""
}
