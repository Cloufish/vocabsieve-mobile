package app.vsmobile.anki

/** What the app needs from Anki, however it is reached. Every call returns an [AnkiError] on failure, never throws it. */
interface AnkiClient {
    /** Checks that Anki answers; the number is the version of the interface behind this client. */
    suspend fun version(): Result<Int>
    suspend fun deckNames(): Result<List<String>>
    suspend fun modelNames(): Result<List<String>>
    suspend fun modelFieldNames(model: String): Result<List<String>>

    /** [query] uses Anki's browser search syntax. */
    suspend fun findNotes(query: String): Result<List<Long>>

    /** Notes that no longer exist are left out. */
    suspend fun notesInfo(ids: List<Long>): Result<List<NoteInfo>>

    /** False for a note whose first field is empty or already in Anki (unless it allows duplicates). */
    suspend fun canAddNotes(notes: List<NewNote>): Result<List<Boolean>>

    /** Stores the attachments, appends them to their fields and adds the note. Returns its id. */
    suspend fun addNote(note: NewNote): Result<Long>

    /** Deletes the notes and their cards (and review history). */
    suspend fun deleteNotes(ids: List<Long>): Result<Unit> = Result.failure(AnkiError.Api("Deleting notes isn't supported here"))

    /** Opens Anki's card browser with [query]. */
    suspend fun guiBrowse(query: String): Result<Unit>

    /** The client to use for work of several calls that must all reach the same Anki, also when the user switches meanwhile. */
    suspend fun pinned(): AnkiClient = this
}

/** Sends every call to the client that [current] picks at that moment, so a settings change takes effect at once. */
class SwitchingAnkiClient(private val current: suspend () -> AnkiClient) : AnkiClient {
    override suspend fun version() = current().version()
    override suspend fun deckNames() = current().deckNames()
    override suspend fun modelNames() = current().modelNames()
    override suspend fun modelFieldNames(model: String) = current().modelFieldNames(model)
    override suspend fun findNotes(query: String) = current().findNotes(query)
    override suspend fun notesInfo(ids: List<Long>) = current().notesInfo(ids)
    override suspend fun canAddNotes(notes: List<NewNote>) = current().canAddNotes(notes)
    override suspend fun addNote(note: NewNote) = current().addNote(note)
    override suspend fun deleteNotes(ids: List<Long>) = current().deleteNotes(ids)
    override suspend fun guiBrowse(query: String) = current().guiBrowse(query)
    override suspend fun pinned() = current()
}
