package dev.fonebrew.domain.device.flipper

import dev.fonebrew.domain.device.flipper.rpc.FlipperDeviceRpc
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.delay

/** One file of an update package, path relative to the package directory. */
class FlipperUpdateEntry(val path: String, val bytes: ByteArray)

/**
 * H07: the normal Flipper update package -- the `.tgz` the firmware build produces, containing one
 * directory with `update.fuf` and its payload files. It is unpacked here, on the phone, and the files
 * are written to `/ext/update/<dir>/`; the device only ever reads a finished directory.
 *
 * The tar reader is deliberately strict: regular files and directories only, no links, no absolute or
 * `..` paths, one top directory, bounded sizes. Anything else is refused whole.
 */
class FlipperUpdatePackage private constructor(val directory: String, val entries: List<FlipperUpdateEntry>) {
    val manifestPath: String get() = "/ext/update/$directory/update.fuf"

    companion object {
        const val MAX_TOTAL = 48 * 1024 * 1024
        const val MAX_ENTRIES = 512
        private val NAME_PART = Regex("[A-Za-z0-9][A-Za-z0-9._+-]{0,63}")

        fun parse(tgz: ByteArray): FlipperUpdatePackage {
            val tar = try {
                GZIPInputStream(ByteArrayInputStream(tgz)).use { gz ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = gz.read(buffer)
                        if (n < 0) break
                        if (out.size() + n > MAX_TOTAL + MAX_ENTRIES * 1024) throw IOException("Update package is too large")
                        out.write(buffer, 0, n)
                    }
                    out.toByteArray()
                }
            } catch (failure: java.util.zip.ZipException) {
                throw IOException("Update package is not a valid gzip archive", failure)
            }
            val entries = mutableListOf<FlipperUpdateEntry>()
            var root: String? = null
            var total = 0L
            var offset = 0
            while (offset + 512 <= tar.size) {
                val header = tar.copyOfRange(offset, offset + 512)
                if (header.all { it == 0.toByte() }) break
                verifyChecksum(header)
                offset += 512
                val name = cString(header, 0, 100)
                val prefix = cString(header, 345, 155)
                val full = if (prefix.isEmpty()) name else "$prefix/$name"
                val size = octal(header, 124, 12)
                when (val type = header[156].toInt().toChar()) {
                    '0', '\u0000' -> Unit
                    '5' -> {
                        checkPath(full.trimEnd('/'))
                        if (size != 0L) throw IOException("Directory entry with data")
                        continue
                    }
                    else -> throw IOException("Unsupported tar entry type '$type' (links and extensions are refused)")
                }
                if (size < 0 || size > MAX_TOTAL) throw IOException("Update entry has an invalid size")
                total += size
                if (total > MAX_TOTAL) throw IOException("Update package is too large")
                if (entries.size >= MAX_ENTRIES) throw IOException("Update package has too many files")
                val parts = checkPath(full)
                if (parts.size < 2) throw IOException("Update file outside the package directory: $full")
                if (root == null) root = parts[0] else if (root != parts[0]) throw IOException("Update package has more than one top directory")
                val end = offset + size.toInt()
                if (end > tar.size) throw IOException("Truncated update package")
                entries.add(FlipperUpdateEntry(parts.drop(1).joinToString("/"), tar.copyOfRange(offset, end)))
                offset += ((size + 511) / 512 * 512).toInt()
            }
            val directory = root ?: throw IOException("Update package is empty")
            if (entries.map { it.path }.toSet().size != entries.size) throw IOException("Update package repeats a path")
            if (entries.none { it.path == "update.fuf" }) throw IOException("Update package has no update.fuf")
            return FlipperUpdatePackage(directory, entries)
        }

        private fun checkPath(path: String): List<String> {
            if (path.isEmpty() || path.startsWith("/") || path.contains("\\")) throw IOException("Unsafe path in update package")
            val parts = path.split("/")
            if (parts.any { !NAME_PART.matches(it) || it == ".." }) throw IOException("Unsafe path in update package")
            return parts
        }

        private fun cString(block: ByteArray, from: Int, length: Int): String {
            var end = from
            while (end < from + length && block[end] != 0.toByte()) end++
            return block.copyOfRange(from, end).decodeToString(throwOnInvalidSequence = true)
        }

        private fun octal(block: ByteArray, from: Int, length: Int): Long {
            val text = cString(block, from, length).trim()
            if (text.isEmpty()) return 0
            return text.toLongOrNull(8) ?: throw IOException("Invalid number in tar header")
        }

        private fun verifyChecksum(header: ByteArray) {
            val stored = octal(header, 148, 8)
            var sum = 0L
            for (i in header.indices) sum += if (i in 148..155) 32 else (header[i].toInt() and 0xff)
            if (sum != stored) throw IOException("Corrupt tar header")
        }
    }
}

sealed interface FlipperUpdateStart {
    data object Accepted : FlipperUpdateStart
    data class Refused(val code: UInt, val reason: String) : FlipperUpdateStart
}

sealed interface FlipperUpdateOutcome {
    /** A new attachment came back reporting the expected firmware. */
    data class Verified(val firmware: String) : FlipperUpdateOutcome
    /** The device came back, but on another firmware: the update did not take (or rolled back). */
    data class NotApplied(val firmware: String) : FlipperUpdateOutcome
    /** Nothing verifiable came back in time. The device's state is unknown, not failed. */
    data object NotReturned : FlipperUpdateOutcome
}

class FlipperUpdater(
    private val attachment: FlipperAttachment,
    private val identity: FlipperIdentity,
    private val rpc: FlipperDeviceRpc,
) {
    /** Unpacked files are written and each is compared against the device's MD5 before the update is requested. */
    suspend fun stage(update: FlipperUpdatePackage) {
        mustBeAllowed()
        rpc.mkdir("/ext/update")
        val root = "/ext/update/${update.directory}"
        if (rpc.stat(root) != null) rpc.delete(root, recursive = true)
        rpc.mkdir(root)
        val made = mutableSetOf(root)
        for (entry in update.entries) {
            mustBeAllowed()
            val parts = entry.path.split("/")
            for (depth in 1 until parts.size) {
                val dir = root + "/" + parts.take(depth).joinToString("/")
                if (made.add(dir)) rpc.mkdir(dir)
            }
            val target = "$root/${entry.path}"
            rpc.writeFile(target, entry.bytes)
            if (rpc.md5(target) != md5Hex(entry.bytes)) {
                runCatching { rpc.delete(root, recursive = true) }
                throw FlipperDeployException("The Flipper's copy of ${entry.path} did not match; the staged update was removed and nothing was applied.")
            }
        }
    }

    /** After Accepted the device reboots and this link dies: the caller must re-identify, never assume. */
    suspend fun start(update: FlipperUpdatePackage): FlipperUpdateStart {
        mustBeAllowed()
        val code = rpc.startUpdate(update.manifestPath)
        return if (code == 0u) FlipperUpdateStart.Accepted else FlipperUpdateStart.Refused(code, describe(code))
    }

    private fun mustBeAllowed() {
        if (!attachment.allows(identity, FlipperOperation.FIRMWARE_UPDATE)) {
            throw FlipperDeployException("A firmware update needs the verified, currently attached Flipper on a known firmware.")
        }
    }

    companion object {
        /**
         * Polls [reidentify] (which must open a fresh connection and return what it finds, or null) until a
         * Flipper on a NEW attachment reports a firmware. A reading from the old attachment is ignored: it
         * proves nothing about the reboot.
         */
        suspend fun verifyAfterReboot(
            before: FlipperAttachment,
            expectedFirmware: String,
            reidentify: suspend () -> FlipperIdentity?,
            attempts: Int = 60,
            intervalMs: Long = 2_000L,
            wait: suspend (Long) -> Unit = { delay(it) },
        ): FlipperUpdateOutcome {
            repeat(attempts) {
                wait(intervalMs)
                val seen = reidentify()
                if (seen is FlipperIdentity.Normal && seen.info.attachment !== before) {
                    return if (seen.info.firmware == expectedFirmware) FlipperUpdateOutcome.Verified(seen.info.firmware)
                    else FlipperUpdateOutcome.NotApplied(seen.info.firmware)
                }
            }
            return FlipperUpdateOutcome.NotReturned
        }

        fun describe(code: UInt): String = when (code) {
            1u -> "The update manifest path is invalid."
            2u -> "The Flipper cannot find the staged update folder."
            3u -> "The update manifest is invalid."
            4u -> "A file the manifest names is missing from the staged folder."
            5u -> "A staged file failed the Flipper's integrity check."
            6u -> "The update manifest points at a missing item."
            7u -> "The update targets a different Flipper hardware."
            8u -> "The update manifest is too old for this Flipper."
            9u -> "The Flipper's internal storage is too full to apply this update."
            else -> "The Flipper refused the update (code $code)."
        }
    }
}
