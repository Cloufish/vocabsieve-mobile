package app.vsmobile.pron

/** One audio recording of a word. [label] is what the chip shows; [ext] is the file extension (no dot). */
data class Pronunciation(val source: String, val label: String, val url: String, val ext: String)

sealed class PronResult {
    data class Found(val list: List<Pronunciation>) : PronResult()
    data object NotFound : PronResult()
    /** [network] is true for IO failures (timeout, no connection): further terms are not worth trying. */
    data class Unavailable(val reason: String, val network: Boolean = false) : PronResult()
}

interface PronunciationSource {
    val name: String
    suspend fun lookup(term: String, lang: String): PronResult
}

const val FORVO_SOURCE = "Forvo"
const val WIKTIONARY_AUDIO_SOURCE = "Wiktionary audio"
/** The pronunciation sources in the order the settings list them. */
val PRON_SOURCE_NAMES = listOf(FORVO_SOURCE, WIKTIONARY_AUDIO_SOURCE)

internal fun encodeComponent(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
