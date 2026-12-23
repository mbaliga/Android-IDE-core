package dev.fonebrew.domain.video

import dev.fonebrew.domain.gitcore.transport.HttpReq
import dev.fonebrew.domain.gitcore.transport.HttpResp
import dev.fonebrew.domain.gitcore.transport.MiniHttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/**
 * Against a server on this machine that answers in the shapes each provider documents. It proves the
 * requests, the waiting and what goes wrong. It can't prove a real account: that needs the person's key.
 */
class VideoMakerTest {
    private val key = "KEY-SECRET-1"
    private val film = byteArrayOf(0, 0, 0, 24) + "ftypisom".toByteArray() + ByteArray(40) { it.toByte() }
    private val asked = mutableListOf<HttpReq>()
    private var server: MiniHttpServer? = null
    @After fun down() { server?.close() }

    private fun answers(vararg each: Pair<Int, String>): String {
        val left = ArrayDeque(each.toList())
        val s = MiniHttpServer("127.0.0.1") { r -> synchronized(asked) { asked += r; val (code, body) = left.removeFirst(); HttpResp(code, listOf("Content-Type" to "application/json"), body.toByteArray()) } }
        server = s
        return "http://127.0.0.1:${s.port}"
    }

    private inner class Net(var dropAfter: Int = Int.MAX_VALUE) : VideoNet {
        var kept: ByteArray? = null
        val fetched = mutableListOf<Pair<String, Map<String, String>>>()
        override suspend fun call(request: VideoHttp): VideoNet.Answer {
            if (--dropAfter < 0) throw IOException("no route")
            val c = URL(request.url).openConnection() as HttpURLConnection
            c.requestMethod = request.method
            request.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            request.body?.let { c.doOutput = true; c.outputStream.use { o -> o.write(it.toByteArray()) } }
            val code = c.responseCode
            return VideoNet.Answer(code, (if (code < 400) c.inputStream else c.errorStream)?.readBytes()?.decodeToString().orEmpty())
        }
        override suspend fun fetch(url: String, headers: Map<String, String>) { fetched += url to headers; kept = film }
        override suspend fun keep(bytes: ByteArray) { kept = bytes }
    }

    private fun job(kind: VideoProviderKind, remote: String? = null) = VideoJob("j1", "p1", kind, "a boat", 5, remoteId = remote)
    private fun make(kind: VideoProviderKind, base: String, ask: VideoAsk?, net: Net = Net(), from: VideoJob = job(kind)): Pair<VideoJob, List<VideoJob>> = runBlocking {
        val seen = mutableListOf<VideoJob>()
        VideoMaker(net, { base }, everyMs = 1).make(from, key, ask) { seen += it } to seen
    }
    private fun body(i: Int) = JSONObject(String(asked[i].body))

    @Test fun `Runway from words to a file, and the file's own server never sees the key`() {
        val net = Net()
        val base = answers(
            200 to """{"id":"17f20503-6c24-4c16-946b-35dbbce2af2f"}""",
            200 to """{"id":"17f20503-6c24-4c16-946b-35dbbce2af2f","status":"THROTTLED","createdAt":"2026-12-22T00:00:00Z"}""",
            200 to """{"id":"17f20503-6c24-4c16-946b-35dbbce2af2f","status":"RUNNING","progress":0.4}""",
            200 to """{"id":"17f20503-6c24-4c16-946b-35dbbce2af2f","status":"SUCCEEDED","output":["https://files.example.net/a.mp4?_jwt=x"]}""",
        )
        val (end, seen) = make(VideoProviderKind.RUNWAY, base, VideoAsk("a boat", 6), net)
        assertEquals(VideoJob.State.DONE, end.state)
        assertEquals(listOf("/v1/text_to_video") + List(3) { "/v1/tasks/17f20503-6c24-4c16-946b-35dbbce2af2f" }, asked.map { it.path })
        assertEquals("Bearer $key", asked[0].header("Authorization")); assertEquals("2024-11-06", asked[0].header("X-Runway-Version"))
        assertEquals("gen4.5", body(0).getString("model")); assertEquals(6, body(0).getInt("duration")); assertEquals("1280:720", body(0).getString("ratio"))
        assertTrue(seen.any { it.progress == 0.4f })
        assertEquals("https://files.example.net/a.mp4?_jwt=x" to emptyMap<String, String>(), net.fetched.single())
        assertArrayEquals(film, net.kept)
    }

    @Test fun `Runway from a picture, standing up`() {
        val base = answers(200 to """{"id":"t1"}""", 200 to """{"id":"t1","status":"FAILED","failure":"The picture was refused.","failureCode":"SAFETY"}""")
        val (end, _) = make(VideoProviderKind.RUNWAY, base, VideoAsk("it moves", 4, tall = true, picture = VideoAsk.Picture("image/jpeg", byteArrayOf(1, 2, 3))))
        assertEquals("/v1/image_to_video", asked[0].path)
        assertEquals("data:image/jpeg;base64,AQID", body(0).getString("promptImage")); assertEquals("720:1280", body(0).getString("ratio"))
        assertEquals("The picture was refused.", end.problem)
    }

    @Test fun `Luma waits, then takes the video and not something else in the list`() {
        val net = Net()
        val base = answers(
            201 to """{"id":"d290f1ee","type":"video","state":"queued","output":[]}""",
            200 to """{"id":"d290f1ee","state":"processing","output":[]}""",
            200 to """{"id":"d290f1ee","state":"completed","output":[{"type":"image","url":"https://x.example.net/p.png"},{"type":"video","url":"https://x.example.net/v.mp4"}]}""",
        )
        val (end, _) = make(VideoProviderKind.LUMA, base, VideoAsk("a boat", 5, picture = VideoAsk.Picture("image/png", byteArrayOf(1))), net)
        assertEquals(VideoJob.State.DONE, end.state)
        assertEquals("ray-3.2", body(0).getString("model"))
        val v = body(0).getJSONObject("video")
        assertEquals("5s", v.getString("duration")); assertEquals("image/png", v.getJSONObject("start_frame").getString("media_type"))
        assertEquals("https://x.example.net/v.mp4", net.fetched.single().first)
    }

    @Test fun `Google is asked for a file, waited for, and fetched with the key from its own address`() {
        val net = Net()
        val base = answers(
            200 to """{"steps":[{"type":"user_input","content":[{"type":"text","text":"a boat"}]},{"type":"model_output","content":[{"type":"video","mime_type":"video/mp4","uri":"https://generativelanguage.googleapis.com/v1beta/files/abc123:download?alt=media"}]}],"id":"v1_x","status":"completed"}""",
            200 to """{"name":"files/abc123","state":"PROCESSING"}""",
            200 to """{"name":"files/abc123","state":"ACTIVE"}""",
        )
        val (end, _) = make(VideoProviderKind.GOOGLE, base, VideoAsk("a boat", 8, tall = true), net)
        assertEquals(VideoJob.State.DONE, end.state)
        assertEquals(listOf("/v1beta/interactions", "/v1beta/files/abc123", "/v1beta/files/abc123"), asked.map { it.path })
        assertNull("the key is never in an address", asked[0].query)
        val f = body(0).getJSONObject("response_format")
        assertEquals(listOf("video", "uri", "8s", "9:16", "720p"), listOf("type", "delivery", "duration", "aspect_ratio", "resolution").map { f.getString(it) })
        assertEquals("$base/v1beta/files/abc123:download?alt=media", net.fetched.single().first)
        assertEquals(key, net.fetched.single().second["x-goog-api-key"])
    }

    @Test fun `Google handing the video over at once, or answering with words`() {
        val net = Net()
        val inline = """{"steps":[{"type":"model_output","content":[{"type":"video","mime_type":"video/mp4","data":"${Base64.getEncoder().encodeToString(film)}"}]}]}"""
        assertEquals(VideoJob.State.DONE, make(VideoProviderKind.GOOGLE, answers(200 to inline), VideoAsk("a boat", 4), net).first.state)
        assertArrayEquals(film, net.kept)
        val no = VideoApi.read(VideoProviderKind.GOOGLE, """{"steps":[{"type":"model_output","content":[{"type":"text","text":"I can't make that."}]}]}""")
        assertEquals("I can't make that.", (no as VideoStep.Failed).reason)
    }

    @Test fun `money is asked for once, whatever goes wrong`() {
        val dropped = make(VideoProviderKind.RUNWAY, "http://127.0.0.1:1", VideoAsk("a boat", 4), Net(dropAfter = 0)).first
        assertTrue(dropped.problem!!, dropped.problem!!.contains("may still have charged you"))
        val (end, _) = make(VideoProviderKind.LUMA, answers(402 to """{"detail":"Insufficient balance"}"""), VideoAsk("a boat", 5))
        assertEquals("Your Luma account has no credit left.", end.problem)
        assertEquals(1, asked.size)
        val closed = make(VideoProviderKind.GOOGLE, "http://127.0.0.1:1", ask = null).first
        assertTrue(closed.problem!!.startsWith("Fonebrew was closed"))
    }

    @Test fun `a lost connection while waiting is waited out, and closing the app is carried on from`() {
        val base = answers(503 to "", 429 to "{}", 200 to """{"id":"t1","status":"SUCCEEDED","output":["https://files.example.net/a.mp4"]}""")
        val kept = VideoJob.read(VideoJob.write(listOf(job(VideoProviderKind.RUNWAY, "t1").copy(state = VideoJob.State.MAKING)))).single()
        val (end, _) = make(VideoProviderKind.RUNWAY, base, ask = null, from = kept)
        assertEquals(VideoJob.State.DONE, end.state)
        assertEquals("GET", asked[0].method)
        val gone = make(VideoProviderKind.RUNWAY, "http://127.0.0.1:1", null, Net(dropAfter = 0), kept).first
        assertTrue(gone.problem!!.contains("Look again")); assertNotNull(gone.remoteId)
    }

    @Test fun `what can't be made is said before it is sent`() {
        assertEquals("Luma can't make 10 seconds from a picture.", VideoAsk("x", 10, picture = VideoAsk.Picture("image/png", ByteArray(1))).problem(VideoProviderKind.LUMA))
        assertNotNull(VideoAsk(" ", 4).problem(VideoProviderKind.RUNWAY))
        assertNotNull(VideoAsk("x".repeat(1_001), 4).problem(VideoProviderKind.RUNWAY))
        assertEquals("about $0.72", VideoPrice.of(VideoProviderKind.RUNWAY, 6)); assertEquals("about $0.28", VideoPrice.of(VideoProviderKind.GOOGLE, 4))
        assertEquals("300 Luma credits", VideoPrice.of(VideoProviderKind.LUMA, 10))
    }

    @Test fun `an address that isn't a public https one is never fetched`() {
        for (bad in listOf("http://files.example.net/a.mp4", "https://localhost/a", "https://127.0.0.1/a", "https://[::1]/a", "https://nas.local/a", "https://me:pw@files.example.net/a", "file:///etc/hosts", "", "https://intranet/a")) {
            assertNotNull(bad, VideoApi.fileProblem(bad))
        }
        assertNull(VideoApi.fileProblem("https://d1.cloudfront.example.net/a.mp4?x=1"))
        assertTrue(VideoApi.looksLikeVideo(film)); assertFalse(VideoApi.looksLikeVideo("<html>nope</html>".toByteArray()))
    }

    @Test fun `the key shows up in no message and no printed request`() {
        val ask = VideoAsk("a boat", 10)
        for (k in VideoProviderKind.entries) {
            assertFalse(VideoApi.create(k, key, ask).toString().contains(key)); assertFalse(VideoApi.create(k, key, ask).url.contains(key))
            assertFalse(VideoApi.create(k, key, ask).body!!.contains(key))
        }
        assertTrue(runCatching { VideoApi.check(VideoProviderKind.RUNWAY, key, "../../v1/organization") }.isFailure)
    }

    @Test fun `frames are spread through it and said plainly`() {
        assertEquals(listOf(500L), VideoFrames.times(1_000)); assertEquals(8, VideoFrames.times(600_000).size)
        assertEquals(37_500L, VideoFrames.times(600_000).first()); assertEquals(listOf(0L), VideoFrames.times(0))
        assertEquals("This is a video of 0:02. The pictures are from 0:01, 0:02.\nWhat is said in it, written out on this phone:\nhello", VideoFrames.note(2_000, listOf(500, 1_500), " hello "))
    }

    @Test fun `sound of any rate comes out as the recognizer wants it, without a click between blocks`() {
        for ((rate, ch) in listOf(48_000 to 2, 44_100 to 1, 16_000 to 1, 8_000 to 1)) {
            val seconds = 2
            val all = ShortArray(rate * seconds * ch) { i -> (10_000 * Math.sin(2 * Math.PI * 220 * (i / ch) / rate)).toInt().toShort() }
            val p = Pcm16k(ch, rate); val out = ArrayList<Short>()
            var i = 0
            while (i < all.size) { val n = minOf(1_023 / ch * ch, all.size - i); out += p.convert(all.copyOfRange(i, i + n)).toList(); i += n }
            assertTrue("$rate: ${out.size}", Math.abs(out.size - 32_000) < 16)
            for (k in out.indices) assertTrue("$rate at $k", Math.abs(out[k] - 10_000 * Math.sin(2 * Math.PI * 220 * k / 16_000)) < 700)
        }
    }
}
