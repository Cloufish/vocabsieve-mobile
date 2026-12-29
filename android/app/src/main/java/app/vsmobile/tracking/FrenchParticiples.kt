package app.vsmobile.tracking

/**
 * French past participles ("écrit") are listed as lemmas in the table, because their other forms ("écrite", "écrits")
 * name them, so the "word is a lemma" rule would keep them apart from their verb ("écrire"). No Android types here.
 */

private val INFINITIVE = Regex("""\p{L}{2,}(?:er|ir|re|oir)""")

/**
 * The verb a past participle [c] (lowercase) is counted under, or [c] itself when it is not one. A participle is a
 * word whose table row names a verb that its feminine ([c] + "e") names too: "écrit" and "écrite" both name "écrire",
 * while "livre" (named by "livres", whose row also has "livrer") has no "livree" and stays a noun. [lemmas] returns
 * the table's lemmas of a form. A feminine the table lists as a noun ("allée", "pensée") stays a noun.
 */
internal suspend fun frenchParticipleKey(c: String, lemmas: suspend (String) -> List<String>): String {
    val verb = lemmas(c).firstOrNull { it != c && INFINITIVE.matches(it) } ?: return c
    return if (verb in lemmas(c + "e")) verb else c
}
