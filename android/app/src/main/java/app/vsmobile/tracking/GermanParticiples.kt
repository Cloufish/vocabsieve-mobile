package app.vsmobile.tracking

/**
 * German past participles ("gemacht") are listed as lemmas in the table, so the "word is a lemma" rule would keep
 * them apart from their verb ("machen"). [germanParticipleKey] finds the verb. No Android types here.
 */

private val DIRECT = mapOf(
    "gedacht" to "denken", "gelangt" to "gelangen", "gerannt" to "rennen",
    "geleitet" to "leiten", "geschworen" to "schwören", "gestanden" to "stehen",
)

private val EXCEPTIONS = setOf(
    "bekannt", "beliebt", "bereit", "bestimmt", "gewohnt", "verrückt", "verwandt", "gesamt", "verschieden", "angemessen",
)

private const val SEP = "ab an auf aus bei da dar durch ein fort fest frei her hin heraus hinaus herein hinein herum " +
    "hinzu kennen los mit nach nieder statt teil um vor voraus vorbei weg weiter wieder zu zurück zusammen hierher " +
    "davon sicher heim klar hier wahr vorher stehen schief fern bloß fehl still hoch hervor lahm zuvor fertig dicht dran rein"

private const val PRE = "ver er be zer ent emp miss miß über unter hinter wider wieder durch um voll"

private fun group(words: String) = words.split(' ').joinToString("|", "(?:", ")")

/** Shape of a participle: [separable prefix] ge + stem + t/en, [separable] verb prefix + stem + t/en, or -iert. */
internal val PARTICIPLE_SHAPE = Regex(
    "^(?:" + group(SEP) + "?ge\\p{L}{2,}(?:t|en)|" + group(SEP) + "?" + group(PRE) + "\\p{L}{2,}(?:t|en)|\\p{L}{2,}iert)$",
)

/**
 * The verb a past participle [c] (lowercase, already known to be listed as a lemma) is counted under, or [c] itself
 * when it is not a participle. [lemmas] returns the table's lemmas of a form.
 */
internal suspend fun germanParticipleKey(c: String, lemmas: suspend (String) -> List<String>): String {
    DIRECT[c]?.let { return it }
    if (c in EXCEPTIONS) return c
    if (!PARTICIPLE_SHAPE.matches(c)) return c
    if (c.endsWith("en")) {
        val stem = c.dropLast(2)
        if (c in lemmas(stem + "t") || c in lemmas(stem + "et")) return c // an infinitive: verkaufen, gehören
    }
    return lemmas(c).firstOrNull { it.isNotEmpty() && it[0].isLowerCase() && it.endsWith("n") && it != c } ?: c
}
