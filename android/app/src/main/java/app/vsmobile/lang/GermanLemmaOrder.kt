package app.vsmobile.lang

import java.util.Locale

/**
 * Forms where the alphabetical order of the table puts a rare or unrelated verb first ("gefällt" -> "fällen"), or where
 * the right lemma is missing. Keys are lowercase.
 */
internal val GERMAN_DIRECT: Map<String, String> = buildMap {
    fun forms(lemma: String, vararg forms: String) = forms.forEach { put(it, lemma) }
    forms("denken", "gedacht", "dachte", "dachtest", "dachten", "dachtet")
    forms("gelangen", "gelangt", "gelangen")
    forms("rennen", "gerannt")
    forms("leiten", "geleitet")
    forms("schwören", "geschworen", "schwor", "schworst", "schworen")
    forms("stehen", "gestanden")
    forms("gefallen", "gefällt")
    forms("verbringen", "verbracht")
    forms("erbringen", "erbracht")
    forms("zuhören", "zugehört")
    forms("loben", "gelobt")
    forms("reichen", "gereicht")
    forms("vermissen", "vermißt", "vermisst")
    forms("überdenken", "überdacht", "überdachte", "überdachten")
    forms("schalten", "schalte", "schaltest", "schaltet")
    forms("sehen", "sähe", "sähest", "sähst", "sähen", "säht")
    forms("messen", "maß")
    forms("führen", "führe")
    forms("wundern", "wunder", "wundere")
    forms("doppelt", "doppelte", "doppelten", "doppelter", "doppeltes", "doppeltem")
    forms("heißen", "heiße")
    forms("lieben", "liebe")
    forms("schicken", "schicke")
    forms("einige", "einige", "einiger", "einiges", "einigem", "einigen")
    forms("alle", "allen", "aller")
    forms("reich", "reiche") // the table knows only "Reich" and "reichen" for it
    forms("rund", "runde")
    forms("essen", "isst", "ißt") // missing from the table
}

/** Participles that are words of their own ("bekannt"), not counted under their verb ("bekennen"). Lowercase. */
internal val GERMAN_OWN_PARTICIPLES = setOf(
    "bekannt", "beliebt", "bereit", "bestimmt", "gewohnt", "verrückt", "verwandt", "gesamt", "verschieden", "angemessen",
)

/**
 * Puts the likeliest lemma of the German [word] first. The table lists them alphabetically and ignores case, so without
 * this "brauche" gives the noun "Brauch" and "dachte" gives "dachen". Nothing is dropped.
 */
internal fun germanLemmaOrder(word: String, lemmas: List<String>): List<String> {
    if (word.isEmpty()) return lemmas
    GERMAN_DIRECT[word.lowercase(Locale.ROOT)]?.let { return (listOf(it) + lemmas).distinct() }
    if (lemmas.size < 2) return lemmas
    lemmas.firstOrNull { it in GERMAN_OWN_PARTICIPLES }?.let { return (listOf(it) + lemmas).distinct() }
    fun capital(s: String) = s.isNotEmpty() && s[0].isUpperCase()
    if (!capital(word)) return lemmas.filterNot(::capital) + lemmas.filter(::capital)
    // "Schritte" is the noun, not "schreiten"; "Waren" and "Würden" may just start a sentence, so they keep their order.
    val verbFirst = !capital(lemmas[0]) && lemmas[0].endsWith("en")
    return if (word.endsWith("e") && verbFirst) lemmas.filter(::capital) + lemmas.filterNot(::capital) else lemmas
}
