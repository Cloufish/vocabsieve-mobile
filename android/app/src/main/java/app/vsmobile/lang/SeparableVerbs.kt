package app.vsmobile.lang

import java.util.Locale

object SeparableVerbs {
    val PARTICLES: Set<String> = setOf(
        "ab", "an", "auf", "aus", "bei", "ein", "fest", "fort", "her", "hin", "los", "mit", "nach", "vor",
        "weg", "weiter", "zu", "zurück", "zusammen", "heim", "hoch", "um", "dar", "durch", "über", "unter",
        "wieder", "empor", "entgegen", "entlang", "voran", "voraus", "vorbei", "vorüber",
    )

    private fun isVerbLike(lemma: String): Boolean =
        lemma.isNotEmpty() && lemma[0].isLowerCase() &&
            (lemma.endsWith("en") || lemma.endsWith("ern") || lemma.endsWith("eln"))

    private fun key(token: String) = normalizeWord(token).lowercase(Locale.ROOT)

    private val PRONOUNS = setOf("ich", "du", "er", "sie", "es", "wir", "ihr", "man")

    private fun nextToPronoun(tokens: List<String>, i: Int): Boolean =
        listOf(i - 1, i + 1).any { it in tokens.indices && key(tokens[it]) in PRONOUNS }

    /**
     * Lemmas of [token]. A form identical to its infinitive (wir/sie "fangen") has no table entry; when
     * [allowSelf] the lowercased verb-looking token then stands for itself.
     */
    private suspend fun lemmasWithSelf(
        token: String,
        allowSelf: Boolean,
        lemmasOf: suspend (String) -> List<String>,
    ): List<String> {
        val w = normalizeWord(token)
        val l = lemmasOf(w)
        val lower = w.lowercase(Locale.ROOT)
        return if (l.isEmpty() && allowSelf && isVerbLike(lower)) listOf(lower) else l
    }

    /**
     * Headword candidates for the tapped word, best first. A separated prefix verb ("fängt ... an")
     * yields "anfangen" before "fangen". Empty when no verb-looking lemma is involved.
     */
    suspend fun candidates(
        tapped: String,
        sentenceTokens: List<String>,
        lemmasOf: suspend (String) -> List<String>,
    ): List<String> {
        val tappedKey = key(tapped)
        val tappedIdx = sentenceTokens.indexOfFirst { key(it) == tappedKey }
        val out = LinkedHashSet<String>()
        if (tappedKey in PARTICLES) {
            val others = sentenceTokens.indices.filter { it != tappedIdx }
                .sortedBy { if (tappedIdx < 0) it else kotlin.math.abs(it - tappedIdx) }
            // Self-lemma only for the earliest pronoun-adjacent verb-looking token with no table entry
            // (the finite verb in V2/V1 order), so "wir morgen an" does not yield "anmorgen".
            val selfIdx = sentenceTokens.indices.filter { it != tappedIdx && nextToPronoun(sentenceTokens, it) }
                .firstOrNull { lemmasWithSelf(sentenceTokens[it], true, lemmasOf).let { l -> l.isNotEmpty() && lemmasOf(normalizeWord(sentenceTokens[it])).isEmpty() } }
            for (i in others) {
                for (l in lemmasWithSelf(sentenceTokens[i], i == selfIdx, lemmasOf)) {
                    if (isVerbLike(l)) out.add(tappedKey + l)
                }
            }
        } else {
            val particles = if (tappedIdx < 0) emptyList() else
                sentenceTokens.drop(tappedIdx + 1).map { key(it) }.filter { it in PARTICLES }
            for (l in lemmasWithSelf(tapped, true, lemmasOf).filter(::isVerbLike)) {
                for (p in particles) out.add(p + l)
                out.add(l)
            }
        }
        return out.toList()
    }
}
