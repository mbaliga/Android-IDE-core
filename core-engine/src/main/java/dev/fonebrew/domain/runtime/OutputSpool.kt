package dev.fonebrew.domain.runtime

import java.io.OutputStream

/**
 * Bounded capture of a process's output. Memory use is fixed (a head and a tail of [headLimit] /
 * [tailLimit] bytes, however much the process prints), and the full stream can optionally be spooled
 * to [spill] up to [spillLimit] bytes so a long build log is recoverable without ever being held in
 * RAM. [totalBytes] always counts everything seen, so "was anything dropped" is a fact, not a guess.
 */
class OutputSpool(
    private val headLimit: Int = 32 * 1024,
    private val tailLimit: Int = 32 * 1024,
    private val spill: OutputStream? = null,
    private val spillLimit: Long = 8L * 1024 * 1024,
) {
    private val head = java.io.ByteArrayOutputStream(minOf(headLimit, 4096))
    private val tail = ByteArray(tailLimit)
    private var tailStart = 0
    private var tailLen = 0
    @Volatile var totalBytes: Long = 0; private set
    @Volatile var spilledBytes: Long = 0; private set
    @Volatile var spillTruncated: Boolean = false; private set

    @Synchronized fun append(buf: ByteArray, off: Int = 0, len: Int = buf.size) {
        if (len <= 0) return
        var o = off; var n = len
        if (spill != null) {
            val room = (spillLimit - spilledBytes).coerceAtLeast(0)
            val w = minOf(room, n.toLong()).toInt()
            // With no room for the file, what is shown and kept in short still goes on.
            if (w > 0) try { spill.write(buf, off, w); spilledBytes += w } catch (_: java.io.IOException) { spillTruncated = true }
            if (w < n) spillTruncated = true
        }
        // head: the first headLimit bytes ever seen
        if (head.size() < headLimit) {
            val h = minOf(headLimit - head.size(), n)
            head.write(buf, o, h)
        }
        // tail: ring of the last tailLimit bytes
        if (tailLimit > 0) {
            if (n >= tailLimit) { System.arraycopy(buf, o + n - tailLimit, tail, 0, tailLimit); tailStart = 0; tailLen = tailLimit }
            else {
                for (i in 0 until n) {
                    val pos = (tailStart + tailLen) % tailLimit
                    tail[pos] = buf[o + i]
                    if (tailLen < tailLimit) tailLen++ else tailStart = (tailStart + 1) % tailLimit
                }
            }
        }
        totalBytes += len
    }

    /** True when the in-memory head+tail do not cover everything that was printed. */
    @get:Synchronized val omittedBytes: Long get() = (totalBytes - head.size() - tailLen).coerceAtLeast(0)

    /** Head, an explicit omission marker if bytes were dropped, then tail; at most ~[maxChars] characters. Valid text (invalid UTF-8 is replaced). */
    @Synchronized fun excerpt(maxChars: Int = 4096): String {
        val h = head.toByteArray()
        val t = ByteArray(tailLen) { tail[(tailStart + it) % tailLimit] }
        val omitted = omittedBytes
        val text = if (omitted == 0L) String(h + t.copyOfRange(0, maxOf(0, t.size - maxOf(0, h.size + t.size - totalBytes.toInt()).coerceAtLeast(0))), Charsets.UTF_8)
        else String(h, Charsets.UTF_8) + "\n[… $omitted bytes omitted …]\n" + String(t, Charsets.UTF_8)
        if (text.length <= maxChars) return text
        // keep the start and the end: the cause of a failure is usually at the end
        val keep = (maxChars - 40).coerceAtLeast(2) / 2
        return text.take(keep) + "\n[… ${text.length - 2 * keep} characters omitted …]\n" + text.takeLast(keep)
    }
}
