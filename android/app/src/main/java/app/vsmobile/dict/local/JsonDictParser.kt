package app.vsmobile.dict.local

import app.vsmobile.dict.sanitizeDefinitionHtml
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.InputStreamReader

/**
 * `{"headword": "definition"}` or `[{"word"|"term"|"headword": ..., "definition"|"meaning"|"definitions": ...}]`.
 * The file is tokenised incrementally; only one entry's value is ever parsed into a [JsonElement].
 */
class JsonDictParser(private val onElementParsed: () -> Unit = {}) : DictionaryParser {
    override val format = "json"

    override suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo {
        val name = files.keys.firstOrNull { it.endsWith(".json", ignoreCase = true) } ?: throw ImportException("Expected a .json file")
        files.getValue(name)().use { stream ->
            var entryNo = 0
            val t = JsonPieces(InputStreamReader(stream, Charsets.UTF_8), MAX_VALUE_CHARS) { "JSON: value too large near entry $entryNo" }
            t.skipBom()
            when (t.skipWs()) {
                '{' -> {
                    t.read()
                    if (t.skipWs() == '}') return@use
                    while (true) {
                        ++entryNo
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
                        t.skipWs(); ++entryNo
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

    private companion object {
        const val MAX_VALUE_CHARS = 1 shl 20
        val KEYS_WORD = listOf("word", "term", "headword")
        val KEYS_DEF = listOf("definition", "meaning", "definitions")
    }
}
