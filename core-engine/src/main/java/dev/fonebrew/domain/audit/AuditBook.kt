// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.audit

/** How one check went, and when that was written down. */
data class AuditMark(val status: AuditStatus, val atMs: Long)

/**
 * What has been recorded against the [AuditChecklist], one project at a time, so what passed for one never
 * reads as said of another. A null project is work that isn't on this phone. Immutable; whoever holds it
 * decides how long it lasts.
 */
data class AuditBook(private val marks: Map<String?, Map<String, AuditMark>> = emptyMap()) {
    /** The whole checklist as it stands for [project]. */
    fun checksFor(project: String?): List<AuditCheck> {
        val mine = marks[project].orEmpty()
        return AuditChecklist.default().map { c -> mine[c.id]?.let { c.copy(status = it.status) } ?: c }
    }

    fun markOf(project: String?, checkId: String): AuditMark? = marks[project]?.get(checkId)

    /** The latest thing recorded for [project], or null when nothing is. */
    fun lastAt(project: String?): Long? = marks[project]?.values?.maxOfOrNull { it.atMs }

    /** Records an outcome. Saying the same outcome a second time takes it back. */
    fun mark(project: String?, checkId: String, status: AuditStatus, nowMs: Long): AuditBook {
        val mine = marks[project].orEmpty()
        val back = status == AuditStatus.PENDING || status != AuditStatus.RUNNING && mine[checkId]?.status == status
        return AuditBook(marks + (project to if (back) mine - checkId else mine + (checkId to AuditMark(status, nowMs))))
    }

    /** Clears [project], to begin again or because it is gone. */
    fun forget(project: String?): AuditBook = AuditBook(marks - project)
}
