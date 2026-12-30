package dev.fonebrew.domain.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureMakersTest {
    private fun provider(id: String, name: String) = ImageProvider(id, name, ImageProviderKind.OPENAI_IMAGE, "https://x", "m")
    private val both = PictureMakers.all(listOf("dreamer.gguf"), listOf(provider("p1", "OpenAI"), provider("p2", "☁ Stability")))

    @Test fun `this phone comes first and each provider is named and marked`() {
        assertEquals(listOf("dreamer" to false, "OpenAI" to true, "Stability" to true), both.map { it.name to it.cloud })
        assertEquals(3, both.map { it.id }.distinct().size)
    }

    @Test fun `a provider is never who makes it until the person picks one`() {
        assertEquals("dreamer", PictureMakers.unpicked(both)!!.name)
        assertNull(PictureMakers.unpicked(both.filter { it.cloud }))
    }

    @Test fun `it asks unless one model on this phone is all there is`() {
        assertTrue(PictureMakers.mustChoose(both))
        assertTrue(PictureMakers.mustChoose(emptyList()))
        assertTrue("one provider alone is still asked about", PictureMakers.mustChoose(both.filter { it.cloud }.take(1)))
        assertFalse(PictureMakers.mustChoose(both.filter { !it.cloud }))
    }

    @Test fun `the line above the box names who gets the words before they go`() {
        assertEquals("This makes an image in the cloud. What you write goes to OpenAI", PictureMakers.before(both[1]))
        assertEquals("This makes an image on this phone", PictureMakers.before(both[0]))
        assertEquals("This makes an image. Choose who makes it", PictureMakers.before(null))
    }

    @Test fun `the wait line says cloud only for a provider`() {
        assertEquals("OpenAI is making the image in the cloud", PictureMakers.making(both[1]))
        assertTrue(PictureMakers.making(both[0]).contains("On this phone"))
    }
}
