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
            for (i in others) {
                for (l in lemmasOf(normalizeWord(sentenceTokens[i]))) {
                    if (isVerbLike(l)) out.add(tappedKey + l)
                }
            }
        } else {
            val particles = if (tappedIdx < 0) emptyList() else
                sentenceTokens.drop(tappedIdx + 1).map { key(it) }.filter { it in PARTICLES }
            for (l in lemmasOf(normalizeWord(tapped)).filter(::isVerbLike)) {
                for (p in particles) out.add(p + l)
                out.add(l)
            }
        }
        return out.toList()
    }
}
