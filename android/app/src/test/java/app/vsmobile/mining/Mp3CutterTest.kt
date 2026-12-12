package app.vsmobile.mining

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Mp3CutterTest {
    private val h128 = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64)

    private fun frame(header: ByteArray = h128, size: Int = 417) =
        ByteArray(size).also { header.copyInto(it) }

    private fun frames(n: Int) = ByteArray(0).let { var a = it; repeat(n) { a += frame() }; a }

    private fun scan(b: ByteArray) = scanFrames(ByteArrayInputStream(b))

    @Test fun scanCountsFrames() {
        val f = scan(frames(100))
        assertEquals(100, f.size)
        assertTrue(f.all { it.size == 417 && Math.abs(it.durationUs - 26122) <= 1 })
        assertEquals(417L * 5, f[5].offset)
    }

    @Test fun skipsId3v2() {
        val id3 = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0, 0, 0, 7, 0x68)
        val f = scan(id3 + ByteArray(1000) { 0x11 } + frames(10))
        assertEquals(10, f.size)
        assertEquals(1010L, f[0].offset)
    }

    @Test fun skipsXingFrame() {
        val x = frame().also { "Xing".toByteArray().copyInto(it, 36) }
        val f = scan(x + frames(10))
        assertEquals(10, f.size)
        assertEquals(417L, f[0].offset)
    }

    @Test fun skipsInfoAndVbriFrames() {
        val info = frame().also { "Info".toByteArray().copyInto(it, 36) }
        assertEquals(3, scan(info + frames(3)).size)
        val vbri = frame().also { "VBRI".toByteArray().copyInto(it, 36) }
        assertEquals(3, scan(vbri + frames(3)).size)
    }

    @Test fun xingOffsetForMpeg2Mono() {
        // MPEG-2 L3 22.05kHz 64kbps mono: FF F3 80 C4 ; size 72*64000/22050 = 208
        val h = byteArrayOf(0xFF.toByte(), 0xF3.toByte(), 0x80.toByte(), 0xC4.toByte())
        val x = frame(h, 208).also { "Xing".toByteArray().copyInto(it, 13) }
        val plain = frame(h, 208)
        assertEquals(4, scan(x + plain + plain + plain + plain).size)
    }

    @Test fun resyncsAfterGarbage() {
        val f = scan(frames(5) + ByteArray(7) { 0x22 } + frames(5))
        assertEquals(10, f.size)
        assertEquals(417L * 5 + 7, f[5].offset)
    }

    @Test fun rejectsFalseSyncInGarbage() {
        // a lone valid-looking header followed by junk must not become a frame
        val fake = h128 + ByteArray(600) { 0x33 }
        val f = scan(frames(3) + ByteArray(7) { 0x22 } + fake + frames(3))
        assertEquals(6, f.size)
    }

    @Test fun id3v1TrailerIsNotAFrame() {
        val tag = ByteArray(128).also { "TAG".toByteArray().copyInto(it) }
        assertEquals(10, scan(frames(10) + tag).size)
    }

    @Test fun truncatedLastFrameDropped() {
        assertEquals(4, scan(frames(4) + frame().copyOf(200)).size)
    }

    @Test fun freeFormatAndBadBitrateAreInvalid() {
        val free = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x00, 0x64) + ByteArray(413)
        val bad = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0xF0.toByte(), 0x64) + ByteArray(413)
        assertEquals(2, scan(free + bad + frames(2)).size)
    }

    @Test fun mpeg2Frame() {
        // FF F3 80 04: MPEG-2 L3, 64 kbps, 22.05 kHz, stereo -> 208 bytes
        val h = byteArrayOf(0xFF.toByte(), 0xF3.toByte(), 0x80.toByte(), 0x04)
        val f = scan(frame(h, 208) + frame(h, 208) + frame(h, 208))
        assertEquals(3, f.size)
        assertEquals(208, f[0].size)
        assertEquals(Math.round(576 * 1e6 / 22050), f[0].durationUs)
    }

    @Test fun cutSelectsOverlappingFrames() {
        val data = ByteArray(0).let { var a = it; repeat(200) { i -> a += frame().also { f -> f[10] = i.toByte() } }; a }
        val out = ByteArrayOutputStream()
        val r = cutClip({ ByteArrayInputStream(data) }, 1000, 2000, out)
        val b = out.toByteArray()
        assertEquals(0, b.size % 417)
        assertEquals(0xFF.toByte(), b[0]); assertEquals(0xFB.toByte(), b[1])
        assertEquals(b.size.toLong(), r.bytes)
        assertTrue(r.actualStartMs <= 1000 && 1000 - r.actualStartMs <= 27)
        assertTrue(r.actualEndMs >= 2000 && r.actualEndMs - 2000 <= 27)
        // contiguous slice of the source
        val first = b[10].toInt() and 0xFF
        assertArrayEquals(data.copyOfRange(first * 417, first * 417 + b.size), b)
    }

    @Test fun cutDropsId3AndXing() {
        val x = frame().also { "Xing".toByteArray().copyInto(it, 36) }
        val id3 = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0, 0, 0, 0, 10) + ByteArray(10)
        val data = id3 + x + frames(50)
        val out = ByteArrayOutputStream()
        val r = cutClip({ ByteArrayInputStream(data) }, 0, 100000, out)
        assertEquals(50L * 417, r.bytes)
        assertEquals(0, r.actualStartMs)
    }

    @Test fun cutBeyondEndWritesNothing() {
        val out = ByteArrayOutputStream()
        val r = cutClip({ ByteArrayInputStream(frames(10)) }, 60000, 61000, out)
        assertEquals(0L, r.bytes)
        assertEquals(0, out.size())
    }

    @Test fun clipWindowClamps() {
        assertEquals(0L to 1000L, clipWindow(100, 900, 250, 1000))
        assertEquals(5250L to 6750L, clipWindow(5000, 7000, 250, null, trimStartMs = 500, trimEndMs = -500))
    }

    @Test fun clipWindowAlwaysStartBeforeEnd() {
        val (s, e) = clipWindow(1000, 1100, 0, 5000, trimStartMs = 500, trimEndMs = -500)
        assertTrue(s < e)
        val (s2, e2) = clipWindow(9000, 9500, 250, 1000)
        assertTrue(s2 < e2 && e2 <= 1000 && s2 >= 0)
    }

    @Test fun clipWindowZeroDurationIsUnbounded() {
        assertEquals(750L to 2250L, clipWindow(1000, 2000, 250, 0))
        val (s, e) = clipWindow(0, 0, 0, -5)
        assertTrue(s < e)
    }

    @Test fun concatenatedMp3sSkipMidFileId3AndXing() {
        val id3 = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0, 0, 0, 0, 10) + ByteArray(10)
        val x = frame().also { "Xing".toByteArray().copyInto(it, 36) }
        assertEquals(10, scan(frames(5) + id3 + x + frames(5)).size)
    }

    @Test fun xingWithCrcAtEitherOffset() {
        // MPEG-1 stereo with protection bit clear: FF FA 90 64
        val h = byteArrayOf(0xFF.toByte(), 0xFA.toByte(), 0x90.toByte(), 0x64)
        for (off in intArrayOf(36, 38)) {
            val x = frame(h).also { "Xing".toByteArray().copyInto(it, off) }
            assertEquals("offset $off", 3, scan(x + frame(h) + frame(h) + frame(h)).size)
        }
    }

    @Test fun cutStopsScanningEarly() {
        val data = frames(10_000)
        var read = 0L
        val counting = object : java.io.ByteArrayInputStream(data) {
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) read += it }
        }
        var opens = 0
        val out = ByteArrayOutputStream()
        val r = cutClip({ if (opens++ == 0) counting else ByteArrayInputStream(data) }, 1000, 2000, out)
        assertTrue(r.bytes > 0)
        assertTrue("read $read of ${data.size}", read < data.size / 10)
    }

    private class ShortReads(data: ByteArray) : java.io.ByteArrayInputStream(data) {
        private var n = 0
        override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(len, 1 + (n++ % 7)))
    }

    @Test fun shortReadsScanAndCut() {
        val data = frames(60) + ByteArray(5) { 0x22 } + frames(60)
        val f = scanFrames(ShortReads(data))
        assertEquals(120, f.size)
        val a = ByteArrayOutputStream(); val b = ByteArrayOutputStream()
        val ra = cutClip({ ShortReads(data) }, 500, 1500, a)
        val rb = cutClip({ ByteArrayInputStream(data) }, 500, 1500, b)
        assertEquals(rb, ra)
        assertArrayEquals(b.toByteArray(), a.toByteArray())
    }
}
