// SPDX-License-Identifier: GPL-3.0-or-later
// The few things the shared code needs from the machine under it. Everything else in this folder is plain
// Kotlin. One actual per target: iosMain (Foundation, POSIX, zlib) and jsMain (Node, used only for tests).
package dev.fonebrew.portable

/** What lstat or stat gives back. [kind]: 'f' file, 'd' directory, 'l' link, 'o' anything else. */
class HostStat(
    val kind: Char, val size: Long, val mtimeSec: Long, val mtimeNano: Int, val ctimeSec: Long, val ctimeNano: Int,
    val dev: Long, val ino: Long, val uid: Long, val gid: Long, val mode: Int,
)

/** Thrown by [Host]'s file calls; [code] is the POSIX errno name (`ENOENT`, `EEXIST`, …). */
class HostFileError(val code: String, val path: String) : Exception("$code: $path")

/** One result of [Host.inflate]: the bytes, how many input bytes were read, and whether the stream ended. */
class Inflated(val data: ByteArray, val consumed: Int, val finished: Boolean)

/** A lock one thread may take twice. */
expect class HostLock() {
    fun lock()
    fun unlock()
}

/** What the app calls the thing it runs on, in "this phone". An iPad says so before anything else starts. */
object Here { var kind = "phone" }

expect object Host {
    fun nowMillis(): Long
    fun nanoTime(): Long
    fun random(size: Int): ByteArray

    // Files. Paths are absolute and use '/'.
    fun stat(path: String, follow: Boolean): HostStat?
    fun list(path: String): List<String>
    fun mkdir(path: String)
    fun read(path: String, offset: Long, len: Int): ByteArray
    fun write(path: String, bytes: ByteArray, append: Boolean, exclusive: Boolean)
    fun rename(from: String, to: String)
    fun unlink(path: String)
    fun rmdir(path: String)
    fun readlink(path: String): String
    fun symlink(path: String, target: String)
    fun chmod(path: String, mode: Int)
    fun utime(path: String, seconds: Long, nanos: Int)
    fun realpath(path: String): String
    fun tempDir(): String

    /** Inflates as much of [src] as it can, never more than [maxOut] bytes. [raw]: no zlib header. */
    fun inflate(src: ByteArray, off: Int, len: Int, raw: Boolean, maxOut: Int): Inflated
    fun deflate(src: ByteArray, level: Int, raw: Boolean): ByteArray

    // Language and time.
    fun normalize(s: String, form: String): String
    /** Offsets of Unicode word boundaries, 0 and the length included. */
    fun wordBoundaries(text: String, language: String): List<Int>
    fun localeTag(): String
    /** Runs [f] where calls may nest very deeply, and waits for it. */
    fun <T> onDeepStack(f: () -> T): T
    fun zoneId(): String
    /** Seconds east of UTC in [zone] at [epochSec]; null when the zone is not known. */
    fun zoneOffset(zone: String, epochSec: Long): Int?
    fun compare(a: String, b: String, language: String): Int
}
