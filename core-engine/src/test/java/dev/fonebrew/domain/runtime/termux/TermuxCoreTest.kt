package dev.fonebrew.domain.runtime.termux

import dev.fonebrew.contracts.execution.ExecutionTargetType
import dev.fonebrew.domain.runtime.RuntimeAvailability
import dev.fonebrew.domain.runtime.RuntimeCapability
import dev.fonebrew.domain.runtime.RuntimeProfileRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Duration
import java.time.Instant

class TermuxCoreTest {
    @Test fun `prefix and home variables are expanded without eval and everything else is refused`() {
        assertEquals("${TermuxPaths.PREFIX}/bin/sh", TermuxPaths.normalizeExecutable("\$PREFIX/bin/sh"))
        assertEquals("${TermuxPaths.PREFIX}/bin/python", TermuxPaths.normalizeExecutable("\${PREFIX}/bin/python"))
        assertEquals("${TermuxPaths.HOME}/bin/tool", TermuxPaths.normalizeExecutable("~/bin/tool"))
        assertEquals("${TermuxPaths.HOME}/x", TermuxPaths.normalizeExecutable("\$HOME/x"))
        assertEquals("/system/bin/sh", TermuxPaths.normalizeExecutable("/system/bin/sh"))
        for (bad in listOf("\$OTHER/bin/sh", "\$(id)", "`id`", "bin/sh", "/etc/passwd", "${TermuxPaths.PREFIX}/../../x", "\$PREFIX/bin/../../x", "/data/data/other.app/files/x", "~root/x", "\$PREFIX/bin/s\nh", "\$PREFIX/bin/\$X")) {
            try { TermuxPaths.normalizeExecutable(bad); fail("accepted <$bad>") } catch (_: IllegalArgumentException) {}
        }
        assertEquals(TermuxPaths.HOME, TermuxPaths.normalizeWorkDir(null)); assertEquals(TermuxPaths.HOME, TermuxPaths.normalizeWorkDir("~"))
        assertEquals("${TermuxPaths.HOME}/p", TermuxPaths.normalizeWorkDir("~/p"))
        try { TermuxPaths.normalizeWorkDir("/etc"); fail() } catch (_: IllegalArgumentException) {}
    }

    @Test fun `single quoting is exact for the awkward bytes`() {
        assertEquals("'it'\\''s'", ShellQuote.one("it's")); assertEquals("''", ShellQuote.one(""))
        assertEquals("'a' 'b c'", ShellQuote.join(listOf("a", "b c")))
        try { ShellQuote.one("a\u0000b"); fail() } catch (_: IllegalArgumentException) {}
    }

    @Test fun `ids are 128 random bits - no collisions - and results correlate only by id plus nonce shape`() {
        val ids = HashSet<String>(); repeat(50_000) { assertTrue(ids.add(TermuxCorrelation.newId())) }
        assertTrue(ids.all(TermuxCorrelation::isValidId))
        val codes = HashSet<Int>(); repeat(10_000) { assertTrue("request codes never repeat", codes.add(TermuxCorrelation.nextRequestCode())) }
        val id = TermuxCorrelation.newId()
        assertEquals(id, TermuxCorrelation.idFromUri(TermuxCorrelation.resultUri(id)))
        for (bad in listOf(null, "", "http://x/result/$id", "fonebrew-termux://result/../$id", "fonebrew-termux://result/${id.uppercase()}", "fonebrew-termux://result/${id}x")) assertNull(bad, TermuxCorrelation.idFromUri(bad))
    }

    @Test fun `the plugin status and the command's exit status are separate channels and both must be ok`() {
        val ok = TermuxPluginResult.parse(err = -1, errmsg = "", exitCode = 0)         // Activity.RESULT_OK is -1: plugin ran the command
        assertTrue(ok.pluginOk); assertTrue(TermuxPluginResult.succeeded(ok))
        val cmdFailed = TermuxPluginResult.parse(-1, "", 3)
        assertTrue(cmdFailed.pluginOk); assertFalse(TermuxPluginResult.succeeded(cmdFailed)); assertEquals(3, cmdFailed.exitCode)
        val pluginFailed = TermuxPluginResult.parse(2, "permission denied", 0)         // exit 0 does not rescue a plugin error
        assertFalse(pluginFailed.pluginOk); assertFalse(TermuxPluginResult.succeeded(pluginFailed)); assertEquals("permission denied", pluginFailed.pluginMessage)
        assertFalse("a missing err channel is not success", TermuxPluginResult.parse(null, null, 0).pluginOk)
        assertTrue(TermuxRunResult(true, 0, "", "").ok); assertFalse(TermuxRunResult(true, 1, "", "").ok); assertFalse(TermuxRunResult.unreachable("x").ok)
    }

    @Test fun `the runtime profile is earned per capability, uses the device architecture, and goes stale`() = runBlocking<Unit> {
        var clock = Instant.parse("2026-12-02T10:00:00Z")
        val probe = TermuxProbe.parse("arch=aarch64\nruntime=Linux 5.10\nfree=1000000\ncap.shell=ok\ncap.git=ok\ncap.python=ok\ncap.node=fail\ncap.clang=absent\ncap.browser=ok\ncap.webdriver=ok\ncap.selenium=fail\nver.git=git version 2.4\n")
        val reg = RuntimeProfileRegistry(readinessHint = { null }, probe = { probe }, now = { clock }, ttl = Duration.ofMinutes(30))
        assertEquals(RuntimeAvailability.NEEDS_SETUP, reg.current().availability)              // never probed: not ready
        val p = reg.refreshTermux()
        assertEquals(RuntimeAvailability.READY, p.availability)
        assertTrue(RuntimeCapability.GIT in p.capabilities && RuntimeCapability.PYTHON in p.capabilities)
        assertFalse("a broken node is not a node", RuntimeCapability.NODE in p.capabilities)
        assertFalse(RuntimeCapability.NATIVE_TOOLCHAIN in p.capabilities)
        assertFalse("selenium needs all three", RuntimeCapability.SELENIUM in p.capabilities)
        assertTrue("aarch64" in p.architectures); assertEquals(ExecutionTargetType.LOCAL_ANDROID, p.executionTargetType)
        assertEquals("git version 2.4", reg.termuxReceipt.value!!.packageVersions.single().version)
        clock = clock.plus(Duration.ofMinutes(31))
        assertEquals("a probe is an observation, not a promise", RuntimeAvailability.NEEDS_SETUP, reg.current().availability)
        val unready = RuntimeProfileRegistry(readinessHint = { "Termux is not installed" }, probe = { error("must not probe") })
        assertEquals("Termux is not installed", unready.refreshTermux().setupHint)
    }
}
