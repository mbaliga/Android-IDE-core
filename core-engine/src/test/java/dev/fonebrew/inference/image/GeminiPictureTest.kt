// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.inference.image

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GeminiPictureTest {
    @Test fun `Google is asked for a picture and for nothing else`() {
        val ask = geminiPictureAsk("a red kite")
        assertEquals("a red kite", ask.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text"))
        assertEquals("""["IMAGE"]""", ask.getJSONObject("generationConfig").getJSONArray("responseModalities").toString())
    }

    @Test fun `the picture is found beside words, and a sketch it thought with isn't it`() {
        val answer = JSONObject("""{"candidates":[{"content":{"parts":[{"thought":true,"inlineData":{"data":"SKETCH"}},{"text":"Here"},{"inlineData":{"mimeType":"image/png","data":"PICTURE"}}]}}]}""")
        assertEquals("PICTURE", geminiPicture(answer))
    }

    @Test fun `an answer with no picture is none, not a crash`() {
        for (a in listOf("{}", """{"candidates":[{"finishReason":"IMAGE_SAFETY"}]}""", """{"candidates":[{"content":{"parts":[{"text":"No"}]}}]}""")) assertNull(geminiPicture(JSONObject(a)))
    }
}
