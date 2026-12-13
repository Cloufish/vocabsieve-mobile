package app.vsmobile.dict

private val BLOCK_TAG = Regex("<\\s*/?\\s*(br|hr|p|ol|ul|li|div)\\b[^>]*>", RegexOption.IGNORE_CASE)
private val SCRIPT_STYLE = Regex("<\\s*(script|style)\\b[^>]*>.*?<\\s*/\\s*\\1\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val ANY_TAG = Regex("<[^>]*>")
private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")

private val NAMED = mapOf(
    "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
)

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
