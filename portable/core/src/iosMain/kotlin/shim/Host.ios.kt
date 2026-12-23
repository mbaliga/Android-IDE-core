// SPDX-License-Identifier: GPL-3.0-or-later
// iOS under the shared code: POSIX for files, zlib for compression, Foundation for language and time.
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.fonebrew.portable

import kotlinx.cinterop.*
import platform.CoreCrypto.*
import platform.CoreFoundation.*
import platform.Foundation.*
import platform.Security.SecRandomCopyBytes
import platform.Security.kSecRandomDefault
import platform.posix.*
import platform.zlib.*

actual class HostLock { private val l = NSRecursiveLock(); actual fun lock() = l.lock(); actual fun unlock() = l.unlock() }

actual object Host {
    private fun fail(path: String): Nothing = throw HostFileError(when (errno) {
        ENOENT -> "ENOENT"; EEXIST -> "EEXIST"; ENOTEMPTY -> "ENOTEMPTY"; EACCES -> "EACCES"; EPERM -> "EPERM"; ENOTDIR -> "ENOTDIR"; ELOOP -> "ELOOP"; EISDIR -> "EISDIR"; ENOSPC -> "ENOSPC"; EINVAL -> "EINVAL"; else -> "errno $errno" }, path)

    actual fun nowMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()
    actual fun nanoTime(): Long = (NSProcessInfo.processInfo.systemUptime * 1e9).toLong()
    actual fun random(size: Int): ByteArray { val b = ByteArray(size); if (size > 0) b.usePinned { check(SecRandomCopyBytes(kSecRandomDefault, size.convert(), it.addressOf(0)) == 0) { "no secure random" } }; return b }

    actual fun stat(path: String, follow: Boolean): HostStat? = memScoped {
        val s = alloc<stat>()
        if ((if (follow) platform.posix.stat(path, s.ptr) else lstat(path, s.ptr)) != 0) { if (errno == ENOENT || errno == ENOTDIR) return null; fail(path) }
        val k = when (s.st_mode.toInt() and S_IFMT) { S_IFLNK -> 'l'; S_IFDIR -> 'd'; S_IFREG -> 'f'; else -> 'o' }
        HostStat(k, s.st_size, s.st_mtimespec.tv_sec, s.st_mtimespec.tv_nsec.toInt(), s.st_ctimespec.tv_sec, s.st_ctimespec.tv_nsec.toInt(), s.st_dev.toLong(), s.st_ino.toLong(), s.st_uid.toLong(), s.st_gid.toLong(), s.st_mode.toInt())
    }
    actual fun list(path: String): List<String> {
        val d = opendir(path) ?: fail(path)
        try { val out = ArrayList<String>(); while (true) { val e = readdir(d) ?: break; val n = e.pointed.d_name.toKString(); if (n != "." && n != "..") out += n }; return out } finally { closedir(d) }
    }
    actual fun mkdir(path: String) { if (platform.posix.mkdir(path, 0x1EDu) != 0) fail(path) }
    actual fun read(path: String, offset: Long, len: Int): ByteArray {
        val fd = open(path, O_RDONLY); if (fd < 0) fail(path)
        try {
            if (len == 0) return ByteArray(0)
            val b = ByteArray(len); var n = 0
            b.usePinned { p -> while (n < len) { val r = pread(fd, p.addressOf(n), (len - n).convert(), offset + n).toInt(); if (r < 0) fail(path); if (r == 0) break; n += r } }
            return if (n == len) b else b.copyOf(n)
        } finally { close(fd) }
    }
    actual fun write(path: String, bytes: ByteArray, append: Boolean, exclusive: Boolean) {
        val fd = open(path, O_WRONLY or O_CREAT or (if (exclusive) O_EXCL else if (append) O_APPEND else O_TRUNC), 0x1A4); if (fd < 0) fail(path)
        try { var n = 0; if (bytes.isNotEmpty()) bytes.usePinned { p -> while (n < bytes.size) { val w = write(fd, p.addressOf(n), (bytes.size - n).convert()).toInt(); if (w < 0) fail(path); n += w } } } finally { close(fd) }
    }
    actual fun rename(from: String, to: String) { if (platform.posix.rename(from, to) != 0) fail(from) }
    actual fun unlink(path: String) { if (platform.posix.unlink(path) != 0) fail(path) }
    actual fun rmdir(path: String) { if (platform.posix.rmdir(path) != 0) fail(path) }
    actual fun readlink(path: String): String { val b = ByteArray(4096); val n = b.usePinned { platform.posix.readlink(path, it.addressOf(0), 4096u) }.toInt(); if (n < 0) fail(path); return b.decodeToString(0, n) }
    actual fun symlink(path: String, target: String) { if (platform.posix.symlink(target, path) != 0) fail(path) }
    actual fun chmod(path: String, mode: Int) { if (platform.posix.chmod(path, mode.convert()) != 0) fail(path) }
    actual fun utime(path: String, seconds: Long, nanos: Int) = memScoped {
        val t = allocArray<timeval>(2); for (i in 0..1) { t[i].tv_sec = seconds; t[i].tv_usec = nanos / 1000 }
        if (lutimes(path, t) != 0) fail(path)
    }
    actual fun realpath(path: String): String = memScoped { platform.posix.realpath(path, allocArray(PATH_MAX))?.toKString() ?: fail(path) }
    actual fun tempDir(): String = NSTemporaryDirectory().trimEnd('/')

    actual fun inflate(src: ByteArray, off: Int, len: Int, raw: Boolean, maxOut: Int): Inflated = memScoped {
        val z = alloc<z_stream>(); memset(z.ptr, 0, sizeOf<z_stream>().convert())
        check(inflateInit2_(z.ptr, if (raw) -15 else 15, ZLIB_VERSION, sizeOf<z_stream>().toInt()) == Z_OK)
        try {
            var out = ByteArray(minOf(maxOut, maxOf(4096, len * 3))); var n = 0; var end = false
            val held = if (len == 0) ByteArray(1) else src; val from = if (len == 0) 0 else off
            held.usePinned { s ->
                z.next_in = s.addressOf(from).reinterpret(); z.avail_in = len.convert()
                while (!end) {
                    if (n == out.size) { if (n >= maxOut) break; out = out.copyOf(minOf(maxOut.toLong(), out.size * 2L).toInt()) }
                    val was = n
                    val rc = out.usePinned { o -> z.next_out = o.addressOf(n).reinterpret(); z.avail_out = (out.size - n).convert(); platform.zlib.inflate(z.ptr, Z_NO_FLUSH) }
                    n = out.size - z.avail_out.toInt()
                    if (rc == Z_STREAM_END) end = true
                    else if (rc != Z_OK && rc != Z_BUF_ERROR) throw java.util.zip.DataFormatException(z.msg?.toKString() ?: "zlib error $rc")
                    else if (n == was && z.avail_in.toInt() == 0) break
                    else if (rc == Z_BUF_ERROR && n == was) break
                }
            }
            Inflated(out.copyOf(n), len - z.avail_in.toInt(), end)
        } finally { inflateEnd(z.ptr) }
    }
    actual fun deflate(src: ByteArray, level: Int, raw: Boolean): ByteArray = memScoped {
        val z = alloc<z_stream>(); memset(z.ptr, 0, sizeOf<z_stream>().convert())
        check(deflateInit2_(z.ptr, level, Z_DEFLATED, if (raw) -15 else 15, 8, Z_DEFAULT_STRATEGY, ZLIB_VERSION, sizeOf<z_stream>().toInt()) == Z_OK)
        try {
            val out = ByteArray(deflateBound(z.ptr, src.size.convert()).toInt() + 16)
            val held = if (src.isEmpty()) ByteArray(1) else src
            held.usePinned { s -> out.usePinned { o ->
                z.next_in = s.addressOf(0).reinterpret(); z.avail_in = src.size.convert(); z.next_out = o.addressOf(0).reinterpret(); z.avail_out = out.size.convert()
                check(platform.zlib.deflate(z.ptr, Z_FINISH) == Z_STREAM_END) { "deflate" }
            } }
            out.copyOf(out.size - z.avail_out.toInt())
        } finally { deflateEnd(z.ptr) }
    }

    actual fun normalize(s: String, form: String): String = (s as NSString).let { when (form) { "NFC" -> it.precomposedStringWithCanonicalMapping; "NFD" -> it.decomposedStringWithCanonicalMapping; "NFKC" -> (it.precomposedStringWithCompatibilityMapping as NSString).precomposedStringWithCanonicalMapping; else -> it.decomposedStringWithCompatibilityMapping } }
    actual fun wordBoundaries(text: String, language: String): List<Int> {
        if (text.isEmpty()) return listOf(0)
        val out = java.util.TreeSet<Int>(); out.add(0); out.add(text.length)
        @Suppress("UNCHECKED_CAST") val cf = CFBridgingRetain(text as NSString) as CFStringRef
        val tok = CFStringTokenizerCreate(null, cf, CFRangeMake(0, text.length.convert()), kCFStringTokenizerUnitWordBoundary, null)
        while (CFStringTokenizerAdvanceToNextToken(tok) != kCFStringTokenizerTokenNone) CFStringTokenizerGetCurrentTokenRange(tok).useContents { out.add(location.toInt()); out.add((location + length).toInt()) }
        CFRelease(tok); CFRelease(cf)
        return out.toList()
    }
    actual fun localeTag(): String = (NSLocale.preferredLanguages.firstOrNull() as? String) ?: "en-US"
    actual fun <T> onDeepStack(f: () -> T): T {
        var r: Result<T>? = null; val over = platform.darwin.dispatch_semaphore_create(0)
        NSThread(block = { r = runCatching(f); platform.darwin.dispatch_semaphore_signal(over) }).apply { stackSize = (256uL * 1024uL * 1024uL).convert(); start() }
        platform.darwin.dispatch_semaphore_wait(over, platform.darwin.DISPATCH_TIME_FOREVER)
        return r!!.getOrThrow()
    }
    actual fun zoneId(): String = NSTimeZone.localTimeZone.name
    actual fun zoneOffset(zone: String, epochSec: Long): Int? = NSTimeZone.timeZoneWithName(zone)?.secondsFromGMTForDate(NSDate.dateWithTimeIntervalSince1970(epochSec.toDouble()))?.toInt()
    actual fun compare(a: String, b: String, language: String): Int = (a as NSString).compare(b, 0u, NSMakeRange(0u, a.length.convert()), NSLocale(language)).toInt()
}
