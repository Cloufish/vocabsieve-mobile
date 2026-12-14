package app.vsmobile.dict.local

import app.vsmobile.data.DictDao
import app.vsmobile.dict.Definition
import app.vsmobile.dict.DictionarySource
import app.vsmobile.dict.LookupLang
import app.vsmobile.dict.LookupResult
import kotlinx.coroutines.CancellationException
import java.util.Locale

/** One imported dictionary; all entries sharing the term's key are combined, in file order, into one definition. */
class LocalDictionarySource(
    override val name: String,
    private val dictId: Long,
    private val dao: DictDao,
) : DictionarySource {
    override val isLocal = true

    override suspend fun lookup(term: String, lang: LookupLang): LookupResult {
        val rows = try {
            dao.entries(dictId, term.trim().lowercase(Locale.ROOT))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return LookupResult.Unavailable(name, "Dictionary read failed")
        }
        if (rows.isEmpty()) return LookupResult.NotFound(name)
        // Each part is a block of its own: fromHtml drops <hr>, so the divs are what keep the parts apart.
        val html = if (rows.size == 1) rows.first().html else rows.joinToString("<hr>") { "<div>${it.html}</div>" }
        return LookupResult.Found(name, listOf(Definition(rows.first().headword, html)))
    }
}
