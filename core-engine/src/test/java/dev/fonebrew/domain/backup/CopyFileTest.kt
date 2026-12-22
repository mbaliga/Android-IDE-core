package dev.fonebrew.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CopyFileTest {
    private val folders = setOf("images", "documents")

    @Test fun `what goes in comes out`() {
        val pic = File.createTempFile("pic", null).apply { writeBytes(byteArrayOf(1, 2, 3)); deleteOnExit() }
        val gone = File(pic.path + "-gone")
        val out = ByteArrayOutputStream()
        CopyFile.write(
            out, sequenceOf(CopyFile.PROFILE to "{}", "fonebrew/nodes/a.json" to "नमस्ते"),
            sequenceOf(CopyFile.Place("images", listOf("a.png")) to pic, CopyFile.Place("documents", listOf("ab12", "original.pdf")) to pic, CopyFile.Place("images", listOf("b.png")) to gone),
        )
        val texts = LinkedHashMap<String, String>(); val files = LinkedHashMap<String, List<Byte>>()
        CopyFile.read(out.toByteArray().inputStream(), folders, texts::put) { p, s -> files[CopyFile.nameOf(p)] = s.readBytes().toList() }
        assertEquals(mapOf(CopyFile.PROFILE to "{}", "fonebrew/nodes/a.json" to "नमस्ते"), texts)
        assertEquals(setOf("fonebrew/files/images/a.png", "fonebrew/files/documents/ab12/original.pdf"), files.keys)
        assertEquals(listOf<Byte>(1, 2, 3), files.values.first())
    }

    @Test fun `a name that leads anywhere else is not a place`() {
        for (bad in listOf(
            "fonebrew/files/images/../../databases/app.db", "fonebrew/files/images/..", "fonebrew/files/images/.hidden", "fonebrew/files/shared_prefs/x.xml",
            "fonebrew/files/images/a/b/c", "/fonebrew/files/images/a.png", "fonebrew/files/images/a\\b", "fonebrew/files/images/", "images/a.png", "fonebrew/files/images/a..b",
        )) assertNull(bad, CopyFile.placeOf(bad, folders))
        assertEquals(CopyFile.Place("images", listOf("a.png")), CopyFile.placeOf("fonebrew/files/images/a.png", folders))
    }

    @Test fun `an entry far larger than it should be stops the read`() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("fonebrew/nodes/huge.json"))
            val zeros = ByteArray(1 shl 20)
            repeat(65) { z.write(zeros) }
            z.closeEntry()
        }
        assertThrows(IOException::class.java) { CopyFile.read(out.toByteArray().inputStream(), folders, { _, _ -> }) { _, _ -> } }
    }
}
