// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.workspace.tree

import java.nio.file.Path

/** Nothing but this app can change the files in its own folder on an iPhone, so there is nothing to watch for. */
class DirectoryWatcher(debounceMs: Long = 150L, pollMs: Long = 2_000L, useWatchService: Boolean = false, private val sink: (List<FsEvent>) -> Unit) : AutoCloseable {
    fun watch(dirRel: String, dir: Path): Boolean = true
    fun unwatch(dirRel: String) {}
    override fun close() {}
}
