package dev.fonebrew.domain.provenance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MadeWhereTest {
    @Test fun `what a provider made says so, also what was made before it was named that way`() {
        for (id in listOf("cloud:image:openai_image", "image:5f0c", "object3d:meshy", "cloud:video:runway", "cloud:abc")) assertEquals(id, true, MadeWhere.cloud(id))
    }

    @Test fun `what this phone made says so`() {
        for (id in listOf("sd:dreamer.gguf", "object3d:on-device")) assertEquals(id, false, MadeWhere.cloud(id))
    }

    @Test fun `a name that doesn't say is not guessed at`() {
        assertNull(MadeWhere.cloud("qwen3-4b"))
        assertNull(MadeWhere.cloud(null))
    }
}
