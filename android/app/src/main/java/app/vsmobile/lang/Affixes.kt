package app.vsmobile.lang

import java.util.Locale

/*
 * What Korean and Arabic write onto a word (particles, "and", "the", "his"), English and Portuguese onto its end ("n't", "-lo").
 * The word tables list inflected forms, not every word with every attachment: these rules take the attachment off, and
 * a guess counts only when what is left is a known word.
 */

/** Vowel marks and the stretching stroke of Arabic text: books for learners print them, dictionaries leave them out. */
private val ARABIC_MARKS = Regex("[\\u0610-\\u061A\\u0640\\u064B-\\u065F\\u0670\\u06D6-\\u06ED]")

fun withoutArabicMarks(s: String): String = if (s.any { it in '\u0610'..'\u06ED' }) ARABIC_MARKS.replace(s, "") else s

/** The guesses for a word of [lang] its table doesn't list, likeliest first; most aren't words. */
internal fun guessesFor(lang: String): ((String) -> Sequence<String>)? = when (lang) {
    "ko" -> ::koreanGuesses
    "ar" -> ::arabicGuesses
    else -> null
}

/** Particles after a noun, and the forms of 이다 ("to be") written onto it. */
private val KOREAN_PARTICLES = (
    "은 는 이 가 을 를 의 에 에서 에게 에게서 한테 한테서 께 께서 와 과 랑 이랑 하고 도 만 까지 부터 마저 조차 밖에 처럼 같이 보다 마다 대로 만큼 " +
        "으로 로 으로서 로서 으로써 로써 이나 나 이든 이든지 든지 이라도 라도 들 요 이요 씩 쯤 뿐 야 아 " +
        "입니다 입니까 이에요 예요 이다 이었다 였다 이었어요 였어요 이었습니다 였습니다 이고 이며 이지만 이라서 라서 이라고 라고 이라는 라는 이라면 라면 " +
        "이면 이니까 이야 이네요 네요 이죠 죠 이지요 이잖아요 이잖아 인 인데 인데요 일 임 이란 란 이었던 였던"
    ).split(" ").sortedByDescending { it.length }

/** Endings after a verb's stem, or after its past or future stem (갔 + 지만); 다 in their place gives a form the table has. */
private val KOREAN_ENDINGS = (
    "는데 는데요 은데 은데요 데 데요 지만 지요 죠 지 고 고요 고는 습니다 습니까 어요 아요 어 아 으면 면 으니까 니까 으니 니 던 던데 네 네요 군 군요 구나 는군요 " +
        "잖아 잖아요 거든 거든요 다고 다는 다면 다가 냐고 자고 더라 더라고 더라고요 더니 음 기 게 게요 도록 려고 으려고 러 으러 면서 으면서 나 나요 는지 은지 " +
        "을까 을까요 을게 을게요 을 겠다 겠어 겠어요 겠습니다 겠지 겠지만 세요 으세요 십시오 으십시오 는다 는다고 는다는 는다면"
    ).split(" ").sortedByDescending { it.length }

/** At most this many attachments one after another: 사람 + 들 + 에게 + 는. */
private const val KOREAN_DEPTH = 3

private fun koreanGuesses(word: String): Sequence<String> = sequence {
    val seen = hashSetOf(word)
    var level = listOf(word)
    repeat(KOREAN_DEPTH) {
        val next = ArrayList<String>()
        for (w in level) {
            for (p in KOREAN_PARTICLES) if (w.length > p.length && w.endsWith(p)) next += w.dropLast(p.length)
            for (e in KOREAN_ENDINGS) if (w.length > e.length && w.endsWith(e)) next += w.dropLast(e.length) + "다"
        }
        level = next.filter(seen::add)
        yieldAll(level)
    }
}

/** "and", "so", "in", "for", "like", "will", "the" and what they become together, before the word. */
private val ARABIC_BEFORE = "ال و ف ب ل ك س أ لل وال فال بال كال ولل فلل وب فب ول فل وك فك وس فس وبال فبال وكال".split(" ")

/** "his", "her", "their", "your", "our", "my", "me", after the word. */
private val ARABIC_AFTER = "ه ها هم هن هما ك كم كن كما نا ني ي".split(" ")

private fun arabicGuesses(word: String): Sequence<String> = sequence {
    // What the letters around the word can hide: a final ة opens to ت before an ending, ى to ا, and وا loses its ا.
    fun stems(s: String, cutAfter: Boolean): List<String> = buildList {
        if (cutAfter && s.endsWith("ت")) add(s.dropLast(1) + "ة")
        add(s)
        if (cutAfter && s.endsWith("ا")) add(s.dropLast(1) + "ى")
        if (cutAfter && s.endsWith("و")) add(s + "ا")
    }
    val cuts = buildList {
        for (b in listOf("") + ARABIC_BEFORE) for (a in listOf("") + ARABIC_AFTER) {
            if (word.length - b.length - a.length >= 2 && word.startsWith(b) && word.endsWith(a)) add(b.length to a.length)
        }
    }.sortedBy { it.first + it.second }
    val found = cuts.flatMap { (b, a) -> stems(word.substring(b, word.length - a), a > 0) }
    yieldAll(found)
    // Everyday spelling leaves out the hamza of أ and إ, and the dots of ة and ي.
    for (s in found) {
        if (s.startsWith("ا")) { yield("أ" + s.drop(1)); yield("إ" + s.drop(1)) }
        if (s.endsWith("ه")) yield(s.dropLast(1) + "ة")
        if (s.endsWith("ى")) yield(s.dropLast(1) + "ي")
    }
}

private val ENGLISH_NOT = mapOf("can't" to "can", "won't" to "will", "shan't" to "shall", "ain't" to "be", "cannot" to "can")
private val ENGLISH_ENDS = listOf("n't", "'s", "'re", "'ve", "'ll", "'d", "'m")

/** Portuguese pronouns written after a verb and a hyphen. */
private val PORTUGUESE_AFTER = setOf(
    "me", "te", "se", "nos", "vos", "lhe", "lhes", "o", "a", "os", "as", "lo", "la", "los", "las", "no", "na", "nas",
    "mo", "ma", "mos", "mas", "to", "ta", "tos", "tas", "lho", "lha", "lhos", "lhas",
)

/**
 * The word [token] is made of when [lang] writes something onto its end: English "don't" and "John's" (do, John), Portuguese
 * "disse-me" and "fazê-lo" (disse, fazer). Null when nothing is attached.
 */
fun withoutClitics(token: String, lang: String): String? = when (lang) {
    "en" -> token.replace('’', '\'').let { t ->
        ENGLISH_NOT[t.lowercase(Locale.ROOT)]
            ?: ENGLISH_ENDS.firstOrNull { t.length > it.length && t.endsWith(it, ignoreCase = true) }?.let { t.dropLast(it.length) }
    }
    "pt" -> portugueseVerb(token)
    else -> null
}

private fun portugueseVerb(token: String): String? {
    val parts = token.split('-')
    if (parts.size < 2 || parts[0].isEmpty() || parts[1].lowercase(Locale.ROOT) !in PORTUGUESE_AFTER) return null
    val verb = parts[0]
    // "dar-lhe-ia", "far-se-á": the pronoun stands inside the verb (daria, fará).
    if (parts.size == 3 && parts[2].lowercase(Locale.ROOT) !in PORTUGUESE_AFTER) return if (verb.endsWith("r")) verb + parts[2] else null
    if (parts.size > 3) return null
    if (parts[1].lowercase(Locale.ROOT) !in setOf("lo", "la", "los", "las")) return verb
    // Before "lo" the verb lost its last consonant: comprá-lo (comprar), fazê-lo (fazer), parti-lo (partir), pô-lo (pôr).
    return when (verb.last()) {
        'á' -> verb.dropLast(1) + "ar"
        'ê' -> verb.dropLast(1) + "er"
        'i', 'í' -> verb.dropLast(1) + "ir"
        'ô' -> verb + "r"
        else -> verb + "s" // "vemo-lo": vemos
    }
}
