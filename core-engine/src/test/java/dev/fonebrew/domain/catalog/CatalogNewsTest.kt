package dev.fonebrew.domain.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class CatalogNewsTest {
    private fun model(id: String, url: String? = "https://example.org/$id.gguf", kind: RemoteCatalogKind = RemoteCatalogKind.LLM_GGUF) =
        RemoteCatalogEntry(id, "Model $id", kind, null, null, null, null, 1, url, null, null, null, true, null, null)

    private fun list(date: String, vararg m: RemoteCatalogEntry) = RemoteModelCatalog(1, date, m.toList())

    @Test fun `the newer list wins, wherever it came from`() {
        val old = list("2026-07-11", model("a"))
        val new = list("2026-07-22", model("a"))
        assertSame(new, CatalogNews.newer(fetched = new, bundled = old))
        assertSame("an update of the app can carry a newer one", new, CatalogNews.newer(fetched = old, bundled = new))
        assertSame(old, CatalogNews.newer(null, old))
        assertSame(old, CatalogNews.newer(list("2027-01-01"), old))
    }

    @Test fun `its date reads like one`() {
        assertEquals("11 July 2026", CatalogNews.day("2026-07-11"))
        assertEquals("last summer", CatalogNews.day("last summer"))
    }

    @Test fun `it names what is new`() {
        val before = list("1", model("a"))
        assertEquals("One new model: Model b.", CatalogNews.line(before, list("2", model("a"), model("b"))))
        assertEquals("2 new models: Model b and Model c.", CatalogNews.line(before, list("2", model("a"), model("b"), model("c"))))
        assertEquals("4 new models.", CatalogNews.line(before, list("2", *"bcde".map { model("$it") }.toTypedArray())))
    }

    @Test fun `what can't be downloaded or run isn't news`() {
        val before = list("1", model("a"), model("b", url = null))
        assertEquals("Nothing new since the last list.", CatalogNews.line(before, list("2", model("a"), model("c", url = null), model("d", kind = RemoteCatalogKind.UNKNOWN))))
        assertEquals("One new model: Model b.", CatalogNews.line(before, list("2", model("a"), model("b"))))
    }
}
