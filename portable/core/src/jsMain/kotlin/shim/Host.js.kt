// SPDX-License-Identifier: GPL-3.0-or-later
// Node under the shared code, so its tests can run on any machine. Not shipped in any app.
@file:Suppress("UNUSED_PARAMETER", "UnsafeCastFromDynamic")

package dev.fonebrew.portable

private external class Int8Array(buffer: dynamic, off: Int, len: Int)

@JsModule("fs") @JsNonModule private external val fs: dynamic
@JsModule("zlib") @JsNonModule private external val zlib: dynamic
@JsModule("crypto") @JsNonModule private external val crypto: dynamic
@JsModule("os") @JsNonModule private external val os: dynamic
private external object Buffer { fun from(b: dynamic, off: Int, len: Int): dynamic }
private external val process: dynamic

actual class HostLock { actual fun lock() {}; actual fun unlock() {} }

actual object Host {
    private fun buf(b: ByteArray, off: Int = 0, len: Int = b.size): dynamic { val a: dynamic = b; return Buffer.from(a.buffer, a.byteOffset + off, len) }
    private fun arr(b: dynamic): ByteArray = Int8Array(b.buffer, b.byteOffset, b.length).asDynamic().slice().unsafeCast<ByteArray>()
    private inline fun <T> os(p: String, f: () -> T): T = try { f() } catch (e: Throwable) { throw HostFileError(e.asDynamic().code?.toString() ?: "EIO", p) }

    actual fun nowMillis(): Long = kotlin.js.Date.now().toLong()
    actual fun nanoTime(): Long = process.hrtime.bigint().toString().unsafeCast<String>().toLong()
    actual fun random(size: Int): ByteArray = arr(crypto.randomBytes(size))
    actual fun stat(path: String, follow: Boolean): HostStat? {
        val s: dynamic = try { val o: dynamic = js("({bigint:true})"); if (follow) fs.statSync(path, o) else fs.lstatSync(path, o) } catch (e: Throwable) {
            val c = e.asDynamic().code?.toString(); if (c == "ENOENT" || c == "ENOTDIR") return null; throw HostFileError(c ?: "EIO", path) }
        fun l(x: dynamic): Long = x.toString().unsafeCast<String>().toLong()
        return HostStat(if (s.isSymbolicLink()) 'l' else if (s.isDirectory()) 'd' else if (s.isFile()) 'f' else 'o', l(s.size), l(s.mtimeNs) / 1_000_000_000, (l(s.mtimeNs) % 1_000_000_000).toInt(),
            l(s.ctimeNs) / 1_000_000_000, (l(s.ctimeNs) % 1_000_000_000).toInt(), l(s.dev), l(s.ino), l(s.uid), l(s.gid), l(s.mode).toInt())
    }
    actual fun list(path: String): List<String> = os(path) { fs.readdirSync(path).unsafeCast<Array<String>>().toList() }
    actual fun mkdir(path: String) = os(path) { fs.mkdirSync(path); Unit }
    actual fun read(path: String, offset: Long, len: Int): ByteArray = os(path) {
        val fd = fs.openSync(path, "r"); try { val b = ByteArray(len); val n: Int = if (len == 0) 0 else fs.readSync(fd, buf(b), 0, len, offset.toDouble()); if (n == len) b else b.copyOf(n) } finally { fs.closeSync(fd) } }
    actual fun write(path: String, bytes: ByteArray, append: Boolean, exclusive: Boolean) = os(path) { val o = js("({})"); o.flag = if (exclusive) "wx" else if (append) "a" else "w"; fs.writeFileSync(path, buf(bytes), o); Unit }
    actual fun rename(from: String, to: String) = os(from) { fs.renameSync(from, to); Unit }
    actual fun unlink(path: String) = os(path) { fs.unlinkSync(path); Unit }
    actual fun rmdir(path: String) = os(path) { fs.rmdirSync(path); Unit }
    actual fun readlink(path: String): String = os(path) { fs.readlinkSync(path) }
    actual fun symlink(path: String, target: String) = os(path) { fs.symlinkSync(target, path); Unit }
    actual fun chmod(path: String, mode: Int) = os(path) { fs.chmodSync(path, mode); Unit }
    actual fun utime(path: String, seconds: Long, nanos: Int) = os(path) { val t = seconds.toDouble() + nanos / 1e9; fs.utimesSync(path, t, t); Unit }
    actual fun realpath(path: String): String = os(path) { fs.realpathSync(path) }
    actual fun tempDir(): String = os.tmpdir()
    actual fun inflate(src: ByteArray, off: Int, len: Int, raw: Boolean, maxOut: Int): Inflated {
        fun go(partial: Boolean): Inflated? { val o = js("({info:true})"); if (partial) o.finishFlush = zlib.constants.Z_SYNC_FLUSH
            return try { val r = if (raw) zlib.inflateRawSync(buf(src, off, len), o) else zlib.inflateSync(buf(src, off, len), o); val d = arr(r.buffer); if (d.size > maxOut) Inflated(d.copyOf(maxOut), len, false) else Inflated(d, r.engine.bytesWritten, !partial) }
            catch (e: Throwable) { if (e.asDynamic().code == "Z_BUF_ERROR") null else throw java.util.zip.DataFormatException(e.message) } }
        return go(false) ?: go(true)!!
    }
    actual fun deflate(src: ByteArray, level: Int, raw: Boolean): ByteArray { val o = js("({})"); o.level = level; return arr(if (raw) zlib.deflateRawSync(buf(src), o) else zlib.deflateSync(buf(src), o)) }
    actual fun normalize(s: String, form: String): String = s.asDynamic().normalize(form)
    actual fun wordBoundaries(text: String, language: String): List<Int> {
        val out = ArrayList<Int>(); val seg = js("(function(t){return Array.from(new Intl.Segmenter(undefined,{granularity:'word'}).segment(t)).map(function(x){return x.index})})")
        out.addAll(seg(text).unsafeCast<Array<Int>>()); if (out.isEmpty()) out += 0; if (out.last() != text.length) out += text.length; return out
    }
    actual fun localeTag(): String = "en-US"
    actual fun <T> onDeepStack(f: () -> T): T = f()
    actual fun zoneId(): String = js("Intl.DateTimeFormat().resolvedOptions().timeZone")
    actual fun zoneOffset(zone: String, epochSec: Long): Int? {
        val f = js("(function(z,ms){try{var p={};new Intl.DateTimeFormat('en-US',{timeZone:z,hourCycle:'h23',year:'numeric',month:'numeric',day:'numeric',hour:'numeric',minute:'numeric',second:'numeric'}).formatToParts(new Date(ms)).forEach(function(x){p[x.type]=+x.value});return Date.UTC(p.year,p.month-1,p.day,p.hour,p.minute,p.second)/1000-Math.floor(ms/1000)}catch(e){return null}})")
        val r = f(zone, epochSec.toDouble() * 1000); return if (r == null) null else (r as Number).toInt()
    }
    actual fun compare(a: String, b: String, language: String): Int = a.asDynamic().localeCompare(b)
}
