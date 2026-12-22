package dev.fonebrew.data.record

import dev.fonebrew.domain.cloud.CloudProvider
import dev.fonebrew.domain.cloud.ProviderKind
import dev.fonebrew.domain.record.Chain
import dev.fonebrew.domain.record.Place
import dev.fonebrew.domain.record.RunEvent
import dev.fonebrew.domain.record.RunFormat
import dev.fonebrew.domain.record.RunKind
import dev.fonebrew.domain.record.RunRecordFile
import dev.fonebrew.domain.record.RunStart
import dev.fonebrew.domain.record.Words
import dev.fonebrew.domain.record.sessions.NotASession
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

class RunRecordsTest {
    private val dir = kotlin.io.path.createTempDirectory("runs").toFile()
    private var now = 1_000_000L
    private val records = RunRecords(File(dir, "runs"), { listOf("a-secret-key") }, { now++ })
    @After fun tidy() { dir.deleteRecursively() }

    private fun start(id: String, at: Long = now, title: String = "Agent") = RunStart(id, RunKind.AGENT, title, Words.of("Do $id"), "Fonebrew", startedAt = at)
    private fun run(id: String) = records.begin(start(id)).apply { record(RunEvent.Note(Words.of("said a-secret-key"))); record(RunEvent.Ended("finished")) }

    @Test fun a_run_is_kept_as_it_goes_and_listed_newest_first() = runBlocking {
        run("one"); val two = records.begin(start("two"))
        two.record(RunEvent.Note(Words.of("half way")))
        records.settle(); records.refresh()
        assertEquals(listOf("two", "one"), records.runs.value!!.map { it.id })
        assertNull(records.runs.value!![0].reason); assertEquals("finished", records.runs.value!![1].reason)
        assertEquals("Do two", records.runs.value!![0].title)
        assertEquals(Chain.Open, records.open("two")!!.chain); assertEquals(Chain.Whole, records.open("one")!!.chain)
        assertFalse(File(dir, "runs/one${RunFormat.EXTENSION}").readText().contains("a-secret-key"))
    }

    @Test fun saving_leaves_the_words_out_unless_asked() = runBlocking {
        run("one"); records.settle()
        val bare = ByteArrayOutputStream(); records.save("one", false, bare)
        assertFalse(bare.toString().contains("Do one")); assertTrue(RunRecordFile.read(bare.toString()).contentsLeftOut)
        val all = ByteArrayOutputStream(); records.save("one", true, all)
        assertEquals(File(dir, "runs/one${RunFormat.EXTENSION}").readText(), all.toString())
    }

    @Test fun what_a_person_did_afterwards_joins_the_same_file() = runBlocking {
        run("one"); records.addTo("one", listOf(RunEvent.CommitMade("abc")))
        records.addTo(null, listOf(RunEvent.CommitMade("lost"))); records.addTo("../../etc", listOf(RunEvent.CommitMade("no")))
        records.settle()
        val r = records.open("one")!!
        assertEquals(Chain.Whole, r.chain); assertEquals("commit", r.entries[r.entries.size - 2].type)
        records.refresh(); assertEquals("finished", records.runs.value!!.single().reason)
    }

    @Test fun a_record_from_another_phone_comes_in_once_and_never_over_one_here() = runBlocking {
        run("one"); records.settle()
        val out = ByteArrayOutputStream(); records.save("one", true, out)
        val other = RunRecords(File(dir, "other"), { emptyList() })
        assertEquals("one", other.import(out.toByteArray().inputStream()).id)
        assertEquals(Chain.Whole, other.open("one")!!.chain)
        records.addTo("one", listOf(RunEvent.CommitMade("abc"))); records.settle()
        records.import(out.toByteArray().inputStream())
        assertTrue(records.open("one")!!.entries.any { it.type == "commit" })
    }

    @Test fun a_codex_session_comes_in_and_a_photo_does_not() = runBlocking {
        val session = """{"timestamp":"2026-01-01T00:00:00Z","type":"session_meta","payload":{"id":"c","cwd":"/x/boat"}}
            |{"timestamp":"2026-01-01T00:00:01Z","type":"response_item","payload":{"type":"message","role":"user","content":[{"type":"input_text","text":"Row"}]}}""".trimMargin()
        val got = records.import(session.byteInputStream())
        assertEquals("Codex", got.from); assertEquals("Row", records.runs.value!!.single().title)
        assertEquals("Codex session c", records.runs.value!!.single().importedFrom)
        for (bad in listOf("\u0000\u0001JFIF", "", """{"format":"fonebrew.run","type":"run","id":"../up"}""")) {
            try { records.import(bad.byteInputStream()); fail(bad) } catch (_: Exception) { }
        }
        assertEquals("nothing half-made is left", 1, File(dir, "runs").listFiles()!!.size)
    }

    @Test fun a_run_can_be_taken_away() = runBlocking {
        run("one"); records.delete("one")
        assertEquals(emptyList<Any>(), records.runs.value); assertNull(records.open("one"))
    }

    @Test fun a_full_phone_never_stops_the_work() = runBlocking {
        File(dir, "blocked").writeText("a file where a folder should be")
        val r = RunRecords(File(dir, "blocked"), { emptyList() })
        r.begin(start("one")).apply { record(RunEvent.Note(Words.of("x"))); record(RunEvent.Ended("finished")) }
        r.settle(); assertNull(r.open("one"))
    }

    @Test fun a_provider_goes_by_its_usual_name() {
        fun p(kind: ProviderKind, url: String) = CloudProvider("p", "Mine", kind, url, "m-1", 1000)
        fun id(p: CloudProvider) = ModelIdentities.of(cloudSpec(), p)
        assertEquals("openai", id(p(ProviderKind.OPENAI_COMPATIBLE, "https://api.openai.com/v1")).provider)
        assertEquals("192.168.1.4:8080", id(p(ProviderKind.OPENAI_COMPATIBLE, "http://192.168.1.4:8080/v1")).provider)
        id(p(ProviderKind.ANTHROPIC, "https://api.anthropic.com")).let { assertEquals("anthropic", it.provider); assertEquals("m-1", it.model); assertEquals(Place.CLOUD, it.place) }
    }

    private fun cloudSpec() = dev.fonebrew.domain.model.ModelSpec("c", "Cloud", "x", 1000, "cloud:m-1", dev.fonebrew.domain.template.TemplateId.entries.first(), dev.fonebrew.domain.model.Runtime.CLOUD, providerId = "p")
}
