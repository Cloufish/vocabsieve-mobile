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
