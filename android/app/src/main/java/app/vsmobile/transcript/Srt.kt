package app.vsmobile.transcript

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

data class Cue(val startMs: Long, val endMs: Long, val text: String, val maybePartial: Boolean)

sealed interface SrtResult {
    data class Parsed(val cues: List<Cue>) : SrtResult
    data object Unreadable : SrtResult
}

private val TIMING = Regex(
    """^\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})(?:\s.*)?$"""
)
private val BLOCK_SEPARATOR = Regex("""\n[ \t]*\n""")
private val TAGS = Regex("""<[^>]*>|\{\\[^}]*\}""")
private val WHITESPACE = Regex("""\s+""")
private val CLOSERS = charArrayOf('"', '”', '“', '»', '«', '’', '\'', ')', ']')

/** Decodes as strict UTF-8 (BOM stripped), falling back to windows-1252 on malformed input. */
fun decodeText(bytes: ByteArray): String {
    val text = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: CharacterCodingException) {
        String(bytes, java.nio.charset.Charset.forName("windows-1252"))
    }
    return text.removePrefix("\uFEFF")
}

fun parseSrt(bytes: ByteArray): SrtResult {
    if (bytes.isEmpty()) return SrtResult.Parsed(emptyList())
    val text = decodeText(bytes).replace("\r\n", "\n").replace('\r', '\n')
    val cues = text.split(BLOCK_SEPARATOR).mapNotNull(::parseBlock).sortedBy { it.startMs }
    return if (cues.isEmpty()) SrtResult.Unreadable else SrtResult.Parsed(cues)
}

private fun parseBlock(block: String): Cue? {
    val lines = block.split('\n')
    val timingIndex = lines.indexOfFirst { TIMING.matches(it) }
    if (timingIndex < 0) return null
    val g = TIMING.matchEntire(lines[timingIndex])!!.groupValues
    val start = toMs(g[1], g[2], g[3], g[4])
    val end = toMs(g[5], g[6], g[7], g[8])
    if (end < start) return null
    val text = lines.drop(timingIndex + 1).joinToString(" ")
        .replace(TAGS, "")
        .replace(WHITESPACE, " ")
        .trim()
    if (text.isEmpty()) return null
    return Cue(start, end, text, isMaybePartial(text))
}

private fun toMs(h: String, m: String, s: String, ms: String): Long =
    ((h.toLong() * 60 + m.toLong()) * 60 + s.toLong()) * 1000 + ms.toLong()

private fun isMaybePartial(text: String): Boolean {
    val t = text.trimEnd(*CLOSERS)
    return !(t.endsWith('.') || t.endsWith('!') || t.endsWith('?') || t.endsWith('…'))
}
