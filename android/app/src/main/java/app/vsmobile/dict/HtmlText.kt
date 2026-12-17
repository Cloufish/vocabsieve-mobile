package app.vsmobile.dict

private val BLOCK_TAG = Regex("<\\s*/?\\s*(br|hr|p|ol|ul|li|div)\\b[^>]*>", RegexOption.IGNORE_CASE)
private val SCRIPT_STYLE = Regex("<\\s*(script|style)\\b[^>]*>.*?<\\s*/\\s*\\1\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val ANY_TAG = Regex("<[^>]*>")
private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")

/** Latin-1 letters (German, French, Spanish, Italian, Portuguese, Scandinavian); the capitals are derived. */
private val LATIN1_LOWER = mapOf(
    "auml" to 'ä', "ouml" to 'ö', "uuml" to 'ü', "agrave" to 'à', "aacute" to 'á', "acirc" to 'â',
    "atilde" to 'ã', "aring" to 'å', "aelig" to 'æ', "ccedil" to 'ç', "egrave" to 'è', "eacute" to 'é',
    "ecirc" to 'ê', "euml" to 'ë', "igrave" to 'ì', "iacute" to 'í', "icirc" to 'î', "iuml" to 'ï',
    "ntilde" to 'ñ', "ograve" to 'ò', "oacute" to 'ó', "ocirc" to 'ô', "otilde" to 'õ', "oslash" to 'ø',
    "ugrave" to 'ù', "uacute" to 'ú', "ucirc" to 'û', "yacute" to 'ý',
)

private val NAMED: Map<String, String> = mapOf(
    "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "szlig" to "ß", "yuml" to "ÿ",
    // Ligatures and letters whose capital name isn't just capitalised ("AElig", not "Aelig").
    "AElig" to "Æ", "oelig" to "œ", "OElig" to "Œ", "eth" to "ð", "ETH" to "Ð", "thorn" to "þ", "THORN" to "Þ", "Yuml" to "Ÿ",
) + LATIN1_LOWER.mapValues { it.value.toString() } +
    LATIN1_LOWER.entries.associate { (k, v) -> k.replaceFirstChar { it.uppercaseChar() } to v.uppercaseChar().toString() }

/** Plain text for card fields: block tags and `<br>` become newlines, other tags are dropped, entities decoded. */
fun htmlToPlain(html: String): String {
    val stripped = ANY_TAG.replace(BLOCK_TAG.replace(SCRIPT_STYLE.replace(html, ""), "\n"), "")
    val decoded = ENTITY.replace(stripped) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") -> e.drop(2).toIntOrNull(16)?.let(::codePointString)
            e.startsWith("#") -> e.drop(1).toIntOrNull()?.let(::codePointString)
            else -> NAMED[e]
        } ?: m.value
    }
    return decoded.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
}

private fun codePointString(cp: Int): String? =
    if (Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else null
