package app.vsmobile.dict.download

import app.vsmobile.freq.HttpStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.util.Locale

/** A dictionary that can be downloaded and then imported like a picked file. */
data class DownloadableDict(
    val title: String,
    val source: String,
    val url: String,
    val fileName: String,
    val sizeBytes: Long?,
    val note: String = "",
)

/** What a catalog query found; [errors] name the sources that could not be reached. */
data class CatalogResult(val dicts: List<DownloadableDict>, val errors: List<String>)

const val WTY_SOURCE = "Wiktionary (wty)"
const val FREEDICT_SOURCE = "FreeDict"

private const val WTY_TREE = "https://huggingface.co/api/datasets/daxida/wty-release/tree/main/latest/dict"
private const val WTY_FILES = "https://huggingface.co/datasets/daxida/wty-release/resolve/main"
private const val FREEDICT_DB = "https://freedict.org/freedict-database.json"
private const val TIMEOUT_MS = 20_000
private const val MAX_LISTING_BYTES = 8L * 1024 * 1024

/** Lists free dictionaries for a language pair: Wiktionary-based Yomitan files and FreeDict StarDict files. */
class DictionaryCatalog(private val http: HttpStream) {
    // The listings are read as they arrive, so the whole query runs off the main thread.
    suspend fun find(lang: String, translateTo: String): CatalogResult = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val pairs = listOf(lang to translateTo, lang to lang).distinct()
        val wty = pairs.map { (s, t) -> async { attempt(WTY_SOURCE) { parseWty(get("$WTY_TREE/$s/$t"), s, t) } } }
        val freeDict = async { attempt(FREEDICT_SOURCE) { parseFreeDict(get(FREEDICT_DB), iso3(lang), iso3(translateTo)) } }
        val all = wty.map { it.await() } + freeDict.await()
        CatalogResult(
            all.flatMap { it.getOrNull().orEmpty() },
            all.mapNotNull { r -> r.exceptionOrNull()?.message }.distinct(),
        )
    }

    private suspend fun attempt(source: String, block: suspend () -> List<DownloadableDict>): Result<List<DownloadableDict>> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: NotFound) {
        Result.success(emptyList())
    } catch (e: Exception) {
        Result.failure(IOException("$source unreachable: ${e.message ?: e.javaClass.simpleName}"))
    }

    private class NotFound : IOException()

    private suspend fun get(url: String): String {
        val r = http.open(url, TIMEOUT_MS)
        r.use {
            if (r.code == 404) throw NotFound()
            if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
            val bytes = r.body.readNBytesCompat(MAX_LISTING_BYTES)
            return String(bytes, Charsets.UTF_8)
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** FreeDict names pairs by ISO 639-3 ("deu-eng"). */
        fun iso3(code: String): String = try { Locale.forLanguageTag(code).isO3Language } catch (e: Exception) { code }

        /** Yomitan files at the top of a wty pair folder (the `mdict/` copies are skipped). */
        internal fun parseWty(text: String, src: String, tgt: String): List<DownloadableDict> {
            val items = json.parseToJsonElement(text) as? JsonArray ?: return emptyList()
            val pair = "$src→$tgt"
            return items.mapNotNull { it as? JsonObject }
                .filter { it.str("type") == "file" }
                .mapNotNull { o ->
                    val path = o.str("path") ?: return@mapNotNull null
                    val name = path.substringAfterLast('/')
                    if (!name.endsWith(".zip") || path.removeSuffix(name).trimEnd('/').endsWith("mdict")) return@mapNotNull null
                    val kind = when {
                        name.endsWith("-gloss.zip") -> "short glosses"
                        name.endsWith("-ipa.zip") -> "pronunciation (IPA)"
                        else -> "full entries"
                    }
                    DownloadableDict(
                        title = "Wiktionary $pair, $kind",
                        source = WTY_SOURCE,
                        url = "$WTY_FILES/$path",
                        fileName = name,
                        sizeBytes = o["size"]?.jsonPrimitive?.longOrNull,
                        note = "Yomitan · CC BY-SA (Wiktionary)",
                    )
                }
                .sortedBy { listOf("full entries", "short glosses", "pronunciation (IPA)").indexOf(it.title.substringAfterLast(", ")) }
        }

        /** The StarDict release of the "src-tgt" FreeDict dictionary, if any. */
        internal fun parseFreeDict(text: String, src3: String, tgt3: String): List<DownloadableDict> {
            val items = json.parseToJsonElement(text) as? JsonArray ?: return emptyList()
            return items.mapNotNull { it as? JsonObject }
                .filter { it.str("name") == "$src3-$tgt3" }
                .mapNotNull { d ->
                    val release = d["releases"]?.jsonArray?.mapNotNull { it as? JsonObject }
                        ?.firstOrNull { it.str("platform") == "stardict" } ?: return@mapNotNull null
                    val url = release.str("URL") ?: return@mapNotNull null
                    if (!url.startsWith("https://")) return@mapNotNull null
                    DownloadableDict(
                        title = "FreeDict ${d.str("name")} ${release.str("version") ?: d.str("edition").orEmpty()}".trim(),
                        source = FREEDICT_SOURCE,
                        url = url,
                        fileName = url.substringAfterLast('/'),
                        sizeBytes = release.str("size")?.toLongOrNull(),
                        note = listOfNotNull("StarDict", d.str("headwords")?.let { "$it headwords" }, "GPL").joinToString(" · "),
                    )
                }
        }

        private fun JsonObject.str(key: String): String? = (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
    }
}

/** Reads at most [limit] bytes; more is an error (a listing never is that big). */
internal fun java.io.InputStream.readNBytesCompat(limit: Long): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val n = read(buf)
        if (n < 0) break
        total += n
        if (total > limit) throw IOException("Response too large")
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}
