package app.vsmobile.transcript

import app.vsmobile.lang.endsWithSentence
import app.vsmobile.lang.joinLines
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.Normalizer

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

/** [bytes] as strict UTF-8 (BOM stripped) or as the UTF-16 its BOM names; null when they are in an older encoding. */
internal fun decodeUnicode(bytes: ByteArray): String? {
    if (bytes.size >= 2 && (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() || bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte())) {
        return String(bytes, Charsets.UTF_16)
    }
    val text = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: CharacterCodingException) {
        return null
    }
    return text.removePrefix("\uFEFF")
}

/** The encoding Windows used for text in [lang] before Unicode: what an old subtitle file that isn't UTF-8 is written in. */
internal fun legacyCharset(lang: String): Charset = Charset.forName(
    when (lang) {
        "pl", "cs", "sk", "hu", "ro", "hr", "sl", "bs", "sq" -> "windows-1250"
        "ru", "uk", "be", "bg", "sr", "mk" -> "windows-1251"
        "el" -> "windows-1253"
        "tr", "az" -> "windows-1254"
        "he", "yi" -> "windows-1255"
        "ar", "fa", "ur" -> "windows-1256"
        "et", "lv", "lt" -> "windows-1257"
        "vi" -> "windows-1258"
        "ja" -> "Shift_JIS"
        "zh" -> "GB18030"
        "ko" -> "EUC-KR"
        else -> "windows-1252"
    },
)

/** The cues in [bytes]; [legacy] is what they are read as when they aren't Unicode. */
fun parseSrt(bytes: ByteArray, legacy: Charset = legacyCharset("en")): SrtResult {
    if (bytes.isEmpty()) return SrtResult.Parsed(emptyList())
    return parseSrt(decodeUnicode(bytes) ?: String(bytes, legacy))
}

internal fun parseSrt(srt: String): SrtResult {
    // Composed (é as one character): dictionaries write it that way.
    val text = Normalizer.normalize(srt, Normalizer.Form.NFC).replace("\r\n", "\n").replace('\r', '\n')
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
    val text = joinLines(lines.drop(timingIndex + 1).joinToString("\n").replace(TAGS, "").split('\n')).replace(WHITESPACE, " ").trim()
    if (text.isEmpty()) return null
    return Cue(start, end, text, maybePartial = !endsWithSentence(text))
}

private fun toMs(h: String, m: String, s: String, ms: String): Long =
    ((h.toLong() * 60 + m.toLong()) * 60 + s.toLong()) * 1000 + ms.toLong()
