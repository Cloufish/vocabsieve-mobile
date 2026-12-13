package app.vsmobile.dict.local

import org.junit.Assert.assertEquals
import org.junit.Test

private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

class Ripemd128Test {
    @Test fun empty() = assertEquals("cdf26213a150dc3ecb610f18f6b38b46", hex(Ripemd128.digest(ByteArray(0))))

    @Test fun abc() = assertEquals("c14a12199c66e4ba84636b0f69144c77", hex(Ripemd128.digest("abc".toByteArray())))

    // Further published vectors from the RIPEMD-128 reference page; they cross block-padding boundaries.
    @Test fun messageDigest() = assertEquals("9e327b3d6e523062afc1132d7df9d1b8", hex(Ripemd128.digest("message digest".toByteArray())))

    @Test fun alphabetTwoBlocks() = assertEquals(
        "a1aa0689d0fafa2ddc22e88b49133a06",
        hex(Ripemd128.digest("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".toByteArray())),
    )

    @Test fun millionA() = assertEquals("4a7f5723f954eba1216c9d8f6320431f", hex(Ripemd128.digest(ByteArray(1_000_000) { 'a'.code.toByte() })))
}
