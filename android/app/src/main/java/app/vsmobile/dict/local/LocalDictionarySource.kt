package app.vsmobile.dict.local

import app.vsmobile.data.DictDao
import app.vsmobile.dict.Definition
import app.vsmobile.dict.DictionarySource
import app.vsmobile.dict.LookupResult
import java.util.Locale

/** One imported dictionary; all entries sharing the term's key are combined, in file order, into one definition. */
class LocalDictionarySource(
    override val name: String,
    private val dictId: Long,
    private val dao: DictDao,
) : DictionarySource {
    override suspend fun lookup(term: String): LookupResult {
        val rows = dao.entries(dictId, term.trim().lowercase(Locale.ROOT))
        if (rows.isEmpty()) return LookupResult.NotFound(name)
        return LookupResult.Found(name, listOf(Definition(rows.first().headword, rows.joinToString("<hr>") { it.html })))
    }
}
