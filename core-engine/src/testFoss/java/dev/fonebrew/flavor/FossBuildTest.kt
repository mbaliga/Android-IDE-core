package dev.fonebrew.flavor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** foss: nothing of Google's closed libraries can even be loaded, and the seams say so. */
class FossBuildTest {
    private fun here(name: String) = runCatching { Class.forName(name, false, javaClass.classLoader) }.isSuccess

    @Test fun theClosedLibrariesAreNotThere() {
        for (gone in listOf(
            "com.google.android.gms.wearable.Wearable",
            "com.google.android.gms.tasks.Tasks",
            "com.google.ai.edge.aicore.GenerativeModel",
            "com.google.mlkit.vision.text.TextRecognition",
            "com.google.firebase.FirebaseApp",
            "com.google.android.datatransport.runtime.TransportRuntime",
            "dev.fonebrew.data.watch.WearRelayService",
            "dev.fonebrew.inference.AiCoreEngine",
        )) assertFalse("$gone is in the foss build", here(gone))
        // The check itself works: something that is there is found.
        assertTrue(here("dev.fonebrew.data.watch.WearRelayPresenter"))
    }

    @Test fun whatItLacksIsSaidNotFaked() {
        assertFalse(GeminiNano.IN_THIS_BUILD)
        assertFalse(WatchLink.IN_THIS_BUILD)
        assertTrue("everything else the sideload build has stays", InvocationFeatures.SCREEN_CAPTURE_AVAILABLE && InvocationFeatures.USB_FLASH_AVAILABLE)
    }
}
