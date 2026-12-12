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
