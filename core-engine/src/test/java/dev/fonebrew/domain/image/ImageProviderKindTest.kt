// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageProviderKindTest {
    private fun kept(kind: ImageProviderKind, model: String, name: String = "mine", url: String = kind.defaultBaseUrl) = ImageProvider("p", name, kind, url, model)

    @Test fun `one that was added with a model since shut is asked for the new one`() {
        val google = kept(ImageProviderKind.GEMINI_IMAGE, "imagen-3.0-generate-002", "Google Imagen").brought()
        assertEquals(ImageProviderKind.GEMINI_IMAGE.defaultModel, google.model)
        assertEquals("Google Gemini", google.displayName)
        val openAi = kept(ImageProviderKind.OPENAI_IMAGE, "gpt-image-1").brought()
        assertEquals(ImageProviderKind.OPENAI_IMAGE.defaultModel, openAi.model)
        assertEquals("a name of your own stays", "mine", openAi.displayName)
    }

    @Test fun `a model that still answers is left alone`() {
        for (p in listOf(kept(ImageProviderKind.OPENAI_IMAGE, "gpt-image-2.6-sunburst"), kept(ImageProviderKind.GEMINI_IMAGE, "gemini-3-pro-image"), kept(ImageProviderKind.STABILITY, "sd3.5-large"))) assertEquals(p, p.brought())
    }

    @Test fun `what an own address calls its models is left alone`() {
        val own = kept(ImageProviderKind.OPENAI_IMAGE, "gpt-image-1", url = "https://pictures.home.example/v1")
        assertEquals(own, own.brought())
        val google = kept(ImageProviderKind.GEMINI_IMAGE, "imagen-4.0-generate-001", url = "https://gateway.example")
        assertEquals(google, google.brought())
    }

    @Test fun `a key for Stability is never sent on to Comfy`() {
        val old = kept(ImageProviderKind.STABILITY, "sd3.5-large", "Stability AI (SD3)", "https://api.stability.ai")
        assertEquals("the address stays its own", "https://api.stability.ai", old.brought().baseUrl)
        assertTrue(old.closed()!!.contains("Remove Stability AI (SD3)"))
        assertNull(kept(ImageProviderKind.STABILITY, "sd3.5-large").closed())
    }

    @Test fun `a quick model on this phone gets few steps and no guidance`() {
        assertEquals(ImageParams(size = 512, steps = 4, guidance = 1f), ImageParams.onPhone("/data/models/sd_xl_turbo_1.0_fp16.safetensors"))
        assertEquals(4, ImageParams.onPhone("dreamshaper-LCM.gguf").steps)
        assertEquals(ImageParams(size = 512, steps = 20), ImageParams.onPhone("stable-diffusion-v1-5.gguf"))
        assertEquals("a word that only holds the letters isn't one", 20, ImageParams.onPhone("hyperion-1.gguf").steps)
    }
}
