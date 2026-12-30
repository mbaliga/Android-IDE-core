package dev.fonebrew.domain.execution

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MissingToolTest {
    private val jest = """{"scripts":{"test":"jest"},"devDependencies":{"jest":"^30"}}"""
    private fun find(cmd: String, out: String, pkg: String? = null, deps: Boolean = false, phone: Boolean = false) = MissingTool.find(cmd, out, phone, pkg, deps)

    @Test fun `every shell's way of saying it, with the line that brings the program`() {
        assertEquals("pkg install -y nodejs-lts npm", find("npm test", "sh: 1: npm: not found\n")!!.line)
        assertEquals("pkg install -y python python-pip && pip install pytest", find("pytest -q", "/data/data/com.termux/files/usr/bin/sh: pytest: not found")!!.line)
        assertEquals("pkg install -y rust", find("cargo test", "bash: line 1: cargo: command not found")!!.line)
        assertEquals("pkg install -y golang", find("cd x && go test ./...", "sh: 1: go: not found")!!.line)
        assertEquals("pkg install -y nodejs-lts", find("./run.sh", "/usr/bin/env: ‘node’: No such file or directory")!!.line)
        assertEquals("pkg install -y python python-pip", find("make test", "make: python3: No such file or directory\nmake: *** [Makefile:2: test] Error 127")!!.line)
        assertEquals("pkg install -y openjdk-17", find("./gradlew test", "\nERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH.\n")!!.line)
        assertTrue(find("npm test", "sh: 1: npm: not found")!!.words.contains("isn't installed. Paste this in Termux: pkg"))
    }

    @Test fun `python without pytest needs pytest only, and its own environment gets it there`() {
        assertEquals("pip install pytest", find("python -m pytest", "/data/data/com.termux/files/usr/bin/python: No module named pytest")!!.line)
        val own = find("python -m pytest", "/home/w/.venv/bin/python: No module named pytest")!!
        assertTrue(own.inProject); assertEquals("python -m pip install pytest", own.line)
    }

    @Test fun `packages of the project come from npm install, once`() {
        val m = find("npm test", "> jest\n\nsh: 1: jest: not found\n", jest)!!
        assertTrue(m.inProject); assertTrue(m.words, m.words.contains("npm install"))
        assertTrue(find("npm test", "Error: Cannot find module 'jest'", jest)!!.inProject)
        assertNull("they were there, so it is something else", find("npm test", "sh: 1: jest: not found", jest, deps = true))
        assertNull("it has just installed them", find("npm install && npm test", "sh: 1: jest: not found", jest))
    }

    @Test fun `what is wrong with the code stays a failure of the code`() {
        assertNull(find("python -m pytest", "E   ModuleNotFoundError: No module named 'shop'"))
        assertNull(find("npm test", "Error: Cannot find module './greet'", jest))
        assertNull(find("npm test", "Error: Cannot find module 'left-pad'", jest))
        assertNull(find("npm test", "Error: Cannot find module 'left-pad'"))
        assertNull(find("sh test.sh", "FAIL: user bob: not found"))
        assertNull(find("make test", "sh: 1: frobnicate: not found"))
        assertNull(find("./gradlew test", "3 tests completed, 1 failed"))
    }

    @Test fun `inside Fonebrew it points to Termux`() {
        val m = find("npm test", "sh: npm: inaccessible or not found", phone = true)!!
        assertTrue(m.words, m.words.contains("Run it in Termux instead"))
    }
}
