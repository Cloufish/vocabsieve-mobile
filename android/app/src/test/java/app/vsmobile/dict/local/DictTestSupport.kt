package app.vsmobile.dict.local

import java.io.ByteArrayInputStream

/** Parser that emits [entries], then throws [failAfter] (if set) once [failAt] entries were emitted. */
class FakeParser(
    private val entries: List<DictEntry>,
    private val failAt: Int = -1,
    private val suggested: String? = null,
) : DictionaryParser {
    override val format = "fake"
    override suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo {
        entries.forEachIndexed { i, e ->
            if (i == failAt) throw ImportException("boom at $i")
            emit(e)
        }
        return ParsedInfo(suggested)
    }
}

val noFiles: ImportFiles = mapOf("a.txt" to { ByteArrayInputStream(ByteArray(0)) })

/** Blocks inside parse until [gate] opens; records that it [started]. Emits one entry, then returns [notes]. */
class GatedParser(
    val tag: String,
    private val order: MutableList<String>? = null,
    private val notes: List<String> = emptyList(),
    val gate: kotlinx.coroutines.CompletableDeferred<Unit> = kotlinx.coroutines.CompletableDeferred(),
) : DictionaryParser {
    override val format = "gated"
    val started = kotlinx.coroutines.CompletableDeferred<Unit>()
    override suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo {
        synchronized(this) { order?.add(tag) }
        started.complete(Unit)
        gate.await()
        emit(DictEntry("word", "<p>x</p>"))
        return ParsedInfo(null, notes)
    }
}
