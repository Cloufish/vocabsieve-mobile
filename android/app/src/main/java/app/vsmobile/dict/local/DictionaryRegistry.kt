package app.vsmobile.dict.local

import app.vsmobile.data.DictDao
import app.vsmobile.data.DictionaryEntity
import app.vsmobile.dict.DictionarySource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** Built-in sources plus one [LocalDictionarySource] per complete imported dictionary. Built-ins win name clashes. */
class DictionaryRegistry(
    private val builtIns: List<DictionarySource>,
    private val dao: DictDao,
) {
    val installed: Flow<List<DictionaryEntity>> = dao.observeComplete()

    suspend fun sources(): Map<String, DictionarySource> {
        val out = LinkedHashMap<String, DictionarySource>()
        for (d in installed.first()) out[d.name] = LocalDictionarySource(d.name, d.id, dao)
        for (b in builtIns) out[b.name] = b
        return out
    }

    /** Ids of the complete imported dictionaries among [names], in order and once each; built-ins (and names they shadow) are skipped. */
    suspend fun localIds(names: List<String>): List<Long> {
        val byName = installed.first().associateBy { it.name }
        val builtInNames = builtIns.mapTo(HashSet()) { it.name }
        return names.distinct().filter { it !in builtInNames }.mapNotNull { byName[it]?.id }
    }
}

/** Names of the dictionaries for [lang]: those tagged with it plus untagged ones (imported before tagging existed). */
fun dictionaryNamesFor(all: List<DictionaryEntity>, lang: String?): List<String> =
    all.filter { it.lang == null || lang == null || it.lang == lang }.map { it.name }
