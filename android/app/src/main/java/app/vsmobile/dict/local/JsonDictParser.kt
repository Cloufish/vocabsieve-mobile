package app.vsmobile.dict.local

import app.vsmobile.dict.sanitizeDefinitionHtml
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.Reader

/**
 * `{"headword": "definition"}` or `[{"word"|"term"|"headword": ..., "definition"|"meaning"|"definitions": ...}]`.
 * The file is tokenised incrementally; only one entry's value is ever parsed into a [JsonElement].
 */
class JsonDictParser(private val onElementParsed: () -> Unit = {}) : DictionaryParser {
    override val format = "json"

    override suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo {
        val name = files.keys.firstOrNull { it.endsWith(".json", ignoreCase = true) } ?: throw ImportException("Expected a .json file")
        files.getValue(name)().use { stream ->
            val t = Tokenizer(BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 1 shl 16))
            t.skipBom()
            var entryNo = 0
            when (t.skipWs()) {
                '{' -> {
                    t.read()
                    if (t.skipWs() == '}') return@use
                    while (true) {
                        t.entry = ++entryNo
                        if (t.skipWs() != '"') throw ImportException("Invalid JSON: expected a headword string")
                        val key = Json.decodeFromString<String>(t.rawValue())
                        if (t.skipWs() != ':') throw ImportException("Invalid JSON: expected ':'")
                        t.read()
                        val value = parseElement(t.rawValue())
                        valueHtml(value)?.let { emit(DictEntry(key, sanitizeDefinitionHtml(it))) }
                        when (t.skipWs()) {
                            ',' -> t.read()
                            '}' -> break
                            else -> throw ImportException("Invalid JSON: expected ',' or '}'")
                        }
                    }
                }
                '[' -> {
                    t.read()
                    if (t.skipWs() == ']') return@use
                    while (true) {
                        t.skipWs(); t.entry = ++entryNo
                        val obj = parseElement(t.rawValue()) as? JsonObject
                        if (obj != null) {
                            val word = KEYS_WORD.firstNotNullOfOrNull { (obj[it] as? JsonPrimitive)?.contentOrNull }
                            val def = KEYS_DEF.firstNotNullOfOrNull { k -> obj[k]?.let(::valueHtml) }
                            if (word != null && def != null) emit(DictEntry(word, sanitizeDefinitionHtml(def)))
                        }
                        when (t.skipWs()) {
                            ',' -> t.read()
                            ']' -> break
                            else -> throw ImportException("Invalid JSON: expected ',' or ']'")
                        }
                    }
                }
                else -> throw ImportException("JSON must be an object or an array")
            }
        }
        return ParsedInfo(fileBaseName(name))
    }

    private fun parseElement(raw: String): JsonElement {
        val e = try { Json.parseToJsonElement(raw) } catch (e: Exception) { throw ImportException("Invalid JSON: ${e.message?.take(120)}") }
        onElementParsed()
        return e
    }

    private fun valueHtml(v: JsonElement): String? = when (v) {
        is JsonPrimitive -> v.contentOrNull?.let(::stringHtml)
        is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(::stringHtml) }.takeIf { it.isNotEmpty() }?.joinToString("<br>")
        else -> null
    }

    private fun stringHtml(s: String) = if ('<' in s) s else textToHtml(s)

    /** Character-level reader that can isolate the raw text of one JSON value. */
    private class Tokenizer(private val r: Reader) {
        /** 1-based number of the entry being read, for messages. */
        var entry = 0
        private var peeked = -2

        fun read(): Int = if (peeked != -2) peeked.also { peeked = -2 } else r.read()
        private fun peek(): Int { if (peeked == -2) peeked = r.read(); return peeked }

        fun skipBom() { if (peek() == 0xFEFF) read() }

        /** Skips whitespace and returns the next char without consuming it ('\u0000' at EOF). */
        fun skipWs(): Char {
            while (true) {
                val c = peek()
                if (c < 0) throw ImportException("Invalid JSON: unexpected end of file")
                if (c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code) read() else return c.toChar()
            }
        }

        /** Consumes and returns the text of the next value (string, object, array or primitive). */
        fun rawValue(): String {
            skipWs()
            val sb = StringBuilder()
            var depth = 0
            var inString = false
            while (true) {
                if (sb.length > MAX_VALUE_CHARS) throw ImportException("JSON: value too large near entry $entry")
                val c = peek()
                if (c < 0) { if (depth == 0 && !inString && sb.isNotEmpty()) break; throw ImportException("Invalid JSON: unexpected end of file") }
                val ch = c.toChar()
                if (inString) {
                    read(); sb.append(ch)
                    if (ch == '\\') { val n = read(); if (n < 0) throw ImportException("Invalid JSON: unexpected end of file"); sb.append(n.toChar()) }
                    else if (ch == '"') { inString = false; if (depth == 0) break }
                    continue
                }
                when (ch) {
                    '"' -> { inString = true; read(); sb.append(ch) }
                    '{', '[' -> { depth++; read(); sb.append(ch) }
                    '}', ']' -> { if (depth == 0) break; depth--; read(); sb.append(ch); if (depth == 0) break }
                    ',' -> if (depth == 0) break else { read(); sb.append(ch) }
                    else -> { if (depth == 0 && ch.isWhitespace()) break; read(); sb.append(ch) }
                }
            }
            return sb.toString()
        }
    }

    private companion object {
        const val MAX_VALUE_CHARS = 1 shl 20
        val KEYS_WORD = listOf("word", "term", "headword")
        val KEYS_DEF = listOf("definition", "meaning", "definitions")
    }
}
