package app.vsmobile.dict.local

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

private fun bytes(vararg v: Any): ByteArray = v.flatMap { x ->
    when (x) {
        is Int -> listOf(x.toByte())
        is String -> x.toByteArray().toList()
        is ByteArray -> x.toList()
        else -> error("bad")
    }
}.toByteArray()

private const val EOS_1 = 0x11 // end-of-stream marker: 0x11 0x00 0x00

class LzoTest {
    private fun dec(src: ByteArray, size: Int) = Lzo1x.decompress(src, 0, src.size, size)

    @Test fun literalOnlyFirstByteForm() {
        // First byte > 17: (byte - 17) literals follow.
        val src = bytes(17 + 5, "Hallo", EOS_1, 0, 0)
        assertArrayEquals("Hallo".toByteArray(), dec(src, 5))
    }

    @Test fun m3MatchCopiesOverlappingBackReference() {
        // "abcd", then M3 (0x20 | len-2) len 8 at distance 4 (offset bytes = (4-1)<<2, LE).
        val src = bytes(17 + 4, "abcd", 0x20 or 6, 0x0C, 0x00, EOS_1, 0, 0)
        assertEquals("abcdabcdabcd", String(dec(src, 12)))
    }

    @Test fun m2MatchWithTrailingLiteralsThenM1() {
        // "abcd"; M2 len 4 dist 4 with 2 trailing literals "xy"; then (state 2) M1 two-byte match at distance 2.
        val m2 = (3 shl 5) or (3 shl 2) or 2 // len = (t>>5)+1, dist-1 low bits = 3, 2 trailing literals
        val src = bytes(17 + 4, "abcd", m2, 0x00, "xy", 1 shl 2, 0x00, EOS_1, 0, 0)
        assertEquals("abcdabcdxyxy", String(dec(src, 12)))
    }

    @Test fun m3AfterLiteralRunWithStateFourUsesThreeByteMatch() {
        // After a literal run of >= 4 (state 4), a t < 16 instruction is a 3-byte match at distance 0x801 + (t>>2) + (b<<2).
        val lit = ByteArray(0x805) { (it % 251).toByte() }
        // literal run of 0x805 bytes via the extended form: 0, then zero bytes adding 255 each, then remainder.
        val n = lit.size
        val zeros = (n - 19) / 255
        val r = n - 18 - 255 * zeros
        val head = ByteArray(1 + zeros) + byteArrayOf(r.toByte())
        // t = 0, b = 1: distance 0x801 + 0 + (1 << 2) = 0x805, i.e. back to the first byte.
        val src = head + lit + bytes(0x00, 0x01, EOS_1, 0, 0)
        val out = dec(src, n + 3)
        assertArrayEquals(lit, out.copyOf(n))
        assertArrayEquals(lit.copyOfRange(0, 3), out.copyOfRange(n, n + 3))
    }

    @Test fun longLiteralRunExtendedLength() {
        val lit = ByteArray(300) { ('a'.code + it % 26).toByte() }
        // 300 = 18 + 255 + 27
        val src = bytes(0x00, 0x00, 27, lit, EOS_1, 0, 0)
        assertArrayEquals(lit, dec(src, 300))
    }

    @Test fun m4MatchFarDistance() {
        val n = 16388
        val lit = ByteArray(n) { (it * 7 % 253).toByte() }
        val zeros = (n - 19) / 255
        val r = n - 18 - 255 * zeros
        // M4: t = 0x10 | (len-2) for len 3, distance = 0x4000 + (le16 >> 2) = 16385
        val src = ByteArray(1 + zeros) + byteArrayOf(r.toByte()) + lit + bytes(0x11, 0x04, 0x00, EOS_1, 0, 0)
        val out = dec(src, n + 3)
        assertArrayEquals(lit.copyOfRange(n - 16385, n - 16385 + 3), out.copyOfRange(n, n + 3))
    }

    @Test fun backReferenceBeforeStartIsCorrupt() {
        val src = bytes(17 + 1, "a", 0x20 or 6, 0x0C, 0x00, EOS_1, 0, 0) // distance 4 with only 1 byte output
        expectCorrupt { dec(src, 9) }
    }

    @Test fun outputOverrunIsCorrupt() {
        expectCorrupt { dec(bytes(17 + 5, "Hallo", EOS_1, 0, 0), 3) }
    }

    @Test fun truncatedInputIsCorrupt() {
        expectCorrupt { dec(bytes(17 + 5, "Hal"), 5) }
    }

    @Test fun shortOutputIsCorrupt() {
        expectCorrupt { dec(bytes(17 + 5, "Hallo", EOS_1, 0, 0), 6) }
    }

    private fun expectCorrupt(block: () -> Unit) {
        try { block(); fail("expected ImportException") } catch (_: ImportException) {}
    }
}
