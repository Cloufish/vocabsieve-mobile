package app.vsmobile.epub

/**
 * [raw] as a 13-digit ISBN: spaces, hyphens and a "urn:isbn:" or "ISBN:" prefix are dropped and an ISBN-10 is converted.
 * Null when it is no ISBN or its check digit is wrong.
 */
fun isbn13(raw: String): String? {
    val s = raw.trim().replace(Regex("""(?i)^(urn:)?isbn[:\s]*"""), "").replace(Regex("""[\s-]"""), "").uppercase()
    return when {
        s.length == 13 && s.all(Char::isDigit) && (s.startsWith("978") || s.startsWith("979")) ->
            s.takeIf { check13(it.take(12)) == it[12] }
        s.length == 10 && s.take(9).all(Char::isDigit) && (s[9].isDigit() || s[9] == 'X') ->
            if (check10(s.take(9)) == s[9]) "978${s.take(9)}".let { it + check13(it) } else null
        else -> null
    }
}

private fun check13(first12: String): Char {
    val sum = first12.mapIndexed { i, c -> (c - '0') * (if (i % 2 == 0) 1 else 3) }.sum()
    return '0' + (10 - sum % 10) % 10
}

private fun check10(first9: String): Char {
    val sum = first9.mapIndexed { i, c -> (c - '0') * (10 - i) }.sum()
    val r = (11 - sum % 11) % 11
    return if (r == 10) 'X' else '0' + r
}
