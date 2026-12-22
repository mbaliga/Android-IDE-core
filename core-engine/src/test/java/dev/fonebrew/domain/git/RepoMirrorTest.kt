package dev.fonebrew.domain.git

import dev.fonebrew.domain.gitcore.GitTestSupport
import dev.fonebrew.domain.gitcore.Identity
import dev.fonebrew.domain.gitcore.JvmFileSystem
import dev.fonebrew.domain.gitcore.client.GitClient
import dev.fonebrew.domain.gitcore.client.GitClientException
import dev.fonebrew.domain.gitcore.client.GitFailure
import dev.fonebrew.domain.gitcore.transport.GitHttpFixture
import dev.fonebrew.domain.gitcore.transport.JdkHttpTransport
import dev.fonebrew.domain.gitcore.transport.RemoteUrl
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Against a real Git server (git http-backend), the way GitLab, Bitbucket or your own machine answers. */
class RepoMirrorTest {
    private lateinit var server: GitHttpFixture

    @Before fun up() { assumeTrue(GitTestSupport.gitAvailable()); server = GitHttpFixture() }
    @After fun down() { if (::server.isInitialized) server.close() }

    private fun mirror(repo: String = "r.git", branch: String = "main", dir: File = GitTestSupport.tempDir("mirror")) =
        mirrorOf(server, repo, branch, dir)

    private fun git(vararg a: String) = GitTestSupport.git(server.bare("r.git"), *a).trim()

    @Test fun `the first commit in an empty repository makes the branch`() = runBlocking {
        server.createBare("r.git")
        val m = mirror()
        m.refresh()
        assertNull(m.list(""))
        m.commit(mapOf("a/b/one.txt" to "1\n".toByteArray(), "two.txt" to "2\n".toByteArray()), "Start")
        assertEquals("a/b/one.txt\ntwo.txt", git("ls-tree", "-r", "--name-only", "main"))
        assertEquals("Start", git("log", "--format=%s", "main"))
        assertEquals("Me <me@example.org>", git("log", "--format=%an <%ae>", "main"))
        assertEquals("", git("fsck", "--strict"))
        assertEquals(listOf("a", "two.txt"), m.list("")!!.map { it.name })
        assertEquals("1\n", String(m.read("a/b/one.txt")!!))
    }

    @Test fun `later commits keep what they do not touch, and a file can go`() = runBlocking {
        server.createBare("r.git")
        val m = mirror().also { it.refresh() }
        m.commit(mapOf("src/a.kt" to "a".toByteArray(), "src/b.kt" to "b".toByteArray(), "docs/x.md" to "x".toByteArray()), "One")
        m.commit(mapOf("src/a.kt" to "aa".toByteArray(), "docs/x.md" to null), "Two")
        assertEquals("src/a.kt\nsrc/b.kt", git("ls-tree", "-r", "--name-only", "main"))
        assertEquals("aa", git("show", "main:src/a.kt"))
        assertEquals("2", git("rev-list", "--count", "main"))
        assertNull("nothing to say, nothing pushed", m.commit(mapOf("src/a.kt" to "aa".toByteArray()), "Same"))
    }

    @Test fun `a new branch starts from the one being read and leaves it alone`() = runBlocking {
        server.createBare("r.git")
        val m = mirror().also { it.refresh() }
        m.commit(mapOf("a" to "1".toByteArray()), "One")
        val id = m.commit(mapOf("a" to "2".toByteArray()), "Try", toBranch = "fonebrew/try-1")
        assertEquals(id, git("rev-parse", "fonebrew/try-1"))
        assertEquals("1", git("show", "main:a"))
        assertEquals(git("rev-parse", "main"), git("rev-parse", "fonebrew/try-1^"))
    }

    @Test fun `someone else pushing first is said, never overwritten`() = runBlocking {
        server.createBare("r.git")
        val mine = mirror().also { it.refresh() }
        mine.commit(mapOf("a" to "1".toByteArray()), "One")
        val theirs = mirror().also { it.refresh() }
        theirs.commit(mapOf("b" to "2".toByteArray()), "Theirs")
        val refused = runCatching { mine.commit(mapOf("c" to "3".toByteArray()), "Mine") }.exceptionOrNull()
        assertTrue("$refused", (refused as? GitClientException)?.failure is GitFailure.NonFastForward)
        mine.refresh()
        mine.commit(mapOf("c" to "3".toByteArray()), "Mine")
        assertEquals("a\nb\nc", git("ls-tree", "-r", "--name-only", "main"))
        assertEquals("One\nTheirs\nMine", git("log", "--reverse", "--format=%s", "main"))
    }

    @Test fun `a long history is not fetched, and a half cleared copy is made again`() = runBlocking {
        val bare = server.createBare("r.git")
        val m = mirror().also { it.refresh() }
        repeat(30) { m.commit(mapOf("n.txt" to "$it".toByteArray()), "n $it") }
        GitTestSupport.git(bare, "gc", "-q")
        val dir = GitTestSupport.tempDir("fresh")
        val fresh = mirror(dir = dir).also { it.refresh() }
        assertEquals("29", String(fresh.read("n.txt")!!))
        assertEquals("only the newest commit, its folder and its file", 3, dir.walk().filter { it.extension == "idx" }.sumOf { countIn(it) })
        fresh.commit(mapOf("n.txt" to "30".toByteArray()), "from a copy without history")
        assertEquals("32", GitTestSupport.git(bare, "rev-list", "--count", "main").trim().let { (it.toInt() + 1).toString() })
        File(dir, "objects").deleteRecursively()
        fresh.refresh()
        assertEquals("30", String(fresh.read("n.txt")!!))
    }

    private fun countIn(idx: File): Int = idx.readBytes().let { b -> val o = 8 + 255 * 4; ((b[o].toInt() and 255) shl 24) or ((b[o + 1].toInt() and 255) shl 16) or ((b[o + 2].toInt() and 255) shl 8) or (b[o + 3].toInt() and 255) }

    @Test fun `paths that would leave the repository are refused`() = runBlocking {
        server.createBare("r.git")
        val m = mirror().also { it.refresh() }
        for (bad in listOf("../x", "a/../../x", ".git/config", "a/.GIT/x", "")) {
            assertTrue(bad, runCatching { m.commit(mapOf(bad to "x".toByteArray()), "no") }.exceptionOrNull() is IllegalArgumentException)
        }
    }
}

internal fun mirrorOf(server: GitHttpFixture, repo: String, branch: String, dir: File): RepoMirror {
    val fs = JvmFileSystem()
    return RepoMirror(
        fs, dir.path,
        GitClient(fs, { u -> JdkHttpTransport((u as RemoteUrl.Http).base) }),
        server.url(repo), branch, Identity("Me", "me@example.org"),
    )
}
