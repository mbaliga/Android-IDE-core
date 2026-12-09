package dev.fonebrew.domain.bpmn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * WP-08 (designer-09): BpmnArchive keeps multi-line prompts intact, refuses extension keys it
 * cannot write as XML, and never processes a DOCTYPE (no entity expansion, no external fetch)
 * when reading a loop pulled from a Git host or a package.
 */
class BpmnArchiveSafetyTest {

    private fun graphWithPrompt(prompt: String, ext: Map<String, String> = emptyMap()) = BpmnGraph(
        id = "loop_ml", name = "Multi-line",
        nodes = listOf(
            BpmnNode("start", BpmnNodeKind.START_EVENT, "Start", Bounds(0.0, 0.0)),
            BpmnNode("draft", BpmnNodeKind.SERVICE_TASK, "Draft", Bounds(100.0, 0.0), ext = linkedMapOf("systemPrompt" to prompt) + ext),
            BpmnNode("end", BpmnNodeKind.END_EVENT, "End", Bounds(200.0, 0.0)),
        ),
        edges = listOf(
            BpmnEdge("e1", "start", "draft"),
            BpmnEdge("e2", "draft", "end", name = "line one\nline two", condition = "contains(a\tb)"),
        ),
    )

    @Test fun `a multi-line prompt with tabs and CRLF round-trips exactly`() {
        val prompt = "You are a careful reviewer.\n\n1. Read the diff.\r\n2.\tList every risk.\n"
        val g = graphWithPrompt(prompt)
        val restored = BpmnArchive.read(BpmnArchive.write(g))
        assertEquals(prompt, restored.node("draft")!!.ext["systemPrompt"])
        assertEquals("line one\nline two", restored.edges.last().name)
        assertEquals(g, restored)
    }

    @Test fun `line breaks are written as character references, not raw attribute whitespace`() {
        val xml = BpmnArchive.write(graphWithPrompt("a\nb\tc\rd"))
        assertTrue(xml.contains("systemPrompt=\"a&#10;b&#9;c&#13;d\""))
    }

    @Test fun `an extension key that is not an XML name is refused on write`() {
        for (bad in listOf("has space", "quo\"te", "a:b", "1starts-with-digit", "xmlns", "<x", "")) {
            try {
                BpmnArchive.write(graphWithPrompt("p", mapOf(bad to "v")))
                fail("expected a refusal for ext key \"$bad\"")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message!!.contains("extension key"))
            }
        }
    }

    @Test fun `ordinary extension keys, tool args included, still write and read back`() {
        val ext = linkedMapOf("model" to "m", "arg.url" to "https://example.org/x?a=1&b=2", "tool" to "http_request", "_private-1" to "y")
        val g = graphWithPrompt("p", ext)
        assertEquals(g, BpmnArchive.read(BpmnArchive.write(g)))
        assertTrue(BpmnArchive.isValidExtKey("arg.url"))
        assertFalse(BpmnArchive.isValidExtKey("arg url"))
    }

    @Test fun `a DOCTYPE with an external entity is rejected before parsing`() {
        val secret = File.createTempFile("wp08-xxe", ".txt").apply { writeText("TOP-SECRET"); deleteOnExit() }
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE bpmn:definitions [ <!ENTITY xxe SYSTEM "${secret.toURI()}"> ]>
<bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL" xmlns:fonebrew="https://fonebrew.dev/bpmn" id="d">
  <bpmn:process id="p" name="&xxe;" isExecutable="false">
    <bpmn:startEvent id="start" name="&xxe;"/>
  </bpmn:process>
</bpmn:definitions>"""
        try {
            val g = BpmnArchive.read(xml)
            fail("expected a refusal, got a graph named '${g.name}'")
        } catch (e: BpmnArchive.UnsafeBpmnException) {
            assertTrue(e.message!!.contains("DOCTYPE"))
        }
    }

    @Test fun `an entity-expansion bomb is rejected`() {
        val xml = """<?xml version="1.0"?>
<!DOCTYPE lolz [<!ENTITY lol "lol"><!ENTITY lol2 "&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;">]>
<bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL" id="d"><bpmn:process id="p" name="&lol2;"/></bpmn:definitions>"""
        try {
            BpmnArchive.read(xml)
            fail("expected a refusal")
        } catch (_: BpmnArchive.UnsafeBpmnException) {
        }
    }

    @Test fun `a legacy aarso-namespace file written before this change still loads`() {
        // The pre-rename namespace is a read path that must never break (CLAUDE.md legacy reads).
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
<bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL" xmlns:aarso="https://aarso.dev/bpmn" id="defs_l" targetNamespace="https://aarso.dev/loops">
  <bpmn:process id="l" name="Legacy" isExecutable="false">
    <bpmn:startEvent id="start" name="Start"><bpmn:outgoing>e1</bpmn:outgoing></bpmn:startEvent>
    <bpmn:serviceTask id="t" name="T">
      <bpmn:extensionElements><aarso:meta systemPrompt="one line" model="m"/></bpmn:extensionElements>
    </bpmn:serviceTask>
    <bpmn:endEvent id="end" name="End"/>
    <bpmn:sequenceFlow id="e1" sourceRef="start" targetRef="t"/>
    <bpmn:sequenceFlow id="e2" sourceRef="t" targetRef="end"/>
  </bpmn:process>
</bpmn:definitions>"""
        val g = BpmnArchive.read(xml)
        assertEquals("one line", g.node("t")!!.ext["systemPrompt"])
        assertEquals(2, g.edges.size)
    }
}
