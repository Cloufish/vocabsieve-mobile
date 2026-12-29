package app.vsmobile.mining

import java.io.InputStream
import java.io.OutputStream

/**
 * One MPEG audio Layer III frame. [durationUs] is rounded; [samples]/[sampleRate] let
 * cumulative time be computed without rounding drift (0 when unknown).
 */
data class Mp3Frame(
    val offset: Long,
    val size: Int,
    val durationUs: Long,
    val samples: Int = 0,
    val sampleRate: Int = 0,
    /** Size of everything before the frame's sound data, without a checksum: the header and the side info. */
    internal val headSize: Int = 0,
    /** How many bytes before this frame's data its sound begins: in the data of the frames before it (the "bit reservoir"). */
    internal val borrowed: Int = 0,
) {
    internal val exactDurationUs: Double
        get() = if (sampleRate > 0) samples * 1_000_000.0 / sampleRate else durationUs.toDouble()
}

data class ClipResult(val actualStartMs: Long, val actualEndMs: Long, val bytes: Long)

private class Header(val size: Int, val samples: Int, val sampleRate: Int, val xingOffset: Int, val hasCrc: Boolean) {
    val mpeg1 get() = samples == SAMPLES_V1
}

private const val SAMPLES_V1 = 1152

/** No frame borrows from further back: 511 bytes at most, of frames that carry some 20 at the very least. */
private const val MAX_LEAD_IN = 32

private const val TAIL_ALLOWANCE = 128 // ID3v1 tag size

private val BITRATES_V1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
private val BITRATES_V2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0)
private val RATES_V1 = intArrayOf(44100, 48000, 32000)
private val RATES_V2 = intArrayOf(22050, 24000, 16000)
private val RATES_V25 = intArrayOf(11025, 12000, 8000)

/** Sliding window over a stream: peek ahead without loading the whole file. */
private class Window(private val input: InputStream) {
    private var buf = ByteArray(16 * 1024)
    private var start = 0
    private var end = 0
    private var eof = false

    /** Absolute stream offset of the first buffered byte. */
    var pos = 0L
        private set

    /** Makes at least [n] bytes available if the stream has them; returns how many are available (capped at n+). */
    fun fill(n: Int): Int {
        if (end - start >= n || eof) return end - start
        if (start + n > buf.size) {
            if (n > buf.size) buf = buf.copyOf(n * 2)
            buf.copyInto(buf, 0, start, end)
            end -= start
            start = 0
        }
        while (end - start < n) {
            val r = input.read(buf, end, buf.size - end)
            if (r < 0) { eof = true; break }
            end += r
        }
        return end - start
    }

    operator fun get(i: Int): Int = buf[start + i].toInt() and 0xFF

    fun skip(n: Long) {
        var left = n
        while (left > 0) {
            val have = end - start
            if (have == 0) {
                // Nothing buffered: let the stream seek if it can, else fall back to reading.
                val s = if (eof) 0L else input.skip(left)
                if (s > 0) { pos += s; left -= s; continue }
                if (fill(1) == 0) break
                continue
            }
            val k = minOf(left, have.toLong()).toInt()
            start += k; pos += k; left -= k
        }
    }
}

private fun parseHeader(w: Window, at: Int): Header? {
    val b0 = w[at]; val b1 = w[at + 1]; val b2 = w[at + 2]; val b3 = w[at + 3]
    if (b0 != 0xFF || (b1 and 0xE0) != 0xE0) return null
    val version = (b1 shr 3) and 3 // 0 = 2.5, 1 = reserved, 2 = MPEG-2, 3 = MPEG-1
    if (version == 1) return null
    if (((b1 shr 1) and 3) != 1) return null // Layer III only
    val brIdx = b2 shr 4
    if (brIdx == 0 || brIdx == 15) return null // free-format / bad
    val srIdx = (b2 shr 2) and 3
    if (srIdx == 3) return null
    val padding = (b2 shr 1) and 1
    val mpeg1 = version == 3
    val sampleRate = when (version) { 3 -> RATES_V1[srIdx]; 2 -> RATES_V2[srIdx]; else -> RATES_V25[srIdx] }
    val bitrate = (if (mpeg1) BITRATES_V1[brIdx] else BITRATES_V2[brIdx]) * 1000
    val samples = if (mpeg1) SAMPLES_V1 else 576
    val size = (if (mpeg1) 144 else 72) * bitrate / sampleRate + padding
    val mono = (b3 shr 6) == 3
    val side = if (mpeg1) (if (mono) 17 else 32) else (if (mono) 9 else 17)
    val crc = if ((b1 and 1) == 0) 2 else 0 // protection bit clear: 2 CRC bytes after the header
    return Header(size, samples, sampleRate, 4 + side, crc != 0)
}

/** Skips consecutive ID3v2 tags at the current position; true if any was skipped. */
private fun skipId3v2(w: Window): Boolean {
    var skipped = false
    while (w.fill(10) >= 10 && w[0] == 'I'.code && w[1] == 'D'.code && w[2] == '3'.code &&
        w[3] != 0xFF && w[4] != 0xFF && w[6] < 0x80 && w[7] < 0x80 && w[8] < 0x80 && w[9] < 0x80
    ) {
        val size = (w[6] shl 21) or (w[7] shl 14) or (w[8] shl 7) or w[9]
        val footer = if ((w[5] and 0x10) != 0) 10 else 0
        w.skip(10L + size + footer)
        skipped = true
    }
    return skipped
}

private fun isInfoFrame(w: Window, h: Header): Boolean {
    fun tagAt(o: Int, a: Char, b: Char, c: Char, d: Char) =
        o + 4 <= h.size && w[o] == a.code && w[o + 1] == b.code && w[o + 2] == c.code && w[o + 3] == d.code
    // With a CRC the tag may sit 2 bytes later; accept either position.
    val offsets = if (h.hasCrc) intArrayOf(h.xingOffset, h.xingOffset + 2) else intArrayOf(h.xingOffset)
    return offsets.any { tagAt(it, 'X', 'i', 'n', 'g') || tagAt(it, 'I', 'n', 'f', 'o') } ||
        tagAt(36, 'V', 'B', 'R', 'I')
}

/** Scans an mp3 stream and returns its audio frames (ID3 and the Xing/Info/VBRI frame excluded). */
fun scanFrames(input: InputStream): List<Mp3Frame> {
    val frames = ArrayList<Mp3Frame>()
    scanInternal(input) { frames += it; true }
    return frames
}

/** Streams frames to [onFrame] without retaining them; scanning stops when it returns false. */
private fun scanInternal(input: InputStream, onFrame: (Mp3Frame) -> Boolean) {
    val w = Window(input)
    skipId3v2(w)
    var strict = true // after start/garbage, a candidate must be followed by another valid sync
    var firstChecked = false
    while (w.fill(4) >= 4) {
        if (skipId3v2(w)) { // tag of a concatenated mp3: its first frame may be a Xing frame again
            firstChecked = false
            strict = true
            continue
        }
        val h = parseHeader(w, 0)
        if (h == null) { w.skip(1); strict = true; continue }
        val avail = w.fill(h.size + 4 + TAIL_ALLOWANCE)
        if (avail < h.size) { w.skip(1); continue } // truncated at EOF
        // While resyncing, a frame must be followed by another valid sync, except in the last bytes of the
        // file (ID3v1 tag / trailing junk), so a stray header in garbage is not taken for a frame.
        if (strict && avail >= h.size + 4 + TAIL_ALLOWANCE && parseHeader(w, h.size) == null) { w.skip(1); continue }
        if (!firstChecked) {
            firstChecked = true
            if (isInfoFrame(w, h)) { w.skip(h.size.toLong()); continue }
        }
        val side = if (h.hasCrc) 6 else 4
        val borrowed = if (h.mpeg1) (w[side] shl 1) or (w[side + 1] shr 7) else w[side]
        val frame = Mp3Frame(
            w.pos, h.size, Math.round(h.samples * 1_000_000.0 / h.sampleRate), h.samples, h.sampleRate, h.xingOffset, borrowed,
        )
        if (!onFrame(frame)) return
        w.skip(h.size.toLong())
        strict = false
    }
}

/**
 * Copies the frames overlapping [startMs, endMs] unchanged (no re-encode, no ID3, no Xing).
 * A frame's sound fades in over the frame before it, and usually begins in the data of the few before that. Without them a
 * player leaves out the first 40 to 90 ms. So the frame before is copied too, and those that only hold data come along
 * silenced (see [silenced]); [ClipResult.actualStartMs] is where the first frame asked for begins.
 * [open] is invoked twice: once to scan, once to copy.
 * Returns bytes == 0 when no frame overlaps.
 */
fun cutClip(open: () -> InputStream, startMs: Long, endMs: Long, out: OutputStream): ClipResult {
    val startUs = startMs * 1000.0
    val endUs = endMs * 1000.0
    val picked = ArrayList<Mp3Frame>()
    val before = ArrayDeque<Mp3Frame>()
    var t = 0.0
    var firstUs = 0.0
    var lastUs = 0.0
    open().use { src ->
        scanInternal(src) { f ->
            val fs = t
            if (fs >= endUs) return@scanInternal false // past the clip: stop reading
            t += f.exactDurationUs
            if (t > startUs) {
                if (picked.isEmpty()) firstUs = fs
                picked += f
                lastUs = t
            } else {
                before += f
                if (before.size > MAX_LEAD_IN) before.removeFirst()
            }
            true
        }
    }
    if (picked.isEmpty()) return ClipResult(0, 0, 0)
    val fadeIn = before.lastOrNull()
    val leadIn = if (fadeIn == null) emptyList() else leadIn(before.dropLast(1), fadeIn.borrowed)
    if (fadeIn != null) picked.add(0, fadeIn)
    var written = 0L
    open().use { src ->
        val w = Window(src)
        var available = 0
        for (f in leadIn) {
            w.skip(f.offset - w.pos)
            if (w.fill(f.size) < f.size) throw java.io.IOException("mp3 changed while cutting")
            out.write(silenced(ByteArray(f.size) { w[it].toByte() }, f, available))
            w.skip(f.size.toLong())
            available += f.dataSize
            written += f.size
        }
        val chunk = ByteArray(8192)
        for (f in picked) {
            w.skip(f.offset - w.pos)
            var left = f.size
            while (left > 0) {
                val n = minOf(left, chunk.size)
                if (w.fill(n) < n) throw java.io.IOException("mp3 changed while cutting")
                for (i in 0 until n) chunk[i] = w[i].toByte()
                out.write(chunk, 0, n)
                w.skip(n.toLong())
                left -= n
            }
            written += f.size
        }
    }
    return ClipResult(Math.floor(firstUs / 1000).toLong(), Math.ceil(lastUs / 1000).toLong(), written)
}

private val Mp3Frame.dataSize get() = size - headSize

/** The last of [before] that together hold the [borrowed] bytes before the frame after them. */
private fun leadIn(before: List<Mp3Frame>, borrowed: Int): List<Mp3Frame> {
    var held = 0
    return before.takeLastWhile { f -> (held < borrowed).also { held += f.dataSize } }
}

/**
 * [frame] with its data but without a sound of its own: the side info, which describes the sound, is cleared. It still says
 * that the frame begins [available] bytes back, because a player forgets the data nothing refers to any more. A checksum
 * would no longer match, so the frame says it has none; its two bytes then count as data nobody uses.
 */
private fun silenced(frame: ByteArray, f: Mp3Frame, available: Int): ByteArray {
    val crc = (frame[1].toInt() and 1) == 0
    frame.fill(0, 4, f.headSize + if (crc) 2 else 0)
    frame[1] = (frame[1].toInt() or 1).toByte()
    if (f.samples == SAMPLES_V1) {
        val back = minOf(available, 511)
        frame[4] = (back shr 1).toByte()
        frame[5] = ((back and 1) shl 7).toByte()
    } else {
        frame[4] = minOf(available, 255).toByte()
    }
    return frame
}

/** Clip window around a cue: padded, trimmed, clamped to [0, duration], start < end guaranteed. */
fun clipWindow(
    cueStartMs: Long,
    cueEndMs: Long,
    paddingMs: Long,
    durationMs: Long?,
    trimStartMs: Long = 0,
    trimEndMs: Long = 0,
): Pair<Long, Long> {
    val maxMs = durationMs?.takeIf { it > 0 } // unknown/zero duration: no upper clamp
    var s = maxOf(0L, cueStartMs - paddingMs + trimStartMs)
    var e = maxOf(0L, cueEndMs + paddingMs + trimEndMs)
    if (maxMs != null) {
        e = minOf(e, maxMs)
        s = minOf(s, e)
    }
    if (e <= s) {
        e = s + 1
        if (maxMs != null && e > maxMs) {
            e = maxMs
            s = maxOf(0L, e - 1)
        }
    }
    return s to e
}
