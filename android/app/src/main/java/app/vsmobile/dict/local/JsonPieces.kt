package app.vsmobile.dict.local

import java.io.Reader

/**
 * Reads a large JSON file piece by piece: it isolates the raw text of one value at a time, so only that value has to fit
 * in memory. A value of more than [maxChars] characters fails with the message [tooLarge] gives.
 */
internal class JsonPieces(private val reader: Reader, private val maxChars: Int, private val tooLarge: () -> String) {
    private val buf = CharArray(1 shl 14)
    private var at = 0
    private var end = 0

    private fun peek(): Int {
        if (at == end) {
            at = 0
            end = reader.read(buf).coerceAtLeast(0)
            if (end == 0) return -1
        }
        return buf[at].code
    }

    fun read(): Int = peek().also { if (it >= 0) at++ }

    fun skipBom() { if (peek() == 0xFEFF) at++ }

    /** Skips whitespace and returns the next character without consuming it. */
    fun skipWs(): Char {
        while (true) {
            val c = peek()
            if (c < 0) throw ImportException("Invalid JSON: unexpected end of file")
            if (c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code) at++ else return c.toChar()
        }
    }

    /** Consumes and returns the text of the next value (string, object, array or primitive). */
    fun rawValue(): String {
        skipWs()
        val sb = StringBuilder()
        var depth = 0
        var inString = false
        while (true) {
            if (sb.length > maxChars) throw ImportException(tooLarge())
            val c = peek()
            if (c < 0) { if (depth == 0 && !inString && sb.isNotEmpty()) break; throw ImportException("Invalid JSON: unexpected end of file") }
            val ch = c.toChar()
            if (inString) {
                at++; sb.append(ch)
                if (ch == '\\') { val n = read(); if (n < 0) throw ImportException("Invalid JSON: unexpected end of file"); sb.append(n.toChar()) }
                else if (ch == '"') { inString = false; if (depth == 0) break }
                continue
            }
            when (ch) {
                '"' -> { inString = true; at++; sb.append(ch) }
                '{', '[' -> { depth++; at++; sb.append(ch) }
                '}', ']' -> { if (depth == 0) break; depth--; at++; sb.append(ch); if (depth == 0) break }
                ',' -> if (depth == 0) break else { at++; sb.append(ch) }
                else -> { if (depth == 0 && ch.isWhitespace()) break; at++; sb.append(ch) }
            }
        }
        return sb.toString()
    }
}
