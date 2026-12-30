// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.loop

import dev.fonebrew.domain.loop.LoopCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LoopCommandYesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val file by lazy { File(tmp.root, "loops/commands-allowed.json") }
    private val make = LoopCommand("make \"all\"\n&& ls", "phone", "p1", "app")

    @Test fun `a yes is still there after the app has been closed, and only for its own loop`() {
        LoopCommandYes(file).allow("a", listOf(make, make))
        val again = LoopCommandYes(file)
        assertEquals(listOf(make), again.of("a"))
        assertTrue(again.of("b").isEmpty() && again.keys(null).isEmpty())
    }

    @Test fun `it can be taken back, one by one or with the loop`() {
        val yes = LoopCommandYes(file); val ls = make.copy(command = "ls")
        yes.allow("a", listOf(make)); yes.allow("a", listOf(ls)); yes.allow("b", listOf(ls))
        yes.takeBack("a", make)
        assertEquals(listOf(ls), LoopCommandYes(file).of("a"))
        yes.forget("a")
        assertEquals(setOf("b"), LoopCommandYes(file).kept.value.keys)
    }

    @Test fun `one whose project isn't here is never kept, and a file that can't be read is no yes`() {
        LoopCommandYes(file).allow("a", listOf(make.copy(projectId = null)))
        assertTrue(LoopCommandYes(file).kept.value.isEmpty())
        file.parentFile!!.mkdirs(); file.writeText("{\"a\":[{\"command\":\"x\"}]}")
        assertTrue(LoopCommandYes(file).kept.value.isEmpty())
    }
}
