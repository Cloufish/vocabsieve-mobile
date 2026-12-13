package app.vsmobile.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** Outbox state of a mined note. LOCAL_ONLY means sending to Anki was disabled when the note was added. */
enum class NoteStatus { PENDING, SENDING, SENT, FAILED, LOCAL_ONLY }

/** A mined note. The `*Json` columns hold JSON: a map for fields, string lists for the rest. */
@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    val bookId: String?,
    val word: String,
    val sentence: String,
    val deck: String,
    val model: String,
    val fieldsJson: String,
    val tagsJson: String,
    val audioPath: String?,
    val audioFilename: String?,
    val audioFieldsJson: String,
    val imagePath: String?,
    val imageFilename: String?,
    val imageFieldsJson: String,
    val allowDuplicate: Boolean,
    val status: NoteStatus,
    val ankiNoteId: Long?,
    val lastError: String?,
    val attempts: Int = 0,
    val updatedAt: Long,
    /** The profile the note was mined in; its deck is the send-time fallback. Null for notes from before profiles. */
    val profileId: String? = null,
    /** The chosen pronunciation recording, kept like the clip until the note is sent. */
    val pronPath: String? = null,
    val pronFilename: String? = null,
    @ColumnInfo(defaultValue = "'[]'") val pronFieldsJson: String = "[]",
)

/** Per-book settings; a null [deckOverride] means the global deck applies. */
@Entity(tableName = "book_prefs")
data class BookPrefs(
    @PrimaryKey val bookId: String,
    val deckOverride: String?,
)
