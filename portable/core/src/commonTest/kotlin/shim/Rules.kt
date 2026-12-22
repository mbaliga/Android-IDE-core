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
