package app.vsmobile.dict.local

import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.Charset
import java.util.zip.GZIPInputStream

/**
 * Lingvo DSL (`.dsl`, `.dsl.dz`), read line by line from a decoding reader.
 *
 * Output HTML is built only from escaped text and the fixed tags below, so it is already safe; it deliberately
 * skips `sanitizeDefinitionHtml`, which would strip the `style` attribute used for `[mN]` indentation.
 */
class DslParser : DictionaryParser {
    override val format = "dsl"

    override suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo {
        val name = files.keys.firstOrNull { it.endsWith(".dsl", ignoreCase = true) || it.endsWith(".dsl.dz", ignoreCase = true) }
            ?: throw ImportException("Expected a .dsl file")
        var dictName: String? = null
        files.getValue(name)().use { raw ->
            val gz = name.endsWith(".dz", ignoreCase = true)
            val bytes = BufferedInputStream(if (gz) GZIPInputStream(raw, 1 shl 16) else raw, 1 shl 16)
            val reader = BufferedReader(InputStreamReader(bytes, detectCharset(bytes)), 1 shl 16)

            val headwords = ArrayList<String>()
            val body = ArrayList<String>()
            var subWord: String? = null
            val subBody = ArrayList<String>()

            suspend fun finishSub() {
                val w = subWord ?: return
                renderBody(subBody)?.let { emit(DictEntry(w, it)) }
                subWord = null
                subBody.clear()
            }
            suspend fun finishCard() {
                finishSub()
                if (headwords.isNotEmpty()) renderBody(body)?.let { html -> headwords.forEach { emit(DictEntry(it, html)) } }
                headwords.clear()
                body.clear()
            }

            var first = true
            while (true) {
                var line = reader.readLine() ?: break
                if (first) { line = line.removePrefix("\uFEFF"); first = false }
                if (line.isBlank()) continue
                val trimmed = line.trim()
                if (headwords.isEmpty() && line.startsWith("#")) {
                    if (line.startsWith("#NAME", ignoreCase = true)) {
                        dictName = line.substring(5).trim().removeSurrounding("\"").trim().ifBlank { null }
                    }
                    continue
                }
                if (headwords.isNotEmpty() && (trimmed == "@" || trimmed.startsWith("@ "))) {
                    finishSub()
                    if (trimmed != "@") subWord = unescapeHeadword(trimmed.substring(2))
                    continue
                }
                if (line[0] == ' ' || line[0] == '\t') {
                    if (headwords.isEmpty()) continue
                    if (subWord != null) subBody += trimmed else body += trimmed
                } else {
                    if (body.isNotEmpty() || subWord != null) finishCard()
                    headwords += unescapeHeadword(trimmed)
                }
            }
            finishCard()
        }
        return ParsedInfo(dictName ?: fileBaseName(name.replace(Regex("\\.dz$", RegexOption.IGNORE_CASE), "")))
    }

    /** BOM first (UTF-16LE/BE, UTF-8), then UTF-16LE if every second byte of the first 200 is 0, else UTF-8. Consumes the BOM. */
    internal fun detectCharset(s: BufferedInputStream): Charset {
        s.mark(256)
        val head = ByteArray(200)
        var n = 0
        while (n < head.size) { val r = s.read(head, n, head.size - n); if (r < 0) break; n += r }
        s.reset()
        fun b(i: Int) = head[i].toInt() and 0xFF
        fun skip(k: Int) { var left = k; while (left > 0) { left -= s.skip(left.toLong()).toInt().coerceAtLeast(1) } }
        return when {
            n >= 2 && b(0) == 0xFF && b(1) == 0xFE -> { skip(2); Charsets.UTF_16LE }
            n >= 2 && b(0) == 0xFE && b(1) == 0xFF -> { skip(2); Charsets.UTF_16BE }
            n >= 3 && b(0) == 0xEF && b(1) == 0xBB && b(2) == 0xBF -> { skip(3); Charsets.UTF_8 }
            n >= 2 && (1 until n step 2).all { head[it].toInt() == 0 } -> Charsets.UTF_16LE
            else -> Charsets.UTF_8
        }
    }

    private fun unescapeHeadword(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '\\' && i + 1 < s.length -> { sb.append(s[i + 1]); i++ }
                c == '{' || c == '}' -> {}
                else -> sb.append(c)
            }
            i++
        }
        return sb.toString().trim()
    }

    /** Converts body lines to HTML, joined with `<br>`; null when nothing visible remains. */
    private fun renderBody(lines: List<String>): String? {
        if (lines.isEmpty()) return null
        val out = StringBuilder()
        val open = ArrayList<Pair<String, String>>() // dsl tag name to html closing text
        var firstLine = true
        for (line in lines) {
            val before = out.length
            if (!firstLine) out.append("<br>")
            val lineStart = out.length
            convertLine(line, out, open)
            if (out.length == lineStart) out.setLength(before) // line produced nothing
            else firstLine = false
        }
        for (i in open.indices.reversed()) out.append(open[i].second)
        return out.toString().takeIf { it.isNotEmpty() }
    }

    private fun convertLine(s: String, out: StringBuilder, open: MutableList<Pair<String, String>>) {
        var i = 0
        fun closeTag(name: String) {
            val idx = open.indexOfLast { it.first == name }
            if (idx < 0) return
            while (open.size > idx) out.append(open.removeAt(open.size - 1).second)
        }
        fun openTag(name: String, html: String, close: String) { out.append(html); open += name to close }
        while (i < s.length) {
            val c = s[i]
            when {
                c == '\\' && i + 1 < s.length -> { appendEscaped(out, s[i + 1]); i += 2 }
                c == '{' && s.startsWith("{{", i) -> {
                    val end = s.indexOf("}}", i + 2)
                    i = if (end < 0) s.length else end + 2
                }
                c == '<' && s.startsWith("<<", i) -> { openTag("<<", "<u>", "</u>"); i += 2 }
                c == '>' && s.startsWith(">>", i) && open.any { it.first == "<<" } -> { closeTag("<<"); i += 2 }
                c == '[' -> {
                    val end = s.indexOf(']', i + 1)
                    if (end < 0) { out.append('['); i++; continue }
                    val tag = s.substring(i + 1, end).trim()
                    i = end + 1
                    if (tag.startsWith("/")) {
                        closeTag(tag.substring(1).trim().lowercase().substringBefore(' ').let { if (it.startsWith("m") && it.length > 1 && it[1].isDigit()) "m" else it })
                        continue
                    }
                    val tname = tag.substringBefore(' ').lowercase()
                    val arg = tag.substringAfter(' ', "").trim()
                    when {
                        tname == "s" -> {
                            val close = s.indexOf("[/s]", i, ignoreCase = true)
                            i = if (close < 0) s.length else close + 4
                        }
                        tname == "b" -> openTag("b", "<b>", "</b>")
                        tname == "i" || tname == "p" || tname == "com" || tname == "ex" -> openTag(tname, "<i>", "</i>")
                        tname == "u" || tname == "ref" -> openTag(tname, "<u>", "</u>")
                        tname == "sup" || tname == "sub" -> openTag(tname, "<$tname>", "</$tname>")
                        tname == "c" -> {
                            val color = arg.takeIf { Regex("[A-Za-z0-9#]{1,20}").matches(it) } ?: "green"
                            openTag("c", "<font color=\"$color\">", "</font>")
                        }
                        tname == "m" -> openTag("m", "<div>", "</div>")
                        tname.length == 2 && tname[0] == 'm' && tname[1] in '1'..'9' ->
                            openTag("m", "<div style=\"margin-left:${tname[1]}em\">", "</div>")
                        else -> open += tname to "" // trn, !trs, url, lang, *, unknown: dropped, text kept
                    }
                }
                else -> { appendEscaped(out, c); i++ }
            }
        }
    }

    private fun appendEscaped(out: StringBuilder, c: Char) {
        when (c) {
            '&' -> out.append("&amp;")
            '<' -> out.append("&lt;")
            '>' -> out.append("&gt;")
            else -> out.append(c)
        }
    }
}
