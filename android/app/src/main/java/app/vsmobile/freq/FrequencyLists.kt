package app.vsmobile.freq

import androidx.room.withTransaction
import app.vsmobile.data.AppDatabase
import app.vsmobile.data.FreqList
import app.vsmobile.data.FreqWord
import app.vsmobile.dict.SOURCE_TIMEOUT_MS
import app.vsmobile.lang.languageInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

const val NOT_A_LIST_MESSAGE = "Not a frequency list"
const val NO_DOWNLOAD_MESSAGE = "No list to download for this language; import one"

private const val BATCH = 5_000
private val SEPARATORS = Regex("[\t,; ]+")

/**
 * Words of a frequency list in rank order: the first field of each line (split on TAB, comma, semicolon or space), or
 * the second one in `rank word` files. Blank and `#` lines are skipped, a BOM and quotes are stripped, words are
 * lowercased with [Locale.ROOT] and a repeated word keeps its first rank.
 */
fun parseFrequencyList(lines: Sequence<String>): Sequence<String> = sequence {
    val seen = HashSet<String>()
    for (raw in lines) {
        val line = raw.removePrefix("\uFEFF").trim()
        if (line.isEmpty() || line.startsWith("#")) continue
        val fields = line.split(SEPARATORS).map { it.trim('"', '\'') }.filter { it.isNotEmpty() }
        var word = fields.firstOrNull() ?: continue
        val second = fields.getOrNull(1)
        if (word.all { it.isDigit() } && second != null && !second.all { it.isDigit() }) word = second
        if (seen.add(word.lowercase(Locale.ROOT))) yield(word.lowercase(Locale.ROOT))
    }
}

class StreamResponse(val code: Int, val body: InputStream, private val onClose: () -> Unit = {}) : Closeable {
    override fun close() {
        try { body.close() } finally { onClose() }
    }
}

/** Streaming GET: the body is read as it arrives rather than held in memory. */
interface HttpStream {
    /** Non-2xx statuses are returned, not thrown (the body is then empty). Throws [IOException] on connection failure. */
    suspend fun open(url: String, timeoutMs: Int): StreamResponse
}

class HttpUrlStream : HttpStream {
    override suspend fun open(url: String, timeoutMs: Int): StreamResponse = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as? HttpURLConnection ?: throw IOException("Unsupported URL scheme: $url")
        try {
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.setRequestProperty("User-Agent", "VocabSieveMobile/0.6")
            val code = conn.responseCode
            if (code in 200..299) StreamResponse(code, conn.inputStream) { conn.disconnect() }
            else { conn.disconnect(); StreamResponse(code, InputStream.nullInputStream()) }
        } catch (e: Exception) {
            conn.disconnect()
            throw e
        }
    }
}

class FrequencyLists(private val db: AppDatabase, private val http: HttpStream) {
    private val dao = db.freqDao()

    fun lists(): Flow<List<FreqList>> = dao.observeLists()

    /**
     * Reads a text file from [open] into a list called [name] (replacing one of that name). Fails with
     * [NOT_A_LIST_MESSAGE], leaving the previous list and no new rows, on no words or on mostly binary content.
     */
    suspend fun import(name: String, lang: String, open: () -> InputStream): Result<Int> = try {
        Result.success(withContext(Dispatchers.IO) { open().use { importStream(name, lang, it) } })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private suspend fun importStream(name: String, lang: String, input: InputStream): Int {
        var total = 0
        var bad = 0
        val reader = input.bufferedReader(Charsets.UTF_8)
        val counted = reader.lineSequence().map { line ->
            total++
            if (line.indexOf('\u0000') >= 0 || line.indexOf('\uFFFD') >= 0) bad++
            line
        }
        return db.withTransaction {
            dao.deleteByName(name)
            val id = dao.insertList(FreqList(name = name, lang = lang, words = 0))
            var rank = 0
            val batch = ArrayList<FreqWord>(BATCH)
            for (word in parseFrequencyList(counted)) {
                batch += FreqWord(id, word, ++rank)
                if (batch.size == BATCH) { dao.insertWords(batch); batch.clear() }
            }
            if (batch.isNotEmpty()) dao.insertWords(batch)
            if (rank == 0 || bad * 10 > total) throw IOException(NOT_A_LIST_MESSAGE) // rolls the transaction back
            dao.setWordCount(id, rank)
            rank
        }
    }

    suspend fun download(lang: String): Result<Int> {
        val code = if (lang == "zh") "zh_cn" else lang
        val url = "https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/$code/${code}_50k.txt"
        return try {
            val response = http.open(url, SOURCE_TIMEOUT_MS)
            response.use { r ->
                if (r.code == 404) return Result.failure(IOException(NO_DOWNLOAD_MESSAGE))
                if (r.code !in 200..299) return Result.failure(IOException("Download failed (HTTP ${r.code})"))
                import("${languageInfo(lang).englishName} (FrequencyWords)", lang) { r.body }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun delete(id: Long) = dao.deleteList(id)

    /**
     * The rank of [word] in the list called [listName]: the best rank of [lemmas] when [lemmatizeFirst] is set and any
     * is ranked, otherwise the word's own; null when it is not in the list.
     */
    suspend fun rank(listName: String, word: String, lemmas: List<String>, lemmatizeFirst: Boolean): Int? {
        if (lemmatizeFirst && lemmas.isNotEmpty()) {
            dao.bestRank(listName, lemmas.map { it.lowercase(Locale.ROOT) })?.let { return it }
        }
        return dao.bestRank(listName, listOf(word.lowercase(Locale.ROOT)))
    }
}
