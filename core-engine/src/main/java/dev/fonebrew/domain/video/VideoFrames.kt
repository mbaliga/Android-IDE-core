// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.video

/** Which moments of a video a model is shown. A model sees pictures, not film. */
object VideoFrames {
    const val MOST = 8

    /** Evenly through it, from the middle of each part, so the black first frame isn't one of them. */
    fun times(durationMs: Long, most: Int = MOST): List<Long> {
        if (durationMs <= 0) return listOf(0)
        val n = (durationMs / 1_000).coerceIn(1, most.toLong()).toInt()
        return (0 until n).map { durationMs * (2L * it + 1) / (2L * n) }
    }

    fun clock(ms: Long): String { val s = (ms + 500) / 1_000; return "${s / 60}:${(s % 60).toString().padStart(2, '0')}" }

    /** Goes with the message, so the model knows what the pictures are, and the person sees what it was told. */
    fun note(durationMs: Long, times: List<Long>, speech: String?): String = buildString {
        append("This is a video of ").append(clock(durationMs)).append(". ")
        append(if (times.size == 1) "The picture is from " else "The pictures are from ").append(times.joinToString(", ") { clock(it) }).append('.')
        if (!speech.isNullOrBlank()) append("\nWhat is said in it, written out on this phone:\n").append(speech.trim())
    }
}

/** Sound as the phone's speech recognizer takes it: one channel, 16 bits, 16,000 a second. */
class Pcm16k(private val channels: Int, private val rate: Int) {
    init { require(channels >= 1 && rate >= 1) }
    private var position = 0.0 // of the next output sample, in input frames from the start of the next block
    private var last = 0f

    /** One block of interleaved samples in, whatever it makes out. Blocks follow on without a click. */
    fun convert(input: ShortArray, count: Int = input.size): ShortArray {
        val frames = count / channels
        if (frames == 0) return ShortArray(0)
        fun mono(i: Int): Float { if (i < 0) return last; var s = 0f; for (c in 0 until channels) s += input[i * channels + c]; return s / channels }
        val step = rate / 16_000.0
        val out = ShortArray(((frames - position) / step).toInt() + 2)
        var n = 0
        // position -1 is the last frame of the block before.
        while (position <= frames - 1) {
            val i = Math.floor(position).toInt()
            val f = (position - i).toFloat()
            val a = mono(i)
            val b = if (i + 1 < frames) mono(i + 1) else a
            out[n++] = (a + (b - a) * f).toInt().coerceIn(-32768, 32767).toShort()
            position += step
        }
        last = mono(frames - 1)
        position -= frames
        return out.copyOf(n)
    }
}
