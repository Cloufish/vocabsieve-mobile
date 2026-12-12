package app.vsmobile.dict.local

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream

private fun parseCsv(name: String, bytes: ByteArray): Pair<List<DictEntry>, ParsedInfo> = runBlocking {
    val out = mutableListOf<DictEntry>()
    val info = CsvDictParser().parse(mapOf(name to { ByteArrayInputStream(bytes) })) { out += it }
    out to info
}

private fun parseCsv(name: String, s: String) = parseCsv(name, s.toByteArray())

class CsvDictParserTest {
    @Test fun quotedFieldWithDelimiterAndNewline() {
        val (e, info) = parseCsv("words.csv", "Haus,\"a house, home\nline two \"\"q\"\"\",ignored\r\nBaum,tree\r\n")
        assertEquals(listOf(DictEntry("Haus", "a house, home<br>line two \"q\""), DictEntry("Baum", "tree")), e)
        assertEquals("words", info.suggestedName)
    }

    @Test fun bomSkipped() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Haus,house\n".toByteArray()
        assertEquals(DictEntry("Haus", "house"), parseCsv("w.csv", bytes).first.single())
    }

    @Test fun tsvDetectedByExtension() {
        val (e, _) = parseCsv("w.tsv", "Haus\thouse, home\nBaum\ttree\n")
        assertEquals(listOf(DictEntry("Haus", "house, home"), DictEntry("Baum", "tree")), e)
    }

    @Test fun txtDetectsTabFromFirstLine() {
        val (e, _) = parseCsv("w.txt", "Haus\ta, b\nBaum\ttree")
        assertEquals(listOf(DictEntry("Haus", "a, b"), DictEntry("Baum", "tree")), e)
    }

    @Test fun oneColumnRowSkippedAndHtmlEscaped() {
        val (e, _) = parseCsv("w.csv", "lonely\n\nHaus,a < b\n")
        assertEquals(listOf(DictEntry("Haus", "a &lt; b")), e)
    }

    @Test fun lastRowWithoutNewline() {
        assertEquals(1, parseCsv("w.csv", "a,b").first.size)
    }

    @Test fun unterminatedQuoteFailsInsteadOfExhaustingMemory() {
        val sb = StringBuilder("Haus\t\"hello\n")
        repeat(40_000) { sb.append("line number ").append(it).append(" of the rest of the file\n") }
        try {
            parseCsv("w.tsv", sb.toString())
            org.junit.Assert.fail()
        } catch (e: ImportException) {
            assertEquals("CSV: unterminated quoted field near line 1", e.message)
        }
    }

    @Test fun uppercaseExtensionAccepted() {
        assertEquals(1, parseCsv("W.CSV", "a,b").first.size)
    }
}
