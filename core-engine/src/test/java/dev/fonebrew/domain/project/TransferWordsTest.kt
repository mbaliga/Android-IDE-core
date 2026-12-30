// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.project

import dev.fonebrew.domain.gitcore.client.TransferEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TransferWordsTest {
    @Test fun `every step has words of its own, and none is a name out of the code`() {
        val all = listOf(
            TransferEvent.Connecting("origin"), TransferEvent.Counting("compressing", 40, "Compressing objects: 40%"), TransferEvent.RemoteMessage("Hello"),
            TransferEvent.Receiving(348_160, null), TransferEvent.ResolvingDeltas(9), TransferEvent.Verifying,
            TransferEvent.CheckingOut(false, null), TransferEvent.Packing(3), TransferEvent.Sending(3L shl 20),
        ).map(TransferWords::of)
        assertEquals(all.size, all.toSet().size)
        for (w in all) assertFalse(w, "TransferEvent" in w || "@" in w || Regex("[a-z][A-Z]").containsMatchIn(w))
        assertEquals("340 KB received", all[3]); assertEquals("3 MB sent", all.last())
        assertEquals("your Git host is getting it ready, 40%", all[1])
    }
}
