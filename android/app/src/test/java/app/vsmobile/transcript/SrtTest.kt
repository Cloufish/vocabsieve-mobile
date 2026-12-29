package app.vsmobile.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SrtTest {
    @Test fun parsesBasicCrlfFile() {
        val r = parseSrt("1\r\n00:00:01,000 --> 00:00:02,500\r\nIch bin.\r\n\r\n2\r\n00:00:03,000 --> 00:00:04,000\r\nDu auch!\r\n".toByteArray())
        assertEquals(listOf(Cue(1000, 2500, "Ich bin.", false), Cue(3000, 4000, "Du auch!", false)), (r as SrtResult.Parsed).cues)
    }

    @Test fun stripsBomAndAcceptsDotMillisAndNoIndex() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "00:00:01.200 --> 00:00:02.000\nÜber.\n".toByteArray()
        assertEquals(Cue(1200, 2000, "Über.", false), (parseSrt(bytes) as SrtResult.Parsed).cues.single())
    }

    @Test fun fallsBackToWindows1252() {
        val bytes = "1\n00:00:01,000 --> 00:00:02,000\nGrüße.\n".toByteArray(Charsets.ISO_8859_1)
        assertEquals("Grüße.", (parseSrt(bytes) as SrtResult.Parsed).cues.single().text)
    }

    @Test fun joinsMultilineStripsTagsAndFlagsPartial() {
        val c = (parseSrt("1\n00:00:01,000 --> 00:00:02,000\n<i>und dann</i>\n{\\an8}ging er\n".toByteArray()) as SrtResult.Parsed).cues.single()
        assertEquals("und dann ging er", c.text)
        assertTrue(c.maybePartial)
    }

    private fun line(text: String) = (parseSrt("1\n00:00:01,000 --> 00:00:02,000\n$text\n".toByteArray()) as SrtResult.Parsed).cues.single()

    @Test fun chineseAndJapaneseLinesJoinWithoutASpace() {
        assertEquals("昨日学校で食べました。", line("昨日学校で\n食べました。").text)
        assertEquals("한국어 문장입니다.", line("한국어\n문장입니다.").text)
        assertEquals("我用 iPhone 打电话。", line("我用 iPhone\n打电话。").text)
    }

    @Test fun everyScriptsSentenceEndIsRecognised() {
        for (s in listOf("行こう。", "行こう！」", "去哪儿？", "أين الكتاب؟", "Πού είναι;", "Đi đâu?", "가자!")) assertFalse(s, line(s).maybePartial)
        for (s in listOf("行こう", "أين", "Πού είναι,", "Er kam; ging;")) assertTrue(s, line(s).maybePartial)
    }

    @Test fun lettersStoredApartFromTheirAccentsAreComposed() {
        assertEquals("Tiếng Việt.", line(java.text.Normalizer.normalize("Tiếng Việt.", java.text.Normalizer.Form.NFD)).text)
    }

    @Test fun anOldFileIsReadInTheEncodingOfItsLanguage() {
        val lines = mapOf(
            "pl" to "Zażółć gęślą jaźń.", "ru" to "Он пришёл.", "el" to "Πού είναι;", "ar" to "أين الكتاب؟", "vi" to "Tiếng Việt.",
            "ja" to "学校で食べました。", "zh" to "我喜欢学习。", "ko" to "학교에서.", "de" to "Grüße.", "fr" to "Ça va.",
        )
        for ((lang, text) in lines) {
            val cs = legacyCharset(lang)
            // Windows-1258 writes most Vietnamese tones as a mark of their own after the letter.
            val written = if (lang == "vi") "Ti\u00EA\u0301ng Vi\u00EA\u0323t." else text
            val cues = (parseSrt("1\n00:00:01,000 --> 00:00:02,000\n$written\n".toByteArray(cs), cs) as SrtResult.Parsed).cues
            assertEquals(lang, java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC), cues.single().text)
        }
    }

    @Test fun utf16FilesAreRead() {
        val srt = "1\n00:00:01,000 --> 00:00:02,000\n学校。\n"
        for (cs in listOf(Charsets.UTF_16LE, Charsets.UTF_16BE)) {
            assertEquals("学校。", (parseSrt(("\uFEFF" + srt).toByteArray(cs)) as SrtResult.Parsed).cues.single().text)
        }
    }

    @Test fun closingQuoteAfterPeriodIsNotPartial() {
        val c = (parseSrt("1\n00:00:01,000 --> 00:00:02,000\n»Ja.«\n".toByteArray()) as SrtResult.Parsed).cues.single()
        assertEquals("»Ja.«", c.text)
        assertFalse(c.maybePartial)
    }

    @Test fun skipsBrokenBlocksAndSortsByStart() {
        val srt = """
            3
            00:00:09,000 --> 00:00:10,000
            Spät.

            just some text without timing

            4
            00:00:11,000 --> 00:00:12,000
            <i> </i>

            5
            00:00:20,000 --> 00:00:15,000
            Rückwärts.

            1
            00:00:01,000 --> 00:00:02,000 X1:100 X2:200
            Früh.
        """.trimIndent()
        val cues = (parseSrt(srt.toByteArray()) as SrtResult.Parsed).cues
        assertEquals(listOf(Cue(1000, 2000, "Früh.", false), Cue(9000, 10000, "Spät.", false)), cues)
    }

    @Test fun garbageIsUnreadableAndEmptyIsEmpty() {
        assertEquals(SrtResult.Unreadable, parseSrt("hello world".toByteArray()))
        assertEquals(SrtResult.Parsed(emptyList()), parseSrt(ByteArray(0)))
    }

    @Test fun hoursAboveNineAndLongFiles() {
        val c = (parseSrt("10:00:00,001 --> 10:00:01,000\nLang.\n".toByteArray()) as SrtResult.Parsed).cues.single()
        assertEquals(36_000_001L, c.startMs)
        assertEquals(36_001_000L, c.endMs)
    }
}
