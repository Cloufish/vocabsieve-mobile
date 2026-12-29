package app.vsmobile.lang

import java.util.Locale

/** Verbs that send their prefix to the end of the clause: German "fängt … an" ([GERMAN]), Dutch "belt … op" ([DUTCH]). */
class SeparableVerbs private constructor(
    val particles: Set<String>,
    private val pronouns: Set<String>,
    /** How an infinitive ends. */
    private val endings: List<String>,
) {
    private fun isVerbLike(lemma: String): Boolean =
        lemma.isNotEmpty() && lemma[0].isLowerCase() && endings.any { lemma.endsWith(it) }

    private fun key(token: String) = normalizeWord(token).lowercase(Locale.ROOT)

    private fun nextToPronoun(tokens: List<String>, i: Int): Boolean =
        listOf(i - 1, i + 1).any { it in tokens.indices && key(tokens[it]) in pronouns }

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

    private class Word(val text: String, var clauseFinal: Boolean = false, var clause: Int = 0)

    private fun trailingBreak(token: String): Boolean {
        val lastLetter = token.indexOfLast { it.isLetterOrDigit() }
        return token.substring(lastLetter + 1).any { it in CLAUSE_BREAKS }
    }

    /**
     * The words of [tokens] (word and non-word tokens alike, or words with their punctuation attached). A word is
     * clause-final when it is the last one before . , ; : ! ? or the end of the text; [Word.clause] numbers the clauses.
     */
    private fun words(tokens: List<String>): List<Word> {
        val out = ArrayList<Word>()
        for (t in tokens) {
            if (t.any { it.isLetterOrDigit() }) {
                out.add(Word(t, trailingBreak(t)))
            } else if (out.isNotEmpty() && t.any { it in CLAUSE_BREAKS }) {
                out.last().clauseFinal = true
            }
        }
        if (out.isNotEmpty()) out.last().clauseFinal = true
        var clause = 0
        for (w in out) {
            w.clause = clause
            if (w.clauseFinal) clause++
        }
        return out
    }

    /**
     * Headword candidates for the tapped word, best first. A separated prefix verb ("fängt ... an")
     * yields "anfangen" before "fangen". A particle only counts when it is the last word of its clause, so
     * prepositions ("läuft schnell über die Straße") never form a verb. [sentenceTokens] are the cue's tokens
     * including punctuation. Empty when no verb-looking lemma is involved.
     */
    suspend fun candidates(
        tapped: String,
        sentenceTokens: List<String>,
        lemmasOf: suspend (String) -> List<String>,
    ): List<String> {
        val ws = words(sentenceTokens)
        val texts = ws.map { it.text }
        val tappedKey = key(tapped)
        val tappedIdx = if (tappedKey in particles) {
            ws.indexOfFirst { key(it.text) == tappedKey && it.clauseFinal }.takeIf { it >= 0 }
                ?: ws.indexOfFirst { key(it.text) == tappedKey }
        } else ws.indexOfFirst { key(it.text) == tappedKey }
        val out = LinkedHashSet<String>()
        if (tappedKey in particles) {
            if (tappedIdx < 0 || !ws[tappedIdx].clauseFinal) return emptyList()
            val clause = ws[tappedIdx].clause
            val others = ws.indices.filter { it != tappedIdx && ws[it].clause == clause }
                .sortedBy { kotlin.math.abs(it - tappedIdx) }
            // Self-lemma only for the earliest pronoun-adjacent verb-looking token with no table entry
            // (the finite verb in V2/V1 order), so "wir morgen an" does not yield "anmorgen".
            val selfIdx = ws.indices.filter { it != tappedIdx && ws[it].clause == clause && nextToPronoun(texts, it) }
                .firstOrNull { lemmasWithSelf(texts[it], true, lemmasOf).let { l -> l.isNotEmpty() && lemmasOf(normalizeWord(texts[it])).isEmpty() } }
            for (i in others) {
                for (l in lemmasWithSelf(texts[i], i == selfIdx, lemmasOf)) {
                    if (isVerbLike(l)) out.add(tappedKey + l)
                }
            }
        } else {
            // The particle, if any, is the last word of the verb's own clause.
            val particle = if (tappedIdx < 0) null else
                ws.drop(tappedIdx + 1).firstOrNull { it.clauseFinal && it.clause == ws[tappedIdx].clause }
                    ?.let { key(it.text) }?.takeIf { it in particles }
            for (l in lemmasWithSelf(tapped, true, lemmasOf).filter(::isVerbLike)) {
                if (particle != null) out.add(particle + l)
                out.add(l)
            }
        }
        return out.toList()
    }

    /**
     * Where the separated particle of [headword] stands in [sentence]: for "anfangen" mined from "fängt" in
     * "Er fängt morgen an.", the "an" at the end of the clause. Searched after [tappedEnd] (the tapped word's end
     * offset). Null when the headword has no particle, the tapped word already carries it, or it isn't found.
     */
    fun separatedParticle(headword: String, tapped: String, sentence: String, tappedEnd: Int): IntRange? {
        val h = headword.trim().lowercase(Locale.ROOT)
        val t = normalizeWord(tapped).lowercase(Locale.ROOT)
        val particle = particles.filter { h.startsWith(it) && h.length > it.length + 2 && isVerbLike(h.substring(it.length)) }
            .maxByOrNull { it.length } ?: return null
        if (t.startsWith(particle) || tappedEnd !in 0..sentence.length) return null
        val clauseEnd = Regex("""[.,;:!?…"»«“”()\n]""").find(sentence, tappedEnd)?.range?.first ?: sentence.length
        // The particle closes its clause: the last word before the clause's punctuation.
        val m = Regex("""(?i)(?<![\p{L}\p{N}])${Regex.escape(particle)}(?![\p{L}\p{N}])\s*$""").find(sentence.substring(tappedEnd, clauseEnd))
            ?: return null
        val start = tappedEnd + m.range.first
        return start until start + particle.length
    }

    companion object {
        private const val CLAUSE_BREAKS = ".,;:!?"

        val GERMAN = SeparableVerbs(
            particles = setOf(
                "ab", "an", "auf", "aus", "bei", "ein", "fest", "fort", "her", "hin", "los", "mit", "nach", "vor",
                "weg", "weiter", "zu", "zurück", "zusammen", "heim", "hoch", "um", "dar", "durch", "über", "unter",
                "wieder", "empor", "entgegen", "entlang", "voran", "voraus", "vorbei", "vorüber",
            ),
            pronouns = setOf("ich", "du", "er", "sie", "es", "wir", "ihr", "man"),
            endings = listOf("en", "ern", "eln"),
        )

        val DUTCH = SeparableVerbs(
            particles = setOf(
                "aan", "achter", "af", "bij", "binnen", "door", "heen", "in", "langs", "los", "mee", "na", "neer", "om", "op",
                "over", "rond", "samen", "tegen", "terug", "thuis", "toe", "uit", "vast", "voor", "voorbij", "weg", "weer",
            ),
            pronouns = setOf("ik", "je", "jij", "u", "hij", "ze", "zij", "het", "we", "wij", "jullie", "men"),
            endings = listOf("en", "aan", "oen", "ien"),
        )

        /** The rules of [lang]; null when its verbs don't come apart. */
        fun of(lang: String): SeparableVerbs? = when (lang) {
            "de" -> GERMAN
            "nl" -> DUTCH
            else -> null
        }
    }
}
