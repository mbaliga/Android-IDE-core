// SPDX-License-Identifier: GPL-3.0-or-later
// The kotlin.io helpers the JVM standard library adds to java.io.
@file:Suppress("unused", "PackageDirectoryMismatch")

package kotlin.io

import dev.fonebrew.portable.Host
import java.io.*
import java.nio.charset.Charset

fun InputStream.readBytes(): ByteArray = readAllBytes()
fun InputStream.copyTo(out: OutputStream, bufferSize: Int = 8192): Long {
    val b = ByteArray(bufferSize); var t = 0L
    while (true) { val n = read(b); if (n < 0) return t; out.write(b, 0, n); t += n }
}
fun InputStream.buffered(size: Int = 8192): BufferedInputStream = this as? BufferedInputStream ?: BufferedInputStream(this, size)
fun InputStream.reader(cs: Charset = Charsets.UTF_8) = InputStreamReader(this, cs)
fun InputStream.bufferedReader(cs: Charset = Charsets.UTF_8) = BufferedReader(InputStreamReader(this, cs))
fun ByteArray.inputStream(): ByteArrayInputStream = ByteArrayInputStream(this)
fun OutputStream.buffered(size: Int = 8192) = BufferedOutputStream(this, size)
val File.extension: String get() = name.substringAfterLast('.', "")
val File.nameWithoutExtension: String get() = name.substringBeforeLast(".")
val File.invariantSeparatorsPath: String get() = path
fun File.resolve(s: String): File = if (s.startsWith("/")) File(s) else File(this, s)
fun File.resolve(s: File): File = resolve(s.path)
fun File.inputStream() = FileInputStream(this)
fun File.outputStream() = FileOutputStream(this)
fun File.readBytes(): ByteArray = inputStream().use { it.readAllBytes() }
fun File.readText(cs: Charset = Charsets.UTF_8): String = cs.decode(readBytes())
fun File.readLines(cs: Charset = Charsets.UTF_8): List<String> = readText(cs).lines().let { if (it.lastOrNull() == "") it.dropLast(1) else it }
fun <T> File.useLines(cs: Charset = Charsets.UTF_8, f: (Sequence<String>) -> T): T = bufferedReader(cs).useLines(f)
fun File.forEachLine(cs: Charset = Charsets.UTF_8, f: (String) -> Unit) = bufferedReader(cs).useLines { it.forEach(f) }
fun File.bufferedReader(cs: Charset = Charsets.UTF_8) = inputStream().bufferedReader(cs)
fun File.writeBytes(b: ByteArray) = io { Host.write(path, b, false, false) }
fun File.writeText(t: String, cs: Charset = Charsets.UTF_8) = writeBytes(cs.encode(t))
fun File.appendText(t: String, cs: Charset = Charsets.UTF_8) = io { Host.write(path, cs.encode(t), true, false) }
fun File.appendBytes(b: ByteArray) = io { Host.write(path, b, true, false) }
fun File.deleteRecursively(): Boolean { if (Host.stat(path, false)?.kind == 'd') listFiles()?.forEach { it.deleteRecursively() }; return delete() || !exists() }
fun File.copyTo(target: File, overwrite: Boolean = false): File { if (target.exists() && !overwrite) throw IOException("The destination file already exists."); target.parentFile?.mkdirs(); target.writeBytes(readBytes()); return target }
fun File.relativeTo(base: File): File = File(base.toPath().relativize(toPath()).toString())
fun File.walkTopDown(): Sequence<File> = sequence { yield(this@walkTopDown); if (Host.stat(path, false)?.kind == 'd') for (f in listFiles().orEmpty()) yieldAll(f.walkTopDown()) }
fun Reader.buffered(size: Int = 8192): BufferedReader = this as? BufferedReader ?: BufferedReader(this)
fun java.io.OutputStream.bufferedWriter() = java.io.BufferedWriter(this)
fun java.io.File.bufferedWriter() = java.io.BufferedWriter(java.io.FileOutputStream(this))
