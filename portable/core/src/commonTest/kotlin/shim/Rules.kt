// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch")
package org.junit.rules
import java.io.File
class TemporaryFolder {
    val root: File by lazy { java.nio.file.Files.createTempDirectory("junit").toFile() }
    fun create() {}
    fun delete() { root.deleteRecursively() }
    fun newFile(): File = File.createTempFile("junit", null, root)
    fun newFile(n: String): File = File(root, n).also { it.createNewFile() }
    fun newFolder(): File = java.nio.file.Files.createTempDirectory(root.toPath(), "junit").toFile()
    fun newFolder(vararg n: String): File = File(root, n.joinToString("/")).also { it.mkdirs() }
}

/** Nothing calls a rule here, so a test class calls [up] and [down] itself. */
open class TestWatcher {
    protected open fun starting(description: org.junit.runner.Description) {}
    protected open fun finished(description: org.junit.runner.Description) {}
    fun up() = starting(org.junit.runner.Description())
    fun down() = finished(org.junit.runner.Description())
}
