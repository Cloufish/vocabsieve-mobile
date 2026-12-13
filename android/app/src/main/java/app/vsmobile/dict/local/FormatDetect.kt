package app.vsmobile.dict.local

/**
 * One dictionary found among picked files. [files] are the picked names that belong to it (original casing);
 * [newParser] builds a fresh parser per import because [MdxParser] keeps state between parse and afterInsert.
 */
class ImportPlan(
    val format: String,
    val newParser: () -> DictionaryParser,
    val files: List<String>,
    val suggestedName: String,
)

class Detection(val plans: List<ImportPlan>, val skipped: List<String>)

object FormatDetect {
    private val compoundExtensions = listOf(".dict.dz", ".idx.gz", ".syn.dz", ".syn.gz", ".dsl.dz")
    private val starDictExtensions = setOf(".ifo", ".idx", ".idx.gz", ".dict", ".dict.dz", ".syn", ".syn.dz", ".syn.gz")

    private class Item(val name: String, val base: String, val ext: String) {
        val key get() = base.lowercase()
    }

    private fun split(name: String): Item {
        val lower = name.lowercase()
        compoundExtensions.firstOrNull { lower.endsWith(it) }?.let { return Item(name, name.dropLast(it.length), it) }
        val dot = name.lastIndexOf('.')
        return if (dot <= 0) Item(name, name, "") else Item(name, name.substring(0, dot), lower.substring(dot))
    }

    fun detect(fileNames: List<String>): Detection {
        val items = fileNames.map(::split)
        val used = HashSet<String>()
        val plans = ArrayList<ImportPlan>()
        for (item in items) {
            if (item.name in used) continue
            when (item.ext) {
                ".ifo" -> {
                    val group = items.filter { it.key == item.key && it.ext in starDictExtensions }
                    used += group.map { it.name }
                    plans += ImportPlan("stardict", ::StarDictParser, group.map { it.name }, item.base)
                }
                ".mdx" -> {
                    val group = items.filter { it.key == item.key && (it === item || it.ext == ".mdd") }
                    used += group.map { it.name }
                    plans += ImportPlan("mdx", ::MdxParser, group.map { it.name }, item.base)
                }
                ".dsl", ".dsl.dz" -> single("dsl", ::DslParser, item, used, plans)
                ".json" -> single("json", { JsonDictParser() }, item, used, plans)
                ".csv", ".tsv", ".txt" -> single("csv", ::CsvDictParser, item, used, plans)
                ".zip" -> single("yomitan", ::YomitanParser, item, used, plans)
            }
        }
        return Detection(plans, fileNames.filter { it !in used })
    }

    private fun single(format: String, parser: () -> DictionaryParser, item: Item, used: MutableSet<String>, plans: MutableList<ImportPlan>) {
        used += item.name
        plans += ImportPlan(format, parser, listOf(item.name), item.base)
    }
}
