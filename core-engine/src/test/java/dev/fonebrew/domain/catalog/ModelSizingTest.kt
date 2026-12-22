package dev.fonebrew.domain.catalog

import dev.fonebrew.domain.device.DeviceSpec
import dev.fonebrew.domain.device.FitVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ModelSizingTest {

    private fun model(id: String, gb: Double, params: String = "4B", url: String? = "https://x/$id.gguf", safe: Boolean = true) =
        CatalogModel(
            id = id, name = id, family = "t", params = params, quant = "Q4_K_M",
            sizeBytes = (gb * 1_000_000_000).toLong(), contextWindow = 8192,
            explicitDownloadUrl = url, policySafe = safe,
        )

    private val catalog = listOf(
        model("s", 1.1, "1.5B"), model("m-small", 2.1, "3B"), model("m", 2.5, "4B"),
        model("l-7b", 4.7, "7B"), model("l-8b", 4.9, "8B"), model("xl", 9.0, "14B"),
    )

    private fun phone(ramGb: Double) = DeviceSpec(
        totalRamBytes = (ramGb * 1_000_000_000).toLong(),
        availRamBytes = (ramGb * 500_000_000).toLong(),
        abis = listOf("arm64-v8a"),
    )

    @Test
    fun oneChoicePerSizeInOrder() {
        val c = ModelSizing.choices(catalog, phone(16.0))
        assertEquals(listOf(ModelSize.S, ModelSize.M, ModelSize.L, ModelSize.XL), c.map { it.size })
        assertEquals(listOf("s", "m", "l-8b", "xl"), c.map { it.model.id })
    }

    @Test
    fun aSizeThatCannotFitIsShownButNotDownloadable() {
        val c = ModelSizing.choices(catalog, phone(8.0))
        val xl = c.single { it.size == ModelSize.XL }
        assertEquals(FitVerdict.WONT_FIT, xl.fit)
        assertFalse(xl.downloadable)
        assertTrue(c.single { it.size == ModelSize.S }.downloadable)
    }

    @Test
    fun entriesWithoutAnAddressOrNotPolicySafeAreNeverOffered() {
        val c = ModelSizing.choices(
            listOf(model("dead", 2.9, url = null), model("unsafe", 2.8, safe = false), model("ok", 2.0)),
            phone(16.0),
        )
        assertEquals(listOf("ok"), c.map { it.model.id })
    }

    @Test
    fun preselectsAModelThatFits() {
        val big = phone(16.0)
        assertEquals("l-8b", ModelSizing.preselect(ModelSizing.choices(catalog, big), big)?.model?.id)
        val small = phone(8.0)
        val pick = ModelSizing.preselect(ModelSizing.choices(catalog, small), small)
        assertEquals(FitVerdict.FITS, pick?.fit)
    }

    /** The list the app really ships, on the phones people really have. */
    @Test
    fun theShippedCatalogOffersADownloadOnEveryPhoneFromSixGigabytes() {
        // Run from this module, from the repository, or from the desktop build that shares these tests.
        val file = generateSequence(File("").absoluteFile) { it.parentFile }
            .flatMap { sequenceOf(File(it, "src/main/assets/model_catalog.json"), File(it, "core-engine/src/main/assets/model_catalog.json")) }
            .first { it.exists() }
        val shipped = ModelCatalogMapper.chatModels(RemoteCatalogCodec.decode(file.readText()), policySafeOnly = true)
        for (ram in listOf(6.2, 8.0, 12.0, 16.0, 24.0)) {
            val choices = ModelSizing.choices(shipped, phone(ram))
            assertEquals(choices.map { it.size }.distinct(), choices.map { it.size })
            assertTrue(choices.all { it.model.downloadUrl != null })
            assertTrue("nothing to download on $ram GB", ModelSizing.preselect(choices, phone(ram))?.downloadable == true)
        }
    }

    @Test
    fun nothingToPreselectWhenNothingFits() {
        val tiny = phone(4.0)
        assertNull(ModelSizing.preselect(ModelSizing.choices(catalog, tiny), tiny))
    }
}
