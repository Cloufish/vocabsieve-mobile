package app.vsmobile.anki

import android.content.ContentProviderClient
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.RemoteException
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.text.HtmlCompat
import com.ichi2.anki.FlashCardsContract.AnkiMedia
import com.ichi2.anki.FlashCardsContract.Card
import com.ichi2.anki.FlashCardsContract.Deck
import com.ichi2.anki.FlashCardsContract.Model
import com.ichi2.anki.FlashCardsContract.Note
import com.ichi2.anki.api.AddContentApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

const val ANKIDROID_PACKAGE = "com.ichi2.anki"
const val ANKIDROID_PERMISSION = AddContentApi.READ_WRITE_PERMISSION

/** Serves the files AnkiDroid copies into its media folder; readable only with the grant [AnkiDroidClient] gives. */
class AnkiMediaProvider : FileProvider()

/**
 * Anki through AnkiDroid's own content provider: no other app and no running service needed, Android starts AnkiDroid
 * when it is asked something. Needs [ANKIDROID_PERMISSION].
 */
class AnkiDroidClient(
    private val context: Context,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val isInstalled: () -> Boolean = { AddContentApi.getAnkiDroidPackageName(context) != null },
    private val hasPermission: () -> Boolean = {
        ContextCompat.checkSelfPermission(context, ANKIDROID_PERMISSION) == PackageManager.PERMISSION_GRANTED
    },
    private val shareable: (File) -> Uri = { FileProvider.getUriForFile(context, context.packageName + ".ankimedia", it) },
) : AnkiClient {

    private class NoteType(val id: Long, val name: String, val fields: List<String>)

    override suspend fun version(): Result<Int> = call { provider ->
        probe(provider)
        AddContentApi(context).apiHostSpecVersion
    }

    override suspend fun deckNames(): Result<List<String>> = call { p -> decks(p).keys.toList() }

    override suspend fun modelNames(): Result<List<String>> = call { p -> noteTypes(p).map { it.name } }

    override suspend fun modelFieldNames(model: String): Result<List<String>> = call { p -> noteType(p, model).fields }

    override suspend fun findNotes(query: String): Result<List<Long>> = call { p ->
        search(p, query) ?: run {
            // Null is AnkiDroid's answer both when nothing matches and when it failed: find out which it was, so that a
            // failure never passes for "no such notes".
            probe(p)
            val anyNote = p.query(Note.CONTENT_URI_V2, arrayOf(Note._ID), "id = (select max(id) from notes)", null, null)
                .rows { it.getLong(0) }.firstOrNull()
            if (query.isNotBlank() && anyNote != null && search(p, "($query) or nid:$anyNote") == null) {
                throw AnkiError.Api("AnkiDroid doesn't understand this search: $query")
            }
            emptyList()
        }
    }

    override suspend fun notesInfo(ids: List<Long>): Result<List<NoteInfo>> = call { p ->
        if (ids.isEmpty()) return@call emptyList()
        val types = noteTypes(p).associateBy { it.id }
        ids.chunked(ID_CHUNK).flatMap { chunk ->
            p.query(Note.CONTENT_URI_V2, arrayOf(Note._ID, Note.MID, Note.FLDS), "id in (${chunk.joinToString(",")})", null, null).rows { c ->
                val type = types[c.getLong(1)]
                val values = c.getString(2).split(FIELD_SEPARATOR)
                NoteInfo(c.getLong(0), type?.fields.orEmpty().zip(values).toMap(), type?.name ?: "")
            }
        }
    }

    override suspend fun canAddNotes(notes: List<NewNote>): Result<List<Boolean>> = call { p ->
        val types = noteTypes(p).associateBy { it.name }
        notes.map { note ->
            val type = types[note.model] ?: return@map false
            val key = note.fields[type.fields.first()].orEmpty()
            when {
                key.isBlank() -> false
                note.allowDuplicate -> true
                // The same rule as Anki itself: same note type, same checksum of the first field.
                else -> p.query(
                    Note.CONTENT_URI_V2, arrayOf(Note._ID), "mid = ${type.id} and csum = ${fieldChecksum(key)}", null, null,
                ).rows { }.isEmpty()
            }
        }
    }

    override suspend fun addNote(note: NewNote): Result<Long> = call { p ->
        // Check everything that can be checked first: the media and the note can't be rolled back.
        val type = noteType(p, note.model)
        val deckId = decks(p)[note.deck] ?: throw AnkiError.Api("deck was not found: ${note.deck}")
        val fields = note.fields.toMutableMap()
        note.audio.forEach { m -> append(fields, m, "[sound:${storeMedia(p, m)}]") }
        note.picture.forEach { m -> append(fields, m, "<img src=\"${storeMedia(p, m)}\">") }
        val values = ContentValues().apply {
            put(Note.MID, type.id)
            put(Note.FLDS, type.fields.joinToString(FIELD_SEPARATOR) { fields[it].orEmpty().replace(FIELD_SEPARATOR, "") })
            put(Note.TAGS, note.tags.joinToString(" ") { it.trim().replace(' ', '_') })
        }
        val uri = p.insert(Note.CONTENT_URI, values) ?: throw AnkiError.Api("AnkiDroid didn't add the note")
        val id = uri.lastPathSegment?.toLongOrNull() ?: throw AnkiError.Protocol(uri.toString())
        moveCards(p, uri, deckId, note.deck)
        id
    }

    override suspend fun guiBrowse(query: String): Result<Unit> = withContext(dispatcher) {
        if (!isInstalled()) return@withContext Result.failure(problem(AnkiProblem.NOT_INSTALLED))
        val uri = Uri.Builder().scheme("anki").authority("x-callback-url").appendPath("browser").appendQueryParameter("search", query).build()
        // CLEAR_TOP: an open browser shows the new search instead of a second browser on top of it.
        val intent = Intent(Intent.ACTION_VIEW, uri).setPackage(ANKIDROID_PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        try {
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(AnkiError.Api(e.message ?: e.javaClass.simpleName))
        }
    }

    /** No note has id 0: the cheapest query that proves both the access and an open collection. */
    private fun probe(p: ContentProviderClient) {
        p.query(Uri.withAppendedPath(Note.CONTENT_URI, "0"), arrayOf(Note._ID), null, null, null).rows { }
    }

    private fun search(p: ContentProviderClient, query: String): List<Long>? =
        p.query(Note.CONTENT_URI, arrayOf(Note._ID), query, null, null)?.rows { it.getLong(0) }

    private fun append(fields: MutableMap<String, String>, media: MediaAttachment, markup: String) {
        for (f in media.fields) fields[f] = fields[f].orEmpty() + markup
    }

    /** AnkiDroid puts a new note's cards into the note type's default deck; they are moved from there. */
    private fun moveCards(p: ContentProviderClient, note: Uri, deckId: Long, deck: String) {
        val cards = Uri.withAppendedPath(note, "cards")
        try {
            for (ord in p.query(cards, arrayOf(Card.CARD_ORD), null, null, null).rows { it.getString(0) }) {
                p.update(Uri.withAppendedPath(cards, ord), ContentValues().apply { put(Card.DECK_ID, deckId) }, null, null)
            }
        } catch (e: Exception) {
            // Not Unreachable: the note is in Anki, so sending it again would add a second one.
            throw AnkiError.Api("The note was added, but not to the deck \"$deck\": ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** Returns the name AnkiDroid gave the file, which can differ from the one asked for. */
    private fun storeMedia(p: ContentProviderClient, media: MediaAttachment): String {
        val dir = File(context.cacheDir, "$MEDIA_DIR/${UUID.randomUUID()}")
        val file = File(dir, media.filename.replace('/', '_'))
        try {
            dir.mkdirs()
            file.writeBytes(Base64.getDecoder().decode(media.base64))
            val uri = shareable(file)
            context.grantUriPermission(ANKIDROID_PACKAGE, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val stored = try {
                p.insert(AnkiMedia.CONTENT_URI, ContentValues().apply {
                    put(AnkiMedia.FILE_URI, uri.toString())
                    // AnkiDroid adds the extension itself, from the type of the file.
                    put(AnkiMedia.PREFERRED_NAME, file.nameWithoutExtension.replace(' ', '_'))
                })
            } finally {
                context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            return stored?.path?.trimStart('/')?.takeIf { it.isNotEmpty() }
                ?: throw AnkiError.Api("AnkiDroid couldn't store ${media.filename}")
        } catch (e: IOException) {
            throw AnkiError.Api("Couldn't hand ${media.filename} to AnkiDroid: ${e.message}")
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun decks(p: ContentProviderClient): Map<String, Long> =
        p.query(Deck.CONTENT_ALL_URI, arrayOf(Deck.DECK_NAME, Deck.DECK_ID), null, null, null)
            .rows { it.getString(0) to it.getLong(1) }.toMap()

    private fun noteTypes(p: ContentProviderClient): List<NoteType> =
        p.query(Model.CONTENT_URI, arrayOf(Model._ID, Model.NAME, Model.FIELD_NAMES), null, null, null)
            .rows { NoteType(it.getLong(0), it.getString(1), it.getString(2).split(FIELD_SEPARATOR)) }

    private fun noteType(p: ContentProviderClient, name: String): NoteType =
        noteTypes(p).firstOrNull { it.name == name } ?: throw AnkiError.Api("model was not found: $name")

    /**
     * Reads and closes the cursor. Null means that AnkiDroid failed with an error Android can't pass on to another app,
     * most often because it can't open its collection.
     */
    private fun <T> Cursor?.rows(read: (Cursor) -> T): List<T> =
        this?.use { c -> buildList(c.count) { while (c.moveToNext()) add(read(c)) } } ?: throw problem(AnkiProblem.NOT_SET_UP)

    /** Runs [block] off the main thread with AnkiDroid's provider and turns what it throws into an [AnkiError]. */
    private suspend fun <T> call(block: (ContentProviderClient) -> T): Result<T> = withContext(dispatcher) {
        if (!isInstalled()) return@withContext Result.failure(problem(AnkiProblem.NOT_INSTALLED))
        if (!hasPermission()) return@withContext Result.failure(problem(AnkiProblem.NO_ACCESS))
        try {
            // The unstable client reports an AnkiDroid that dies mid-call as an exception. The plain resolver would
            // return null, the same as "no notes found", and could take this app down with it.
            val provider = context.contentResolver.acquireUnstableContentProviderClient(Note.CONTENT_URI)
                ?: return@withContext Result.failure(AnkiError.Unreachable(IOException("AnkiDroid doesn't answer")))
            provider.use { Result.success(block(it)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AnkiError) {
            Result.failure(e)
        } catch (e: RemoteException) {
            Result.failure(AnkiError.Unreachable(IOException("AnkiDroid stopped while answering", e)))
        } catch (e: SecurityException) {
            Result.failure(problem(AnkiProblem.NO_ACCESS, e))
        } catch (e: IllegalStateException) {
            // "AnkiDroid storage is not configured"
            Result.failure(if ("storage" in e.message.orEmpty()) problem(AnkiProblem.NOT_SET_UP, e) else AnkiError.Api(e.message ?: e.toString()))
        } catch (e: Exception) {
            Result.failure(AnkiError.Api(e.message ?: e.javaClass.simpleName))
        }
    }

    private fun problem(p: AnkiProblem, cause: Throwable? = null) = AnkiError.Unreachable(
        IOException(
            when (p) {
                AnkiProblem.NOT_INSTALLED -> "AnkiDroid isn't installed"
                AnkiProblem.NO_ACCESS -> "VocabSieve has no access to AnkiDroid yet"
                AnkiProblem.NOT_SET_UP -> "AnkiDroid can't open its collection. Open AnkiDroid once, then try again"
            },
            cause,
        ),
        p,
    )

    private companion object {
        const val FIELD_SEPARATOR = "\u001f"
        const val ID_CHUNK = 500
        const val MEDIA_DIR = "anki-media"
    }
}

private val IMG = Regex("""<img src=["']?([^"'>]+)["']? ?/?>""")
private val STYLE_OR_SCRIPT = Regex("""(?s)<(style|script).*?>.*?</\1>""")
private val TAG = Regex("""<.*?>""")
private val ENTITY = Regex("""&#?\w+;""")

/** Anki's checksum of a note's first field: the start of the SHA-1 of its text without HTML. */
internal fun fieldChecksum(field: String): Long {
    val text = field.replace(IMG, " $1 ").replace(STYLE_OR_SCRIPT, "").replace(TAG, "").replace("&nbsp;", " ")
        .replace(ENTITY) { HtmlCompat.fromHtml(it.value, HtmlCompat.FROM_HTML_MODE_LEGACY).toString() }
    val digest = MessageDigest.getInstance("SHA-1").digest(text.toByteArray())
    return digest.take(4).fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xff) }
}
