package app.vsmobile.lang

/** One suffix rewrite: a word ending in [inflected] may be the dictionary form ending in [dictionary]. */
private class Rule(val inflected: String, val dictionary: String)

/** Godan dictionary endings with their a-, i-, e- and o-stem kana and their た-form ending (te-form swaps た for て). */
private class Godan(val u: String, val a: String, val i: String, val e: String, val o: String, val ta: String)

private val GODAN = listOf(
    Godan("く", "か", "き", "け", "こ", "いた"),
    Godan("ぐ", "が", "ぎ", "げ", "ご", "いだ"),
    Godan("す", "さ", "し", "せ", "そ", "した"),
    Godan("つ", "た", "ち", "て", "と", "った"),
    Godan("ぬ", "な", "に", "ね", "の", "んだ"),
    Godan("ぶ", "ば", "び", "べ", "ぼ", "んだ"),
    Godan("む", "ま", "み", "め", "も", "んだ"),
    Godan("る", "ら", "り", "れ", "ろ", "った"),
    Godan("う", "わ", "い", "え", "お", "った"),
)

/** た → て: the te-form of a た-form ending (いた → いて, んだ → んで). */
private fun te(ta: String) = ta.dropLast(1) + if (ta.endsWith("だ")) "で" else "て"

/** Suffixes that need a stem in front of them (at least one character is left). */
private val STEM_RULES: List<Rule> = buildList {
    // Ichidan: the stem is the dictionary form minus る.
    for (e in listOf("た", "て", "ない", "ます", "ました", "ません", "たい", "れる", "られる", "させる", "れば", "よう")) add(Rule(e, "る"))
    for (g in GODAN) {
        add(Rule(g.ta, g.u)); add(Rule(te(g.ta), g.u))
        for (e in listOf("ない", "れる", "せる")) add(Rule(g.a + e, g.u))
        for (e in listOf("ます", "ました", "ません", "たい")) add(Rule(g.i + e, g.u))
        add(Rule(g.e + "ば", g.u))
        add(Rule(g.o + "う", g.u))
    }
    add(Rule("った", "く")); add(Rule("って", "く")) // 行く → 行った, 行って
    // い-adjectives.
    for (e in listOf("かった", "くない", "くなかった", "くて", "く", "さ")) add(Rule(e, "い"))
}

/** する and くる (in kana) on their own or after a noun (勉強します → 勉強する); 来る takes the ichidan rules. */
private val IRREGULAR_RULES: List<Rule> =
    listOf("した", "して", "しない", "します", "しました", "しません", "したい", "される", "させる", "すれば", "しよう")
        .map { Rule(it, "する") } +
        listOf("きた", "きて", "こない", "きます", "きました", "きません", "きたい", "こられる", "こさせる", "くれば", "こよう")
            .map { Rule(it, "くる") }

/**
 * Candidate dictionary forms of a possibly inflected Japanese [word]: the word itself first, then every form the
 * rule table gives (one rewrite step, not chained), without duplicates. Most candidates are not real words; the
 * caller keeps the ones its dictionaries know.
 */
fun deinflectJapanese(word: String): List<String> {
    val out = LinkedHashSet<String>()
    out += word
    for (r in STEM_RULES) {
        if (word.length > r.inflected.length && word.endsWith(r.inflected)) out += word.dropLast(r.inflected.length) + r.dictionary
    }
    for (r in IRREGULAR_RULES) {
        if (word.endsWith(r.inflected)) out += word.dropLast(r.inflected.length) + r.dictionary
    }
    return out.toList()
}
