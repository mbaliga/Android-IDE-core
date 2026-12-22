package dev.fonebrew.flavor

import org.junit.Assert.assertTrue
import org.junit.Test

/** full and play: the watch link and Gemini Nano are in the build. (foss has the opposite test.) */
class GoogleBuildTest {
    @Test fun theWatchServiceClass_exists_andIsAWearableListener() {
        assertTrue(WatchLink.IN_THIS_BUILD)
        val line = generateSequence<Class<*>>(Class.forName("dev.fonebrew.data.watch.WearRelayService", false, javaClass.classLoader)) { it.superclass }
        assertTrue(line.any { it.name == "com.google.android.gms.wearable.WearableListenerService" })
    }

    @Test fun geminiNanoIsOffered() {
        assertTrue(GeminiNano.IN_THIS_BUILD)
        Class.forName("dev.fonebrew.inference.AiCoreEngine", false, javaClass.classLoader)
    }
}
