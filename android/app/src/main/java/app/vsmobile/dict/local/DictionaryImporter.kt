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
import java.util.Locale
import java.util.UUID

data class DictEntry(val headword: String, val html: String)

/** Lowercased file name to an opener; each call opens a fresh stream the caller closes. */
typealias ImportFiles = Map<String, () -> InputStream>

data class ParsedInfo(val suggestedName: String?)

class ImportException(message: String) : Exception(message)

interface DictionaryParser {
    val format: String
    suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo
}

sealed class ImportResult {
    data class Success(val name: String, val entryCount: Int) : ImportResult()
    data class Failed(val message: String) : ImportResult()
}

internal const val IMPORT_BATCH = 500

class DictionaryImporter(
    private val db: AppDatabase,
    private val dao: DictDao,
    private val now: () -> Long = System::currentTimeMillis,
    /** Test seam: runs right after the final transaction commits, where a cancellation may land. */
    private val afterCommit: suspend () -> Unit = {},
) {
    private val mutex = Mutex()

    suspend fun import(
        name: String,
        parser: DictionaryParser,
        files: ImportFiles,
        replace: Boolean,
        progress: (Int) -> Unit,
    ): ImportResult = mutex.withLock {
        if (!replace && dao.getByName(name) != null) {
            return ImportResult.Failed("A dictionary named \"$name\" already exists")
        }
        // name has a UNIQUE index, so a replace import is staged under a temporary name until the final swap.
        val tempName = "$name\u0000importing-${UUID.randomUUID()}"
        val id = dao.insertDictionary(DictionaryEntity(name = tempName, format = parser.format, entryCount = 0, importedAt = now(), complete = false))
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
            parser.parse(files) { e ->
                val key = e.headword.trim().lowercase(Locale.ROOT)
                if (key.isEmpty()) return@parse
                batch += DictEntryEntity(dictId = id, key = key, headword = e.headword.trim(), html = e.html)
                if (batch.size >= IMPORT_BATCH) flush()
            }
            flush()
            db.withTransaction {
                if (replace) dao.getByName(name)?.let { dao.deleteDictionary(it.id) }
                dao.markComplete(id, name, total)
            }
            committed = true
            afterCommit()
            ImportResult.Success(name, total)
        } catch (e: CancellationException) {
            if (!committed) withContext(NonCancellable) { dao.deleteDictionary(id) }
            throw e
        } catch (e: Exception) {
            if (!committed) withContext(NonCancellable) { dao.deleteDictionary(id) }
            ImportResult.Failed((e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName).take(300))
        }
    }
}
