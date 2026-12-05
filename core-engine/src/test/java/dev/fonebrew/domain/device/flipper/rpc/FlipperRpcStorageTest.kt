package dev.fonebrew.domain.device.flipper.rpc

import dev.fonebrew.domain.device.usb.SerialLink
import java.io.File
import java.io.IOException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Golden-vector coverage for the Wave 4 Storage / App / Update messages. Vectors come from the pinned 0.25 schemas. */
class FlipperRpcStorageTest {
    private val vectors = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "fixtures/devices/flipper/rpc/vectors.txt") }
        .first { it.isFile }
        .readLines()
        .associate { line ->
            val (name, hex) = line.split(" ")
            name to hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        }
    private val staged = ByteArray(1100) { (it % 251).toByte() }

    @Test
    fun statReportsFilesDirectoriesAndMissingPaths() = runTest {
        val link = link("stat_response")
        FlipperRpcSession.use(link) {
            val stat = it.stat(FAP)!!
            assertEquals(false, stat.isDirectory)
            assertEquals(1234L, stat.size)
        }
        assertArrayEquals(vectors.getValue("stat_request"), link.writes[2])

        FlipperRpcSession.use(link("stat_dir_response")) { assertEquals(true, it.stat("/ext/apps")!!.isDirectory) }
        FlipperRpcSession.use(link("stat_missing")) { assertNull(it.stat(FAP)) }
    }

    @Test
    fun mkdirToleratesAnExistingDirectory() = runTest {
        val link = link("mkdir_exists")
        FlipperRpcSession.use(link) { it.mkdir("/ext/apps/Tools") }
        assertArrayEquals(vectors.getValue("mkdir_request"), link.writes[2])
    }

    @Test
    fun writeStreamsFramesWithHasNextAndOneCommandId() = runTest {
        val link = link("write_ok", "md5_response", "rename_ok", "delete_ok")
        FlipperRpcSession.use(link) {
            it.writeFile(STAGE, staged)
            assertEquals("0123456789abcdef0123456789abcdef", it.md5(STAGE))
            it.rename(STAGE, FAP)
            it.delete("/ext/update/pkg", recursive = true)
        }
        // writes[0] CLI, [1] version, then the three-frame stream, then md5/rename/delete requests.
        assertArrayEquals(vectors.getValue("write_c1"), link.writes[2])
        assertArrayEquals(vectors.getValue("write_c2"), link.writes[3])
        assertArrayEquals(vectors.getValue("write_c3"), link.writes[4])
        assertArrayEquals(vectors.getValue("md5_request"), link.writes[5])
        assertArrayEquals(vectors.getValue("rename_request"), link.writes[6])
        assertArrayEquals(vectors.getValue("delete_request"), link.writes[7])
    }

    @Test
    fun emptyFileIsOneFrameWithNoDataField() = runTest {
        val link = link("write_empty_ok")
        FlipperRpcSession.use(link) { it.writeFile(STAGE, ByteArray(0)) }
        assertArrayEquals(vectors.getValue("write_empty_request"), link.writes[2])
    }

    @Test
    fun applicationCommandsAndErrorReporting() = runTest {
        val link = link("app_start_ok", "app_locked_response", "app_exit_ok", "app_error_response")
        FlipperRpcSession.use(link) {
            it.startApp(FAP)
            assertTrue(it.appLocked())
            it.exitApp()
            assertEquals(FlipperAppError(3u, "bad thing"), it.appError())
        }
        assertArrayEquals(vectors.getValue("app_start_request"), link.writes[2])
        assertArrayEquals(vectors.getValue("app_locked_request"), link.writes[3])
        assertArrayEquals(vectors.getValue("app_exit_request"), link.writes[4])
        assertArrayEquals(vectors.getValue("app_error_request"), link.writes[5])
    }

    @Test
    fun anotherAppHoldingTheSystemIsADistinctCommandFailure() = runTest {
        FlipperRpcSession.use(link("app_system_locked")) {
            val error = runCatching { it.startApp(FAP) }.exceptionOrNull() as FlipperRpcSession.CommandFailed
            assertEquals(17u, error.status)
        }
    }

    @Test
    fun updateReturnsTheDeviceResultCode() = runTest {
        val link = link("update_ok")
        FlipperRpcSession.use(link) { assertEquals(0u, it.startUpdate(MANIFEST)) }
        assertArrayEquals(vectors.getValue("update_request"), link.writes[2])
        FlipperRpcSession.use(link("update_stage_missing")) { assertEquals(4u, it.startUpdate(MANIFEST)) }
    }

    @Test
    fun aDroppedWriteReplyInvalidatesTheSession() = runTest {
        FlipperRpcSession.use(link()) {
            assertTrue(runCatching { it.writeFile(STAGE, staged) }.exceptionOrNull() is IOException)
            assertTrue(runCatching { it.md5(STAGE) }.exceptionOrNull() is IOException)
        }
    }

    private fun link(vararg names: String): FakeLink {
        val text = "Flipper\r\n\r\n>: start_rpc_session\r\n".encodeToByteArray() + vectors.getValue("version_response")
        return FakeLink(names.fold(text) { bytes, name -> bytes + vectors.getValue(name) })
    }

    private class FakeLink(bytes: ByteArray) : SerialLink {
        val writes = mutableListOf<ByteArray>()
        private val remaining = ArrayDeque(bytes.toList())
        override suspend fun write(bytes: ByteArray) { writes.add(bytes.copyOf()) }
        override suspend fun read(n: Int): ByteArray {
            if (remaining.size < n) awaitCancellation()
            return ByteArray(n) { remaining.removeFirst() }
        }
        override suspend fun setDtr(asserted: Boolean) {}
    }

    private companion object {
        const val FAP = "/ext/apps/Tools/fonebrew_reference.fap"
        const val STAGE = "$FAP.fbstage"
        const val MANIFEST = "/ext/update/f7-update-1.5.1/update.fuf"
    }
}
