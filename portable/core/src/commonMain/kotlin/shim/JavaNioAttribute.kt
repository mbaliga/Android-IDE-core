// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch")

package java.nio.file.attribute

import dev.fonebrew.portable.HostStat
import java.time.Instant

class FileTime(internal val sec: Long, internal val nano: Int) : Comparable<FileTime> {
    fun toMillis() = sec * 1000 + nano / 1_000_000
    fun toInstant(): Instant = Instant.ofEpochSecond(sec, nano.toLong())
    override fun compareTo(other: FileTime) = compareValuesBy(this, other, { it.sec }, { it.nano })
    override fun equals(other: Any?) = other is FileTime && compareTo(other) == 0
    override fun hashCode() = sec.hashCode() * 31 + nano
    companion object { fun fromMillis(ms: Long) = FileTime(ms.floorDiv(1000L), (ms.mod(1000L) * 1_000_000).toInt()); fun from(i: Instant) = FileTime(i.epochSecond, i.nano) }
}
class BasicFileAttributes internal constructor(private val s: HostStat) {
    val isSymbolicLink get() = s.kind == 'l'
    val isDirectory get() = s.kind == 'd'
    val isRegularFile get() = s.kind == 'f'
    val isOther get() = s.kind == 'o'
    fun size() = s.size
    fun lastModifiedTime() = FileTime(s.mtimeSec, s.mtimeNano)
    fun creationTime() = FileTime(s.ctimeSec, s.ctimeNano)
    fun fileKey(): Any? = s.dev to s.ino
}
interface FileAttribute<T>
enum class PosixFilePermission(internal val bit: Int) { OWNER_READ(256), OWNER_WRITE(128), OWNER_EXECUTE(64), GROUP_READ(32), GROUP_WRITE(16), GROUP_EXECUTE(8), OTHERS_READ(4), OTHERS_WRITE(2), OTHERS_EXECUTE(1) }
object PosixFilePermissions {
    fun fromString(s: String): Set<PosixFilePermission> = PosixFilePermission.entries.filterIndexed { i, _ -> s[i] != '-' }.toMutableSet()
    fun toString(s: Set<PosixFilePermission>) = PosixFilePermission.entries.mapIndexed { i, p -> if (p in s) "rwx"[i % 3] else '-' }.joinToString("")
}
