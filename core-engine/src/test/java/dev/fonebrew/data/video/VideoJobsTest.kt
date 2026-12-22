// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.video

import dev.fonebrew.data.BackgroundJobs
import dev.fonebrew.domain.video.VideoAsk
import dev.fonebrew.domain.video.VideoHttp
import dev.fonebrew.domain.video.VideoJob
import dev.fonebrew.domain.video.VideoMaker
import dev.fonebrew.domain.video.VideoNet
import dev.fonebrew.domain.video.VideoProviderKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class VideoJobsTest {
    private val dir: File = Files.createTempDirectory("videos").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun away() { scope.cancel(); dir.deleteRecursively() }

    private val runway = VideoProviderConfig("p1", VideoProviderKind.RUNWAY)
    @Volatile private var ready = false
    private val sent = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val open = java.util.Collections.synchronizedList(mutableListOf<Boolean>())

    private inner class Net(val into: File) : VideoNet {
        override suspend fun call(request: VideoHttp): VideoNet.Answer {
            sent += request.method + " " + request.url.substringAfter(".com")
            return when {
                request.method == "POST" -> VideoNet.Answer(200, """{"id":"t1"}""")
                ready -> VideoNet.Answer(200, """{"id":"t1","status":"SUCCEEDED","output":["https://files.example/a.mp4"]}""")
                else -> VideoNet.Answer(200, """{"id":"t1","status":"RUNNING"}""")
            }
        }
        override suspend fun fetch(url: String, headers: Map<String, String>) { into.writeText("film") }
        override suspend fun keep(bytes: ByteArray) = into.writeBytes(bytes)
    }

    private fun jobs(in_: CoroutineScope = scope, background: BackgroundJobs? = null, key: String? = "k") =
        VideoJobs(dir, in_, { key }, ::Net, background, { open += it }, { VideoMaker(it, everyMs = 2) })

    private fun VideoJobs.until(id: String, state: VideoJob.State) = runBlocking { withTimeout(5_000) { while (jobs.value[id]?.state != state) delay(2) } }

    @Test fun `one video from asking to having it`() {
        val shown = BackgroundJobs()
        val all = jobs(background = shown)
        val id = all.start(runway, VideoAsk("a boat", 4))
        all.until(id, VideoJob.State.MAKING)
        assertNull(all.file(id))
        ready = true
        all.until(id, VideoJob.State.DONE)
        assertEquals("film", all.file(id)!!.readText())
        assertEquals(1, sent.count { it.startsWith("POST") })
        runBlocking { withTimeout(5_000) { while (shown.jobs.value.single().finishedAt == null || open.size < 2) delay(2) } }
        assertFalse(shown.jobs.value.single().failed)
        assertEquals(listOf(true, false), open.toList())
    }

    @Test fun `closing the app loses nothing and pays for nothing twice`() {
        val first = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val id = jobs(first).let { all -> all.start(runway, VideoAsk("a boat", 4)).also { all.until(it, VideoJob.State.MAKING) } }
        first.cancel()
        ready = true
        val later = jobs()
        assertTrue(later.jobs.value.getValue(id).open)
        later.carryOn()
        later.until(id, VideoJob.State.DONE)
        assertNotNull(later.file(id))
        assertEquals("asked for once", 1, sent.count { it.startsWith("POST") })
    }

    @Test fun `stopping tells the provider, says it may still cost, and is not announced`() {
        val shown = BackgroundJobs()
        val all = jobs(background = shown)
        val id = all.start(runway, VideoAsk("a boat", 4))
        all.until(id, VideoJob.State.MAKING)
        all.stop(id)
        assertEquals("You stopped it. Runway may still charge for it.", all.jobs.value.getValue(id).words())
        runBlocking { withTimeout(5_000) { while (sent.none { it.startsWith("DELETE") } || shown.jobs.value.isNotEmpty()) delay(2) } }
        assertEquals("kept for the next time the app opens", VideoJob.State.FAILED, jobs().jobs.value.getValue(id).state)
    }

    @Test fun `a missing key is said, and an id from elsewhere is only ever a file here`() {
        val all = jobs(key = null)
        val id = all.start(runway, VideoAsk("a boat", 4))
        assertTrue(all.jobs.value.getValue(id).words().startsWith("The key for Runway isn't here"))
        assertTrue(sent.isEmpty())
        File(dir.parentFile, "outside.mp4").let { f -> f.writeText("x"); assertNull(all.file("../outside")); f.delete() }
    }
}
