package dev.fonebrew.data.search

import dev.fonebrew.domain.search.LexicalSearch
import dev.fonebrew.domain.search.MatchedIn
import dev.fonebrew.domain.search.SearchDoc
import dev.fonebrew.domain.search.SearchKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchQueryTest {

    private companion object {
        const val NOW = 1_735_689_600_000L
        const val DAY = 24L * 60L * 60L * 1000L
    }

    private fun row(convId: String, titleRaw: String, bodyRaw: String, ageDays: Long) = SearchProjector.Row(
        convId = convId,
        title = titleRaw.lowercase(),
        snippet = "",
        body = bodyRaw.lowercase(),
        titleRaw = titleRaw,
        snippetRaw = "",
        bodyRaw = bodyRaw,
        updatedAt = NOW - ageDays * DAY,
        createdAt = NOW - ageDays * DAY,
        projectionVersion = SearchProjector.PROJECTION_VERSION,
        starred = false,
        archived = false,
        projectId = null,
        modelIds = "",
        turnCount = 2L,
        branchCount = 1L,
        hasImage = false,
        hasCode = false,
        costMinor = 0L,
        lastUsedAt = NOW - ageDays * DAY,
    )

    private fun index(database: SearchDatabase, rows: List<SearchProjector.Row>) {
        SearchIndexer.reindex(database, rows, nowMillis = NOW)
    }

    // ---- compileFtsQuery ----

    @Test fun `blank query compiles to null`() {
        assertEquals(null, SearchQuery.compileFtsQuery("   "))
    }

    @Test fun `each term becomes a quoted prefix match`() {
        assertEquals("\"gradle\"* \"cache\"*", SearchQuery.compileFtsQuery("Gradle CACHE"))
    }

    @Test fun `query syntax characters are neutralized by quoting`() {
        // Would otherwise be parsed as FTS5 operators/syntax if left unquoted.
        val compiled = SearchQuery.compileFtsQuery("OR -foo (bar")
        assertNotNull(compiled)
        assertTrue(compiled!!.contains("\"or\"*"))
        assertTrue(compiled.contains("\"-foo\"*") || compiled.contains("\"foo\"*")) // tokenizeQuery may drop the bare hyphen
    }

    // ---- brackets ----

    @Test fun `a choice in brackets beside another word finds what has both`() {
        val db = SearchDriverFactory.createInMemory().database
        index(db, listOf(row("c1", "trains and the bus", "x", 0), row("c2", "trains and a taxi", "x", 0), row("c3", "trains alone", "x", 0), row("c4", "a taxi alone", "x", 0)))
        assertEquals(setOf("c1", "c2"), SearchQuery.search(db, "trains (bus or taxi)", NOW).map { it.doc.id }.toSet())
        assertEquals(setOf("c1"), SearchQuery.search(db, "trains (bus or taxi) -taxi", NOW).map { it.doc.id }.toSet())
    }

    @Test fun `no way of putting words, brackets and signs together stops the search`() {
        val db = SearchDriverFactory.createInMemory().database
        index(db, listOf(row("c1", "trains and the bus", "x", 0)))
        val parts = listOf("trains", "\"the bus\"", "tra*", "(bus or taxi)", "((bus or taxi) trains)", "-taxi", "-(bus or taxi)", "or", "&", "(", "\"", "?bus", "is:starred")
        for (a in parts) for (b in parts) for (c in parts) SearchQuery.search(db, "$a $b $c", NOW)
    }

    // ---- search: no results / blank ----

    @Test fun `blank query returns no results`() {
        val db = SearchDriverFactory.createInMemory().database
        index(db, listOf(row("c1", "gradle build", "cache miss", 0)))
        assertTrue(SearchQuery.search(db, "   ", NOW).isEmpty())
    }

    @Test fun `no matching candidates returns empty`() {
        val db = SearchDriverFactory.createInMemory().database
        index(db, listOf(row("c1", "gradle build", "cache miss", 0)))
        assertTrue(SearchQuery.search(db, "zzz_nonexistent", NOW).isEmpty())
    }

    // ---- search: basic correctness ----

    @Test fun `finds a matching conversation and reports title match`() {
        val db = SearchDriverFactory.createInMemory().database
        index(
            db,
            listOf(
                row("hit", "kotlin coroutines", "misc", 0),
                row("miss", "weather today", "sunny", 0),
            ),
        )
        val hits = SearchQuery.search(db, "kotlin", NOW)
        assertEquals(1, hits.size)
        assertEquals("hit", hits[0].doc.id)
        assertEquals(MatchedIn.TITLE, hits[0].matchedIn)
        assertNotNull(hits[0].explanation)
    }

    @Test fun `prefix matching finds partial-word queries`() {
        val db = SearchDriverFactory.createInMemory().database
        index(db, listOf(row("c1", "gradle build cache", "invalidated", 0)))
        val hits = SearchQuery.search(db, "grad", NOW)
        assertEquals(1, hits.size)
        assertEquals("c1", hits[0].doc.id)
    }

    // ---- Doc §13 test 12: semantic-off reduces exactly to LexicalSearch's own ordering ----

    @Test fun `ordering matches LexicalSearch run directly over the same documents`() {
        val rows = listOf(
            row("titled", "gradle build cache", "notes", 0),
            row("content-only", "misc conversation", "gradle build cache discussion", 0),
            row("stale", "gradle build cache", "old notes", 400),
            row("unrelated", "weather forecast", "sunny and warm", 0),
        )
        val db = SearchDriverFactory.createInMemory().database
        index(db, rows)

        val query = "gradle build cache"
        val viaSearchQuery = SearchQuery.search(db, query, NOW)

        val docsDirect = rows.map { r ->
            SearchDoc(
                id = r.convId,
                title = r.titleRaw,
                snippet = r.snippetRaw,
                body = r.bodyRaw,
                lastActivityMillis = r.updatedAt,
                kind = SearchKind.TEXT,
            )
        }
        val viaLexicalSearchDirect = LexicalSearch.search(docsDirect, query, NOW)

        assertEquals(viaLexicalSearchDirect.map { it.doc.id }, viaSearchQuery.map { it.doc.id })
        assertEquals(viaLexicalSearchDirect.map { it.score }, viaSearchQuery.map { it.score })
        // "unrelated" never matches either path.
        assertTrue(viaSearchQuery.none { it.doc.id == "unrelated" })
    }

    @Test fun `recency ordering is preserved through the FTS candidate path`() {
        val db = SearchDriverFactory.createInMemory().database
        index(
            db,
            listOf(
                row("old", "alpha project notes", "x", 30),
                row("new", "alpha project notes", "x", 0),
            ),
        )
        val hits = SearchQuery.search(db, "alpha", NOW)
        assertEquals(listOf("new", "old"), hits.map { it.doc.id })
    }

    @Test fun `result limit is respected`() {
        val db = SearchDriverFactory.createInMemory().database
        index(db, (1..10).map { row("c$it", "gradle build $it", "cache", 0) })
        val hits = SearchQuery.search(db, "gradle", NOW, resultLimit = 3)
        assertEquals(3, hits.size)
    }

    // ---- query-centred previews (QuerySnippet + FTS5 snippet()) ----

    @Test fun `the result snippet is centred on the match, not on the start of the conversation`() {
        // The old behaviour showed snippet_raw — text chosen at index time, before any query
        // existed — so a hit deep in a conversation displayed a preview without the search term
        // anywhere in it.
        val lead = "Opening chatter with nothing to do with it. ".repeat(8)
        val bodyRaw = lead + "The gradle build cache was invalidated by the annotation processor."
        val db = SearchDriverFactory.createInMemory().database
        index(db, listOf(row("c1", "unrelated title", bodyRaw, 0)))

        val hit = SearchQuery.search(db, "gradle", NOW).single()
        assertTrue(hit.doc.snippet, hit.doc.snippet.contains("gradle", ignoreCase = true))
        assertTrue(hit.doc.snippet.length < bodyRaw.length)
    }

    @Test fun `centring the preview does not move a single result`() {
        // The replacement happens after ranking, so ordering and scores must be untouched — this
        // is the same assertion as the golden-ordering test, restated as the property that
        // matters for this change.
        val rows = listOf(
            row("titled", "gradle build cache", "notes", 0),
            row("content-only", "misc conversation", "gradle build cache discussion", 0),
            row("stale", "gradle build cache", "old notes", 400),
        )
        val db = SearchDriverFactory.createInMemory().database
        index(db, rows)
        val docsDirect = rows.map { r ->
            SearchDoc(r.convId, r.titleRaw, r.snippetRaw, r.bodyRaw, r.updatedAt, SearchKind.TEXT)
        }
        val viaSearchQuery = SearchQuery.search(db, "gradle build cache", NOW)
        val direct = LexicalSearch.search(docsDirect, "gradle build cache", NOW)
        assertEquals(direct.map { it.doc.id }, viaSearchQuery.map { it.doc.id })
        assertEquals(direct.map { it.score }, viaSearchQuery.map { it.score })
    }

    @Test fun `a facet-only query keeps the index-time snippet`() {
        // No lexical term to centre on; inventing a window would be worse than the projection.
        val db = SearchDriverFactory.createInMemory().database
        val projected = "the projected opening line"
        index(
            db,
            listOf(
                row("c1", "notes", "a body about gradle", 0)
                    .copy(snippet = projected, snippetRaw = projected),
            ),
        )
        val hit = SearchQuery.search(db, "turns:2", NOW).single()
        assertEquals(projected, hit.doc.snippet)
    }

    @Test fun `multilingual query matches the segmented multilingual body`() {
        val db = SearchDriverFactory.createInMemory().database
        index(db, listOf(row("hi", "नमस्ते दुनिया", "बातचीत", 0)))
        val hits = SearchQuery.search(db, "नमस्ते", NOW)
        assertEquals(1, hits.size)
        assertEquals("hi", hits[0].doc.id)
    }
}
