package app.vsmobile.dict.local

import app.vsmobile.dict.sanitizeDefinitionHtml
import java.io.BufferedReader
import java.io.InputStreamReader

/** `.csv`, `.tsv` and `.txt`: column 1 is the headword, column 2 the definition (plain text). RFC 4180 quoting. */
class CsvDictParser : DictionaryParser {
    override val format = "csv"

    override suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo {
        val name = files.keys.firstOrNull { n -> listOf(".csv", ".tsv", ".txt").any { n.endsWith(it, ignoreCase = true) } }
            ?: throw ImportException("Expected a .csv, .tsv or .txt file")
        files.getValue(name)().use { stream ->
            val r = BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 1 shl 16)
            r.mark(1 shl 16)
            if (r.read() != 0xFEFF) r.reset()
            r.mark(1 shl 16)
            val delim = if (name.endsWith(".tsv", ignoreCase = true)) '\t' else detectDelimiter(r)
            r.reset()

            val fields = ArrayList<String>(4)
            val sb = StringBuilder()
            var inQuotes = false
            var wasQuoted = false

            suspend fun endRow() {
                fields += sb.toString(); sb.setLength(0); wasQuoted = false
                if (fields.size >= 2 && fields[0].isNotBlank()) {
                    emit(DictEntry(fields[0], sanitizeDefinitionHtml(textToHtml(fields[1]))))
                }
                fields.clear()
            }

            var pendingQuote = false // inside quotes, just saw a '"'
            var line = 1
            var quoteLine = 1
            while (true) {
                val c = r.read()
                if (c < 0) break
                val ch = c.toChar()
                if (ch == '\n') line++
                if (pendingQuote) {
                    pendingQuote = false
                    if (ch == '"') { sb.append('"'); continue }
                    inQuotes = false
                }
                when {
                    inQuotes -> if (ch == '"') pendingQuote = true else {
                        sb.append(ch)
                        if (sb.length > MAX_FIELD_CHARS) throw ImportException("CSV: unterminated quoted field near line $quoteLine")
                    }
                    ch == '"' && sb.isEmpty() && !wasQuoted -> { inQuotes = true; wasQuoted = true; quoteLine = line }
                    ch == delim -> { fields += sb.toString(); sb.setLength(0); wasQuoted = false }
                    ch == '\n' -> endRow()
                    ch == '\r' -> {}
                    else -> sb.append(ch)
                }
            }
            if (sb.isNotEmpty() || fields.isNotEmpty()) endRow()
        }
        return ParsedInfo(fileBaseName(name))
    }

    private companion object { const val MAX_FIELD_CHARS = 1 shl 20 }

    private fun detectDelimiter(r: BufferedReader): Char {
        var n = 0
        while (n++ < (1 shl 15)) {
            when (r.read()) {
                -1, '\n'.code -> return ','
                '\t'.code -> return '\t'
            }
        }
        return ','
    }
}
