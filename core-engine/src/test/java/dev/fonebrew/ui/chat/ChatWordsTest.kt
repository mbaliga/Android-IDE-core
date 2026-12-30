package dev.fonebrew.ui.chat

import dev.fonebrew.data.BackgroundJobs
import dev.fonebrew.data.DownloadCenter
import dev.fonebrew.data.ModelDownloader
import dev.fonebrew.domain.catalog.CatalogModel
import dev.fonebrew.domain.catalog.ModelSize
import dev.fonebrew.domain.catalog.SizedModel
import dev.fonebrew.domain.device.DeviceSpec
import dev.fonebrew.domain.device.FitVerdict
import dev.fonebrew.ui.ChatUiState
import dev.fonebrew.ui.CloudVoice
import dev.fonebrew.ui.ModelOption
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Chat says in each state, and when it lets a message go. */
class ChatWordsTest {

    private fun option(name: String, watched: Boolean) =
        ModelOption(id = "qwen", displayName = name, contextWindow = 8192, runnable = true, watched = watched)

    private val ready = ChatUiState(
        models = listOf(option("Qwen 3", watched = false)),
        activeModelId = "qwen", activeModelLabel = "Qwen 3", engineAvailable = true, noModelActive = false,
    )
    private val waiting = ready.copy(noModelActive = true, activeModelId = "")

    @Test fun `the header says which model answers and where it runs`() {
        assertEquals("Qwen 3, on this phone", modelLine(ready).text)
        assertEquals(false, modelLine(ready).cloud)
        val cloud = ready.copy(models = listOf(option("☁ Big", watched = true)), activeModelLabel = "☁ Big")
        assertEquals("Big, in the cloud", modelLine(cloud).text)
        assertEquals(true, modelLine(cloud).cloud)
    }

    @Test fun `with several answering, who gets the words is said everywhere before sending`() {
        val here = ready.copy(councilEnabled = true, modelDiversity = true)
        assertEquals(ModelLine("Several models, on this phone", false), modelLine(here))
        assertFalse(nextIsCloud(here)); assertTrue(cloudAnswerers(here).isEmpty())
        val mixed = here.copy(cloudVoices = listOf(CloudVoice("big", "Big")))
        assertEquals(ModelLine("Several models, Big in the cloud", true), modelLine(mixed))
        assertTrue(nextIsCloud(mixed)); assertEquals(listOf("Big"), cloudAnswerers(mixed))
        assertEquals("a chat's own cloud model that isn't asked claims nothing", emptyList<String>(), cloudAnswerers(here.copy(activeIsCloud = true)))
        assertEquals(listOf("Big"), cloudAnswerers(ready.copy(activeIsCloud = true, activeModelLabel = "☁ Big")))
    }

    @Test fun `without a model the header says so and claims no place`() {
        assertEquals("No model yet", modelLine(waiting).text)
        assertNull(modelLine(waiting).cloud)
    }

    @Test fun `the test build's stand-in is never named as a model`() {
        val standIn = ready.copy(standInActive = true)
        assertEquals("No model yet", modelLine(standIn).text)
        assertEquals("Test replies, no model", modelLine(standIn.copy(standInChosen = true)).text)
    }

    @Test fun `a message goes only when something can answer it`() {
        assertTrue(canSend(ready, "hello"))
        assertFalse(canSend(ready, "  "))
        assertFalse(canSend(waiting, "hello"))
        assertFalse(canSend(ready.copy(engineAvailable = false), "hello"))
    }

    @Test fun `making a picture doesn't wait for a chat model`() {
        assertTrue(canSend(waiting.copy(imageMode = true), "a red boat"))
        assertEquals("Describe an image", composerPlaceholder(waiting.copy(imageMode = true)))
    }

    @Test fun `the field says why it waits`() {
        assertEquals("Message", composerPlaceholder(ready))
        assertEquals("Write now, send later", composerPlaceholder(waiting))
    }

    @Test fun `with nothing typed and one model ready it offers to talk`() {
        assertTrue(offersTalk(ready, " "))
        assertFalse(offersTalk(ready, "hello"))
        assertFalse(offersTalk(waiting, ""))
        assertFalse(offersTalk(ready.copy(councilEnabled = true), ""))
        assertFalse(offersTalk(ready.copy(imageMode = true), ""))
    }

    @Test fun `spoken words join what was typed with one space`() {
        assertEquals("hello", appendSpoken("", " hello "))
        assertEquals("say hello", appendSpoken("say", "hello"))
        assertEquals("say hello", appendSpoken("say ", "hello"))
        assertEquals("say", appendSpoken("say", " "))
    }

    private fun download(done: Long, total: Long, error: String? = null, paused: Boolean = false) = DownloadCenter.State(
        DownloadCenter.Request("m", "https://x/m.gguf", "m.gguf", ModelDownloader(File("/tmp")) {}),
        ModelDownloader.Progress(done, total, error = error), paused,
    )

    @Test fun `the strip names one thing or counts several`() {
        val job = BackgroundJobs.Job("j", "Weekly digest", "loop", 0)
        assertNull(runningLine(emptyList(), emptyList()))
        assertEquals("Downloading, 25%", runningLine(listOf(download(1, 4)), emptyList()))
        assertEquals("Weekly digest", runningLine(emptyList(), listOf(job)))
        assertEquals("2 things running", runningLine(listOf(download(1, 4)), listOf(job)))
        assertEquals("A download is paused", runningLine(listOf(download(1, 4, paused = true)), emptyList()))
        assertEquals("A download stopped", runningLine(listOf(download(1, 4, error = "no space")), emptyList()))
        assertNull("finished work is not running", runningLine(emptyList(), listOf(job.copy(finishedAt = 5))))
    }

    @Test fun `a size says what it costs and whether this phone can take it`() {
        val phone = DeviceSpec(totalRamBytes = 8_000_000_000, availRamBytes = 4_000_000_000, abis = listOf("arm64-v8a"))
        val model = CatalogModel("m", "M", "t", "4B", "Q4", 2_500_000_000, 8192)
        assertEquals("2.5 GB to download. Fits this phone.", sizeFacts(SizedModel(ModelSize.M, model, FitVerdict.FITS), phone))
        assertTrue(sizeFacts(SizedModel(ModelSize.M, model, FitVerdict.WONT_FIT), phone).endsWith("this phone has 8.0 GB in all."))
    }

    @Test fun `a stop button that is off says why`() {
        assertNull(noStopReason(ChatUiState(imageMode = true)))
        assertEquals("An image can't be stopped halfway", noStopReason(ChatUiState(imageMode = true, genPhase = dev.fonebrew.ui.GenPhase.GENERATING)))
        assertNull(noStopReason(ChatUiState(genPhase = dev.fonebrew.ui.GenPhase.GENERATING)))
    }

    @Test fun `waiting work names the room where it asks`() {
        assertEquals("Waiting for your answer, in Loops", waitingLine("loop"))
        assertEquals("Waiting for your answer, in Develop", waitingLine("agent-project"))
    }

    @Test fun `a missing offline language is explained the same way wherever somebody talks`() {
        val said = noLanguageText(canFetch = true, get = "Tap the microphone again to get it.")
        assertEquals("This phone hasn't got its offline language for speech yet. Tap the microphone again to get it.", said)
        val voice = dev.fonebrew.ui.voice.problemText(dev.fonebrew.domain.voice.VoiceProblem.LANGUAGE_MISSING, canFetchLanguage = false)
        assertEquals(voice, noLanguageText(canFetch = false, get = "anything"))
        assertFalse(said.any { it.isDigit() })
    }
}
