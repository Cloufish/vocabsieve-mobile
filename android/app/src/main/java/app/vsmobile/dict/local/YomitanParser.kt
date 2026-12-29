package app.vsmobile.dict.local

import app.vsmobile.dict.sanitizeDefinitionHtml
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream

/**
 * Yomitan / Yomichan v3 zip. Pass 1 stops at `index.json`; pass 2 is one sequential walk handling every
 * `term_bank_*.json` in archive order, one bank at a time (at most two opens, no re-inflating).
 */
class YomitanParser(private val maxBankChars: Int = defaultMaxBankChars()) : DictionaryParser {
    override val format = "yomitan"

    override suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo {
        val name = files.keys.firstOrNull { it.endsWith(".zip", ignoreCase = true) } ?: throw ImportException("Expected a .zip file")
        val open = files.getValue(name)

        var index: String? = null
        open().use { raw ->
            val z = ZipInputStream(raw)
            while (true) {
                val e = z.nextEntry ?: break
                if (e.isDirectory) continue
                val base = e.name.substringAfterLast('/').lowercase()
                if (base == "index.json") { index = readText(z, MAX_INDEX_CHARS, "Yomitan index.json too large"); break }
            }
        }
        val indexText = index ?: throw ImportException("Not a Yomitan dictionary (index.json missing)")
        val indexObj = try { Json.parseToJsonElement(indexText.removePrefix("\uFEFF")) as? JsonObject } catch (e: Exception) { null }
            ?: throw ImportException("Invalid Yomitan index.json")
        val version = ((indexObj["format"] ?: indexObj["version"]) as? JsonPrimitive)?.contentOrNull
        if (version != null && version != "3") throw ImportException("Unsupported Yomitan format: $version")
        val title = (indexObj["title"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

        open().use { raw ->
            val z = ZipInputStream(raw)
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.isDirectory && isTermBank(e.name.substringAfterLast('/').lowercase())) {
                    emitBank(readText(z, maxBankChars, "Yomitan term bank too large: ${e.name}"), emit)
                }
            }
        }
        return ParsedInfo(title ?: fileBaseName(name))
    }

    private fun isTermBank(lowerBase: String) = lowerBase.startsWith("term_bank_") && lowerBase.endsWith(".json")


    /** Reads the current zip entry as UTF-8 without closing the zip stream; fails above [max] characters. */
    private fun readText(z: InputStream, max: Int, tooLarge: String): String {
        val r = InputStreamReader(z, Charsets.UTF_8)
        val sb = StringBuilder()
        val buf = CharArray(1 shl 14)
        while (true) {
            val n = r.read(buf)
            if (n < 0) break
            sb.append(buf, 0, n)
            if (sb.length > max) throw ImportException(tooLarge)
        }
        return sb.toString()
    }

    private suspend fun emitBank(text: String, emit: suspend (DictEntry) -> Unit) {
        val rows = try { Json.parseToJsonElement(text.removePrefix("\uFEFF")) as? JsonArray } catch (e: Exception) {
            throw ImportException("Invalid Yomitan term bank: ${e.message?.take(120)}")
        } ?: throw ImportException("Invalid Yomitan term bank")
        for (row in rows) {
            val r = row as? JsonArray ?: continue
            val term = (r.getOrNull(0) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: continue
            val reading = (r.getOrNull(1) as? JsonPrimitive)?.contentOrNull.orEmpty()
            val glossary = r.getOrNull(5) as? JsonArray ?: continue
            val items = glossary.map { glossaryHtml(it) }.filter { it.isNotEmpty() }
            if (items.isEmpty()) continue
            val sb = StringBuilder()
            if (reading.isNotBlank() && reading != term) sb.append("<i>").append(escape(reading)).append("</i><br>")
            sb.append("<ol>")
            items.forEach { sb.append("<li>").append(it).append("</li>") }
            sb.append("</ol>")
            emit(DictEntry(term, sanitizeDefinitionHtml(sb.toString()), reading.takeIf { it != term && isKana(it) }))
        }
    }

    /** たべる for 食べる: books write many words in kana alone. Other languages' readings (pinyin, vowelled Arabic) aren't how a word is written. */
    private fun isKana(s: String) = s.isNotEmpty() && s.all {
        it == 'ー' || Character.UnicodeScript.of(it.code).let { u -> u == Character.UnicodeScript.HIRAGANA || u == Character.UnicodeScript.KATAKANA }
    }

    private fun glossaryHtml(g: JsonElement): String = when (g) {
        is JsonPrimitive -> g.contentOrNull?.let(::textToHtml).orEmpty()
        is JsonObject -> when ((g["type"] as? JsonPrimitive)?.contentOrNull) {
            "text" -> (g["text"] as? JsonPrimitive)?.contentOrNull?.let(::textToHtml).orEmpty()
            "structured-content" -> g["content"]?.let { StringBuilder().also { sb -> flatten(it, sb) }.toString() }.orEmpty()
            else -> ""
        }
        else -> ""
    }

    private fun flatten(n: JsonElement, out: StringBuilder, depth: Int = 0) {
        if (depth > MAX_DEPTH) return
        when (n) {
            is JsonPrimitive -> n.contentOrNull?.let { out.append(textToHtml(it)) }
            is JsonArray -> n.forEach { flatten(it, out, depth + 1) }
            is JsonObject -> {
                val tag = (n["tag"] as? JsonPrimitive)?.contentOrNull
                when {
                    tag == "img" -> {}
                    tag == "br" -> out.append("<br>")
                    tag in KEEP_TAGS -> { out.append('<').append(tag).append('>'); n["content"]?.let { flatten(it, out, depth + 1) }; out.append("</").append(tag).append('>') }
                    else -> n["content"]?.let { flatten(it, out, depth + 1) }
                }
            }
        }
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private companion object {
        const val MAX_INDEX_CHARS = 1024 * 1024
        const val MAX_DEPTH = 100
        val KEEP_TAGS = setOf("ul", "ol", "li", "div", "span", "ruby", "rt", "table", "tr", "td", "th", "i", "b")
    }
}

/** A bank is held as a String (2 bytes a char) and then as a JSON tree, so allow it about 1/16 of the heap. */
private fun defaultMaxBankChars(): Int = minOf(64L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 16 / 2).toInt()
