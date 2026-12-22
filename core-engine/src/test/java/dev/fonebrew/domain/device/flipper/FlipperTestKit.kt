package dev.fonebrew.domain.device.flipper

import dev.fonebrew.domain.device.flipper.rpc.FlipperAppError
import dev.fonebrew.domain.device.flipper.rpc.FlipperDeviceRpc
import dev.fonebrew.domain.device.flipper.rpc.FlipperFileStat
import dev.fonebrew.domain.device.flipper.rpc.FlipperRpcSession
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

internal val officialCdc = FlipperUsbDescriptor(0x0483, 0x5740, "Flipper Devices Inc.", true, false)

/** A verified-looking identity for tests; built the same way the production path builds it, minus the USB reply. */
internal class FakeDevice(firmware: String = "1.5.1", api: FlipperVersion = FlipperVersion(88, 2), rpc: FlipperVersion = FlipperVersion(0, 25)) {
    @Volatile var current = true
    val attachment = FlipperAttachment(officialCdc) { current }
    val identity: FlipperIdentity = FlipperIdentity.Normal(FlipperFirmware(attachment, firmware, rpc, api))
}

internal fun fapBytes(size: Int = 600, seed: Int = 1): ByteArray =
    ByteArray(size) { ((it * 7 + seed) and 0xff).toByte() }.also {
        it[0] = 0x7f; it[1] = 'E'.code.toByte(); it[2] = 'L'.code.toByte(); it[3] = 'F'.code.toByte()
    }

internal fun fapPackage(bytes: ByteArray = fapBytes(), firmware: String = "1.5.1", sdk: FlipperVersion = FlipperVersion(88, 2)) =
    FlipperAppPackage("fonebrew_reference.fap", bytes, sha256Hex(bytes), sdk, firmware)

/** An in-memory Flipper storage + app state, with switches for the failures the flows must survive. */
internal class FakeRpc : FlipperDeviceRpc {
    val files = linkedMapOf<String, ByteArray>()
    val dirs = mutableSetOf<String>()
    val calls = mutableListOf<String>()
    var corruptWrites = false
    var locked = false
    var lockedAfterStart = true
    var startFailure: UInt? = null
    var exitFailure: UInt? = null
    var exitReleases = true
    var updateCode = 0u
    var error: FlipperAppError? = FlipperAppError(7u, "boom")
    var errorFailure: UInt? = null
    var renameFails = false
    var staleCountdown = 0

    override suspend fun stat(path: String): FlipperFileStat? {
        calls += "stat $path"
        files[path]?.let { return FlipperFileStat(false, it.size.toLong()) }
        return if (path in dirs) FlipperFileStat(true, 0) else null
    }
    override suspend fun mkdir(path: String) { calls += "mkdir $path"; dirs += path }
    override suspend fun writeFile(path: String, data: ByteArray) {
        calls += "write $path"
        files[path] = if (corruptWrites) data.copyOf().also { it[it.lastIndex] = (it.last() + 1).toByte() } else data.copyOf()
    }
    override suspend fun md5(path: String): String = md5Hex(files.getValue(path))
    override suspend fun delete(path: String, recursive: Boolean) {
        calls += "delete $path"
        files.keys.removeAll { it == path || (recursive && it.startsWith("$path/")) }
        dirs.removeAll { it == path || (recursive && it.startsWith("$path/")) }
    }
    override suspend fun rename(oldPath: String, newPath: String) {
        calls += "rename $oldPath $newPath"
        if (renameFails) throw java.io.IOException("rename failed")
        files[newPath] = files.remove(oldPath)!!
    }
    override suspend fun startApp(path: String) {
        calls += "start $path"
        startFailure?.let { throw FlipperRpcSession.CommandFailed(1u, it) }
        locked = lockedAfterStart
    }
    override suspend fun appLocked(): Boolean { calls += "locked"; return locked }
    override suspend fun exitApp() {
        calls += "exit"
        exitFailure?.let { throw FlipperRpcSession.CommandFailed(1u, it) }
        if (exitReleases) locked = false
    }
    override suspend fun appError(): FlipperAppError {
        calls += "error"
        errorFailure?.let { throw FlipperRpcSession.CommandFailed(1u, it) }
        return error ?: FlipperAppError(0u, "")
    }
    override suspend fun startUpdate(manifestPath: String): UInt { calls += "update $manifestPath"; return updateCode }
}

/** Builds a gzip'd ustar archive for the update-package tests. */
internal fun tgz(entries: List<TarEntry>): ByteArray {
    val tar = ByteArrayOutputStream()
    for (e in entries) {
        val header = ByteArray(512)
        e.name.encodeToByteArray().copyInto(header)
        "0000644".encodeToByteArray().copyInto(header, 100)
        "0000000".encodeToByteArray().copyInto(header, 108)
        "0000000".encodeToByteArray().copyInto(header, 116)
        "%011o".format(e.data.size).encodeToByteArray().copyInto(header, 124)
        "00000000000".encodeToByteArray().copyInto(header, 136)
        header[156] = e.type.code.toByte()
        "ustar\u000000".encodeToByteArray().copyInto(header, 257)
        for (i in 148..155) header[i] = 32
        val sum = header.sumOf { it.toInt() and 0xff }
        "%06o".format(sum).encodeToByteArray().copyInto(header, 148)
        header[154] = 0; header[155] = 32
        tar.write(header)
        tar.write(e.data)
        tar.write(ByteArray((512 - e.data.size % 512) % 512))
    }
    tar.write(ByteArray(1024))
    return ByteArrayOutputStream().also { GZIPOutputStream(it).use { gz -> gz.write(tar.toByteArray()) } }.toByteArray()
}

internal class TarEntry(val name: String, val data: ByteArray = ByteArray(0), val type: Char = '0')
