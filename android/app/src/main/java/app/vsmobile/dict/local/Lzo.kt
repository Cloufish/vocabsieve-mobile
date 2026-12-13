package app.vsmobile.dict.local

/**
 * LZO1X decompressor (the format written by LZO1X-1 and LZO1X-999), bounds-checked: corrupt input throws
 * [ImportException] instead of reading or writing out of range. Follows the reference lzo1x_d / Linux
 * lzo1x_decompress_safe instruction decoding (without the later run-length "v1" extension, which MDict never wrote).
 */
internal object Lzo1x {
    private const val M2_MAX_OFFSET = 0x0800

    fun decompress(src: ByteArray, off: Int, len: Int, outSize: Int): ByteArray {
        val out = ByteArray(outSize)
        var ip = off
        val ipEnd = off + len
        var op = 0

        fun corrupt(): Nothing = throw ImportException("MDX block is corrupt (LZO)")
        fun next(): Int = if (ip < ipEnd) src[ip++].toInt() and 0xFF else corrupt()
        fun literals(n: Int) {
            if (n > ipEnd - ip || n > outSize - op) corrupt()
            System.arraycopy(src, ip, out, op, n)
            ip += n; op += n
        }
        fun match(distance: Int, n: Int) {
            val from = op - distance
            if (from < 0 || n > outSize - op) corrupt()
            for (k in 0 until n) out[op + k] = out[from + k] // byte by byte: source and target may overlap
            op += n
        }
        /** A length of 0 in the instruction: each following 0 byte adds 255, then [base] + the first non-zero byte. */
        fun extendedLength(base: Int): Int {
            var t = 0
            while (true) {
                if (ip >= ipEnd) corrupt()
                if (src[ip].toInt() != 0) break
                t += 255; ip++
                if (t > outSize) corrupt()
            }
            return t + base + next()
        }

        // state: literals copied after the previous instruction (0..3), or 4 after a literal run of 4 or more.
        var state = 0
        if (ip < ipEnd && (src[ip].toInt() and 0xFF) > 17) {
            val t = next() - 17
            literals(t)
            state = if (t < 4) t else 4
        }
        while (true) {
            val t = next()
            val distance: Int
            val length: Int
            val trailing: Int
            if (t < 16) {
                when (state) {
                    0 -> { // literal run
                        literals((if (t == 0) extendedLength(15) else t) + 3)
                        state = 4
                        continue
                    }
                    4 -> { trailing = t and 3; distance = 1 + M2_MAX_OFFSET + (t shr 2) + (next() shl 2); length = 3 }
                    else -> { trailing = t and 3; distance = 1 + (t shr 2) + (next() shl 2); length = 2 }
                }
            } else if (t >= 64) { // M2
                trailing = t and 3
                distance = 1 + ((t shr 2) and 7) + (next() shl 3)
                length = (t shr 5) + 1
            } else if (t >= 32) { // M3
                length = (if (t and 31 == 0) extendedLength(31) else t and 31) + 2
                val le = next() or (next() shl 8)
                distance = 1 + (le shr 2)
                trailing = le and 3
            } else { // M4, or the end-of-stream marker
                length = (if (t and 7 == 0) extendedLength(7) else t and 7) + 2
                val le = next() or (next() shl 8)
                val d = ((t and 8) shl 11) + (le shr 2)
                if (d == 0) {
                    if (length != 3 || op != outSize) corrupt()
                    return out
                }
                distance = d + 0x4000
                trailing = le and 3
            }
            match(distance, length)
            literals(trailing)
            state = trailing
        }
    }
}
