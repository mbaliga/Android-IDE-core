// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.audit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditBookTest {
    private val id = AuditChecklist.default().first().id
    private fun AuditBook.status(project: String?) = checksFor(project).first { it.id == id }.status

    @Test fun `what is recorded for one project is not said of another`() {
        val b = AuditBook().mark("a", id, AuditStatus.PASSED, 5).mark(null, id, AuditStatus.FAILED, 6)
        assertEquals(AuditStatus.PASSED, b.status("a"))
        assertEquals(AuditStatus.PENDING, b.status("b"))
        assertEquals(AuditStatus.FAILED, b.status(null))
    }

    @Test fun `each record carries when it was made`() {
        val other = AuditChecklist.default()[1].id
        val b = AuditBook().mark("a", id, AuditStatus.PASSED, 5).mark("a", other, AuditStatus.SKIPPED, 9)
        assertEquals(5L, b.markOf("a", id)!!.atMs)
        assertEquals(9L, b.lastAt("a"))
        assertNull(b.lastAt("b")); assertNull(b.markOf("b", id))
    }

    @Test fun `the same outcome again takes it back and another replaces it`() {
        val once = AuditBook().mark("a", id, AuditStatus.PASSED, 5)
        assertEquals(AuditStatus.PENDING, once.mark("a", id, AuditStatus.PASSED, 6).status("a"))
        assertEquals(AuditMark(AuditStatus.FAILED, 6), once.mark("a", id, AuditStatus.FAILED, 6).markOf("a", id))
    }

    @Test fun `asking again is a new ask, not a taking back`() {
        val b = AuditBook().mark("a", id, AuditStatus.RUNNING, 5).mark("a", id, AuditStatus.RUNNING, 8)
        assertEquals(AuditMark(AuditStatus.RUNNING, 8), b.markOf("a", id))
    }

    @Test fun `clearing one project leaves the rest`() {
        val b = AuditBook().mark("a", id, AuditStatus.PASSED, 5).mark("b", id, AuditStatus.PASSED, 5).forget("a")
        assertNull(b.lastAt("a")); assertEquals(AuditStatus.PASSED, b.status("b"))
    }

    @Test fun `asking about a project names it`() {
        AuditChecklist.default().forEach { assertTrue(AuditChecklist.promptFor(it, "Tasklet").contains("Tasklet")) }
    }
}
