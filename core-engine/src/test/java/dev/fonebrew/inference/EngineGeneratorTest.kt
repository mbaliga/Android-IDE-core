package dev.fonebrew.inference

import dev.fonebrew.domain.council.Expert
import dev.fonebrew.domain.council.Stop
import dev.fonebrew.domain.council.WorkflowRunner
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end: a real InferenceEngine (the Echo stand-in) → EngineGenerator → the
 * WorkflowRunner loop. Proves the whole council/workflow stack runs on the inference
 * surface, not just a fake generator.
 */
class EngineGeneratorTest {

    @Test fun `the refine loop runs over a real engine via the adapter`() = runTest {
        val echo = EchoInferenceEngine()
        val gen = EngineGenerator(echo, modelPath = null) // echo ignores the path
        val runner = WorkflowRunner { gen }

        val r = runner.run(
            objective = "make it good",
            proposer = Expert("proposer", "You draft."),
            critic = Expert("critic", "You critique."),
            stop = Stop.MaxIterations(2),
        )

        assertEquals(2, r.iterations.size)
        assertTrue("each proposal should be non-empty", r.iterations.all { it.proposal.isNotBlank() })
        assertTrue(echo.isLoaded) // the adapter loaded the engine on first use
    }

    private class CutEngine(private val text: String) : InferenceEngine by EchoInferenceEngine() {
        override fun generate(messages: List<dev.fonebrew.domain.MessageNode>, params: dev.fonebrew.domain.SamplingParams, sessionLoadPath: String?, sessionSavePath: String?) =
            kotlinx.coroutines.flow.flowOf(dev.fonebrew.domain.GeneratedToken(text), dev.fonebrew.domain.GeneratedToken("", cut = dev.fonebrew.domain.tree.CutShort.LONGEST))
    }

    @Test fun `a step that was cut off says so at its end, and each answer is counted`() = runTest {
        var counted = 0
        assertEquals("half [", EngineGenerator(CutEngine("half ["), null).complete("", "go"))
        val said = EngineGenerator(CutEngine("half"), null, markCut = true, counted = { counted++ }).complete("", "go")
        assertTrue(said, said.startsWith("half\n\n[Not finished: "))
        assertEquals(1, counted)
        val none = runCatching { EngineGenerator(CutEngine(""), null).complete("", "go") }
        assertEquals(dev.fonebrew.domain.tree.CutShort.LONGEST, none.exceptionOrNull()?.message)
    }
}
