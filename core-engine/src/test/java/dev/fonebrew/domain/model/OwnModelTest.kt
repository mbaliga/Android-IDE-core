// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.model

import dev.fonebrew.domain.model.OwnModel.Address
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnModelTest {
    private fun found(text: String) = OwnModel.address(text) as? Address.Found ?: error("$text: ${(OwnModel.address(text) as Address.No).why}")
    private fun no(text: String) = (OwnModel.address(text) as Address.No).why

    @Test fun `the addresses people copy lead to the file`() {
        val file = "https://huggingface.co/org/repo-GGUF/resolve/main/Model-Q4_K_M.gguf"
        assertEquals(Address.Found(file, "Model-Q4_K_M.gguf"), found(file))
        assertEquals(Address.Found("$file?download=true", "Model-Q4_K_M.gguf"), found("  $file?download=true "))
        assertEquals(Address.Found(file, "Model-Q4_K_M.gguf"), found("https://huggingface.co/org/repo-GGUF/blob/main/Model-Q4_K_M.gguf"))
        assertEquals(file, found("huggingface.co/org/repo-GGUF/blob/main/Model-Q4_K_M.gguf#lfs").url)
        assertEquals("https://hf.co/a/b/resolve/refs%2Fpr%2F1/sub/m.gguf", found("https://hf.co/a/b/blob/refs%2Fpr%2F1/sub/m.gguf").url)
        // Only Hugging Face's own pages are changed.
        assertEquals("https://example.org/a/b/blob/main/m.gguf", found("https://example.org/a/b/blob/main/m.gguf").url)
        assertEquals("My model.gguf", found("https://example.org:8443/x/My%20model.GGUF?sig=a%2Bb").fileName)
        assertEquals("m.gguf", found("https://example.org/get?id=7&file=m.gguf").fileName)
    }

    @Test fun `when it can't be used it says why`() {
        assertEquals("Paste the address of a .gguf file.", no(" "))
        assertTrue("https://" in no("http://example.org/m.gguf"))
        assertTrue("space" in no("https://example.org/my model.gguf"))
        for (t in listOf("model", "ftp://example.org/m.gguf", "https://", "https://user@example.org/m.gguf")) assertTrue(t, "isn't an address" in no(t))
        assertTrue("Open Files" in no("https://huggingface.co/org/repo-GGUF"))
        assertTrue("ends in .gguf" in no("https://example.org/m.safetensors"))
        assertTrue("part 2 of 3" in no("https://huggingface.co/o/r/resolve/main/big-00002-of-00003.gguf"))
        assertNull(OwnModel.split("whole-00001-of-00001.gguf"))
    }

    @Test fun `a name can't lead out of the folder, and stays the person's own`() {
        assertEquals("Meine Übung v2.gguf", OwnModel.fileName("Meine Übung v2.gguf"))
        assertEquals("passwd.gguf", OwnModel.fileName("../../etc/passwd"))
        assertEquals("a_b.gguf", OwnModel.fileName("C:\\x\\a:b.GGUF"))
        assertEquals("hidden.gguf", OwnModel.fileName("..hidden.gguf"))
        for (n in listOf(null, "", "/", "..", ".gguf")) assertEquals("model.gguf", OwnModel.fileName(n))
        assertTrue(OwnModel.fileName("x".repeat(500)).length <= 125)
        assertEquals("m.gguf", OwnModel.unused("m.gguf", listOf("n.gguf")))
        assertEquals("m 3.gguf", OwnModel.unused("m.gguf", listOf("M.gguf", "m 2.gguf")))
    }

    private fun head(version: Int, tensors: Int, magic: String = "GGUF") =
        magic.toByteArray() + byteArrayOf(version.toByte(), 0, 0, 0) + byteArrayOf(tensors.toByte(), 0, 0, 0, 0, 0, 0, 0)

    @Test fun `the first bytes tell a model from anything else`() {
        assertNull(OwnModel.header(head(3, 9))); assertNull(OwnModel.header(head(2, 1)))
        assertNotNull(OwnModel.header(head(3, 9, "PK\u0003\u0004"))); assertNotNull(OwnModel.header(ByteArray(0))); assertNotNull(OwnModel.header("GGUF".toByteArray()))
        assertTrue("old kind" in OwnModel.header(head(1, 9))!!)
        assertTrue("can't use" in OwnModel.header(head(9, 9))!!)
        assertTrue("no model in this file" in OwnModel.header(head(3, 0))!!)
        // Written for a machine that counts the other way round.
        assertNotNull(OwnModel.header("GGUF".toByteArray() + byteArrayOf(0, 0, 0, 3) + ByteArray(8) { 1 }))
    }

    @Test fun `it says how much room is missing`() {
        assertNull(OwnModel.room(1_000_000_000, 5_000_000_000)); assertNull(OwnModel.room(-1, 0))
        assertEquals("It is 4.2 GB, and this phone has 900 MB free. Make some room and try again.", OwnModel.room(4_200_000_000, 900_000_000))
        assertNotNull("a phone filled to the brim stops working", OwnModel.room(1_000_000_000, 1_100_000_000))
    }
}
