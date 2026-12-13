package app.vsmobile.dict

import app.vsmobile.lang.LemmaPolicy

enum class DisplayMode(val label: String) {
    RAW("Raw"), PLAINTEXT("Plain text"), MARKDOWN("Markdown"), MARKDOWN_HTML("Markdown-HTML"), HTML("HTML"),
}

/** How one source's definitions are shown and stored. A null [policy] means "use the Sources tab policy". */
data class DictProcessing(
    val policy: LemmaPolicy? = null,
    val mode: DisplayMode = DisplayMode.MARKDOWN_HTML,
    val skipTop: Int = 0,
    val collapseNewlines: Int = 0,
    /** Stored only; has no effect (desktop does not implement it either). */
    val cleanHtml: Boolean = false,
)

private val BR = Regex("<br\\s*/?>|\\r\\n|\\n|\\r", RegexOption.IGNORE_CASE)
private val HEADING = Regex("^#{1,3} +(.*)$")
private val BULLET = Regex("^[-*] +(.*)$")
// Delimiters must open at a boundary, close before one, hug their content, and the content may not contain the delimiter.
private val BOLD = Regex("(?<!\\p{L}|\\p{N}|\\*)\\*\\*(?!\\s)([^*]+?)(?<!\\s)\\*\\*(?!\\p{L}|\\p{N}|\\*)")
private val ITALIC_STAR = Regex("(?<!\\p{L}|\\p{N}|\\*)\\*(?![\\s*])([^*]*?[^\\s*])\\*(?!\\p{L}|\\p{N}|\\*)")
private val ITALIC_UNDERSCORE = Regex("(?<!\\p{L}|\\p{N}|_)_(?![\\s_])([^_]*?[^\\s_])_(?!\\p{L}|\\p{N}|_)")
private val HTML_TAG = Regex("<[^>]*>")

private fun inlineText(s: String): String =
    ITALIC_UNDERSCORE.replace(ITALIC_STAR.replace(BOLD.replace(s) { "<b>${it.groupValues[1]}</b>" }) { "<i>${it.groupValues[1]}</i>" }) {
        "<i>${it.groupValues[1]}</i>"
    }

/** Inline Markdown on the text between tags only; tags (and their attributes) are left alone. */
private fun inlineMarkdown(s: String): String {
    val sb = StringBuilder()
    var last = 0
    for (m in HTML_TAG.findAll(s)) {
        sb.append(inlineText(s.substring(last, m.range.first))).append(m.value)
        last = m.range.last + 1
    }
    return sb.append(inlineText(s.substring(last))).toString()
}

private fun markdownLine(line: String): String {
    HEADING.matchEntire(line)?.let { return "<b>${inlineMarkdown(it.groupValues[1])}</b>" }
    BULLET.matchEntire(line)?.let { return "• " + inlineMarkdown(it.groupValues[1]) }
    return inlineMarkdown(line)
}

/**
 * [html] shown per [p]. Without skip/collapse and in an HTML-keeping mode the line structure is left exactly as it came (only
 * the mode transform applies). Otherwise lines are split on `<br>`/newlines, trimmed, collapsed, rendered and re-joined with `<br>`.
 */
fun processDefinition(html: String, p: DictProcessing): String {
    if (p.skipTop <= 0 && p.collapseNewlines <= 0) {
        if (p.mode == DisplayMode.HTML) return html
        if (p.mode == DisplayMode.MARKDOWN_HTML) return mapLines(html, ::markdownLine)
    }
    var lines = html.split(BR)
    if (p.skipTop > 0) {
        var seen = 0
        val cut = lines.indexOfFirst { if (it.isNotBlank()) seen++ else false; seen == p.skipTop && it.isNotBlank() }
        lines = if (cut < 0) emptyList() else lines.drop(cut + 1).dropWhile { it.isBlank() }
    }
    if (p.collapseNewlines > 0) {
        val out = ArrayList<String>()
        var i = 0
        while (i < lines.size) {
            if (lines[i].isNotBlank()) { out += lines[i]; i++; continue }
            var j = i
            while (j < lines.size && lines[j].isBlank()) j++
            val inner = i > 0 && j < lines.size
            val breaks = (j - i) + if (inner) 1 else 0
            val keep = minOf(breaks, p.collapseNewlines) - if (inner) 1 else 0
            repeat(keep.coerceAtLeast(0)) { out += "" }
            i = j
        }
        lines = out
    }
    return lines.joinToString("<br>") { line ->
        when (p.mode) {
            DisplayMode.HTML -> line
            DisplayMode.MARKDOWN_HTML -> markdownLine(line)
            DisplayMode.MARKDOWN -> markdownLine(escapeHtml(line))
            DisplayMode.PLAINTEXT -> escapeHtml(htmlToPlain(line)).replace("\n", "<br>")
            DisplayMode.RAW -> escapeHtml(line)
        }
    }
}

/** [transform] applied to each line of [s]; the `<br>`/newline separators are kept exactly as they were. */
private fun mapLines(s: String, transform: (String) -> String): String {
    val sb = StringBuilder()
    var last = 0
    for (m in BR.findAll(s)) {
        sb.append(transform(s.substring(last, m.range.first))).append(m.value)
        last = m.range.last + 1
    }
    return sb.append(transform(s.substring(last))).toString()
}
