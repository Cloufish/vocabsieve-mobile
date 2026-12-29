package app.vsmobile.dict.local

import app.vsmobile.data.AppDatabase
import app.vsmobile.data.DictDao
import app.vsmobile.data.DictEntryEntity
import app.vsmobile.data.DictionaryEntity
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import app.vsmobile.lang.dictionaryKey
import java.util.UUID

data class DictEntry(
    val headword: String,
    val html: String,
    /** Another spelling the entry is found under: a Japanese word's reading in kana. */
    val reading: String? = null,
)

/** Lowercased file name to an opener; each call opens a fresh stream the caller closes. */
typealias ImportFiles = Map<String, () -> InputStream>

/** [notes]: user-facing remarks about the import, e.g. files that were accepted but not imported. */
data class ParsedInfo(val suggestedName: String?, val notes: List<String> = emptyList())

class ImportException(message: String) : Exception(message)

interface DictionaryParser {
    val format: String
    suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo

    /**
     * Runs after every emitted entry is inserted under [dictId], inside the import (a failure here rolls it back).
     * Returns how many entries it inserted itself. Default: nothing.
     */
    suspend fun afterInsert(dictId: Long, dao: DictDao): Int = 0
}

sealed class ImportResult {
    data class Success(val name: String, val entryCount: Int, val notes: List<String> = emptyList()) : ImportResult()
    data class Failed(val message: String) : ImportResult()
}

internal const val IMPORT_BATCH = 500

class DictionaryImporter(
    private val db: AppDatabase,
    private val dao: DictDao,
    private val now: () -> Long = System::currentTimeMillis,
    /** Test seam: runs right after the final transaction commits, where a cancellation may land. */
    private val afterCommit: suspend () -> Unit = {},
    val compactor: DbCompactor = DbCompactor(db),
) {
    private val mutex = Mutex()

    suspend fun import(
        name: String,
        parser: DictionaryParser,
        files: ImportFiles,
        replace: Boolean,
        /** The language of the profile it is imported for. */
        lang: String? = null,
        progress: (Int) -> Unit,
    ): ImportResult = mutex.withLock {
        if (!replace && dao.getByName(name) != null) {
            return ImportResult.Failed("A dictionary named \"$name\" already exists")
        }
        // name has a UNIQUE index, so a replace import is staged under a temporary name until the final swap.
        val tempName = "$name\u0000importing-${UUID.randomUUID()}"
        val id = dao.insertDictionary(DictionaryEntity(name = tempName, format = parser.format, entryCount = 0, importedAt = now(), complete = false, lang = lang))
        var committed = false
        try {
            var total = 0
            val batch = ArrayList<DictEntryEntity>(IMPORT_BATCH)
            suspend fun flush() {
                if (batch.isEmpty()) return
                val rows = batch.toList()
                batch.clear()
                db.withTransaction { dao.insertEntries(rows) }
                total += rows.size
                progress(total)
            }
            val info = parser.parse(files) { e ->
                val key = dictionaryKey(e.headword)
                if (key.isEmpty() || e.html.isBlank()) return@parse
                // A row must fit a CursorWindow (2 MiB) when read back.
                val html = if (e.html.length > MAX_ENTRY_HTML) e.html.substring(0, MAX_ENTRY_HTML) + "…" else e.html
                for (k in listOfNotNull(key, e.reading?.let(::dictionaryKey)).distinct()) {
                    batch += DictEntryEntity(dictId = id, key = k, headword = e.headword.trim(), html = html)
                }
                if (batch.size >= IMPORT_BATCH) flush()
            }
            flush()
            total += parser.afterInsert(id, dao)
            if (total == 0) throw ImportException("No entries found — check the file format")
            var replacedOld = false
            db.withTransaction {
                if (replace) dao.getByName(name)?.let { dao.deleteDictionary(it.id); replacedOld = true }
                dao.markComplete(id, name, total)
            }
            committed = true
            if (replacedOld) compactor.vacuum()
            afterCommit()
            ImportResult.Success(name, total, info.notes)
        } catch (e: CancellationException) {
            if (!committed) withContext(NonCancellable) { dao.deleteDictionary(id) }
            throw e
        } catch (t: Throwable) {
            if (!committed) withContext(NonCancellable) { dao.deleteDictionary(id) }
            when {
                t is OutOfMemoryError -> ImportResult.Failed("Not enough memory to import this dictionary")
                t is Exception -> ImportResult.Failed((t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName).take(300))
                else -> throw t
            }
        }
    }

    private companion object {
        const val MAX_ENTRY_HTML = 1 shl 20
    }
}
