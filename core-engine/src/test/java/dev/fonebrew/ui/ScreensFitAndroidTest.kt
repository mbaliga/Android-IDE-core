// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.DataInputStream
import java.io.File
import java.util.zip.ZipFile

/**
 * Android gives one function 255 easy places to keep things in. A screen compiled past that builds and
 * passes every other test, and then closes the app when it opens (a VerifyError). This counts the places
 * each function under ui/ asks for, so that it is found here and not on a phone.
 */
@RunWith(Parameterized::class)
class ScreensFitAndroidTest(private val name: String, private val places: Int) {
    @Test fun fits() = assertTrue("$name asks for $places places: split it up", places <= MOST)

    companion object {
        private const val MOST = 235

        /** The ten biggest, each a test of its own, so that the log of a failed run says which one and how big. */
        @JvmStatic @Parameterized.Parameters(name = "{0} {1}")
        fun biggest(): List<Array<Any>> {
            val seen = ArrayList<Pair<String, Int>>()
            eachClass { bytes -> methods(bytes) { name, places -> seen += name to places } }
            check(seen.any { it.first.endsWith("ChatScreenKt.ChatScreen") }) { "the screens weren't found" }
            return seen.sortedByDescending { it.second }.take(10).map { arrayOf(it.first.removePrefix("dev.fonebrew.ui."), it.second) }
        }

        private fun eachClass(use: (DataInputStream) -> Unit) {
            val home = File(Class.forName("dev.fonebrew.ui.ChatScreenKt").protectionDomain!!.codeSource.location.toURI())
            if (home.isDirectory) File(home, "dev/fonebrew/ui").walkTopDown().filter { it.extension == "class" }.forEach { f -> f.inputStream().buffered().use { use(DataInputStream(it)) } }
            else ZipFile(home).use { z -> z.entries().asSequence().filter { it.name.startsWith("dev/fonebrew/ui/") && it.name.endsWith(".class") }.forEach { e -> z.getInputStream(e).buffered().use { use(DataInputStream(it)) } } }
        }

        /** Reads just enough of a class file to say how many places each function keeps. */
        private fun methods(d: DataInputStream, found: (name: String, places: Int) -> Unit) {
            check(d.readInt() == 0xCAFEBABE.toInt()); d.readInt()
            val n = d.readUnsignedShort(); val text = arrayOfNulls<String>(n); val classes = IntArray(n)
            var i = 1
            while (i < n) {
                when (val tag = d.readUnsignedByte()) {
                    1 -> text[i] = d.readUTF()
                    7 -> classes[i] = d.readUnsignedShort()
                    8, 16, 19, 20 -> d.readUnsignedShort()
                    15 -> { d.readUnsignedByte(); d.readUnsignedShort() }
                    3, 4, 9, 10, 11, 12, 17, 18 -> d.readInt()
                    5, 6 -> { d.readLong(); i++ }
                    else -> error("tag $tag")
                }
                i++
            }
            d.readUnsignedShort(); val self = text[classes[d.readUnsignedShort()]]!!.replace('/', '.'); d.readUnsignedShort()
            repeat(d.readUnsignedShort()) { d.readUnsignedShort() }
            fun skip() { d.readUnsignedShort(); d.skipNBytes(d.readInt().toLong()) }
            repeat(d.readUnsignedShort()) { d.readInt(); d.readUnsignedShort(); repeat(d.readUnsignedShort()) { skip() } }
            repeat(d.readUnsignedShort()) {
                d.readUnsignedShort(); val name = text[d.readUnsignedShort()]; d.readUnsignedShort()
                repeat(d.readUnsignedShort()) {
                    val what = text[d.readUnsignedShort()]; val size = d.readInt()
                    if (what == "Code") { d.readUnsignedShort(); found("$self.$name", d.readUnsignedShort()); d.skipNBytes(size - 4L) } else d.skipNBytes(size.toLong())
                }
            }
        }
    }
}
