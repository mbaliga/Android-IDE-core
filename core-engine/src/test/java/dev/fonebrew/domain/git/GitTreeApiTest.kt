package dev.fonebrew.domain.git

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GitTreeApiTest {

    private val gh = GitHost(
        id = "h", displayName = "proj",
        kind = GitHostKind.GITHUB, baseUrl = "https://api.github.com",
        owner = "me", repo = "proj", branch = "main",
        authorName = "Me", authorEmail = "me@example.com",
    )
    private val gitea = gh.copy(kind = GitHostKind.GITEA, baseUrl = "https://git.example.org")

    @Test fun `getRef uses git ref on GitHub and git refs on Gitea`() {
        assertTrue(GitTreeApi.getRef(gh, "t").url.endsWith("/repos/me/proj/git/ref/heads/main"))
        assertTrue(GitTreeApi.getRef(gitea, "t").url.endsWith("/api/v1/repos/me/proj/git/refs/heads/main"))
    }

    private val folders = mapOf(
        "ROOT" to """{"tree":[{"path":"gradlew","mode":"100755","type":"blob","sha":"1"},{"path":"a.txt","mode":"100644","type":"blob","sha":"2"},{"path":"tools","mode":"040000","type":"tree","sha":"T"},{"path":"link","mode":"120000","type":"blob","sha":"3"},{"path":"inner","mode":"160000","type":"commit","sha":"4"}]}""",
        "T" to """{"tree":[{"path":"deploy.sh","mode":"100755","type":"blob","sha":"5"},{"path":"old.sh","mode":"100664","type":"blob","sha":"6"}]}""",
        "CUT" to """{"tree":[{"path":"a.txt","mode":"100644","type":"blob","sha":"2"}],"truncated":true}""",
    )
    private fun modes(vararg paths: String, root: String = "ROOT", read: MutableList<String> = ArrayList()) =
        kotlinx.coroutines.runBlocking { GitTreeApi.modes(root, paths.toList()) { read += it; folders.getValue(it) } }

    @Test fun `a program stays one, a new file is plain, and each folder is read once`() {
        val read = ArrayList<String>()
        val m = modes("gradlew", "a.txt", "tools/deploy.sh", "tools/old.sh", "tools/new.sh", "fresh/x/y.sh", read = read)
        assertEquals(mapOf("gradlew" to "100755", "a.txt" to "100644", "tools/deploy.sh" to "100755", "tools/old.sh" to "100644"), m)
        assertEquals(listOf("ROOT", "T"), read)
        val tree = JSONObject(GitTreeApi.createTree(gh, "ROOT", listOf("tools/deploy.sh" to "x", "tools/new.sh" to "y"), "t", modes = m).body!!).getJSONArray("tree")
        assertEquals(listOf("100755", "100644"), (0..1).map { tree.getJSONObject(it).getString("mode") })
        assertTrue(GitTreeApi.getTree(gh, "ROOT", "t").url.endsWith("/repos/me/proj/git/trees/ROOT"))
    }

    @Test fun `a link, a project inside and a folder are never turned into a file`() {
        for ((p, why) in listOf("link" to "a link to another file", "inner" to "a project inside this one", "tools" to "a folder there")) {
            val e = runCatching { modes("a.txt", p) }.exceptionOrNull() as GitTreeApi.NotAFile
            assertEquals("$p is $why, so it can't be written as a file. Leave it out.", e.message)
        }
    }

    @Test fun `a folder that comes cut short is not taken as the whole of it`() {
        assertEquals(mapOf("a.txt" to "100644"), modes("a.txt", root = "CUT"))
        assertTrue(runCatching { modes("z.txt", root = "CUT") }.isFailure)
    }

    @Test fun `createTree carries base_tree and one blob entry per file`() {
        val req = GitTreeApi.createTree(gh, "BASE", listOf("a.txt" to "hello", "dir/b.kt" to "fun x()"), "t")
        assertEquals("POST", req.method)
        assertTrue(req.url.endsWith("/git/trees"))
        val body = JSONObject(req.body!!)
        assertEquals("BASE", body.getString("base_tree"))
        val tree = body.getJSONArray("tree")
        assertEquals(2, tree.length())
        assertEquals("a.txt", tree.getJSONObject(0).getString("path"))
        assertEquals("100644", tree.getJSONObject(0).getString("mode"))
        assertEquals("blob", tree.getJSONObject(0).getString("type"))
        assertEquals("hello", tree.getJSONObject(0).getString("content"))
    }

    @Test fun `createCommit references tree and parent`() {
        val req = GitTreeApi.createCommit(gh, "msg", "TREE", "PARENT", "t")
        val body = JSONObject(req.body!!)
        assertEquals("msg", body.getString("message"))
        assertEquals("TREE", body.getString("tree"))
        assertEquals("PARENT", body.getJSONArray("parents").getString(0))
    }

    @Test fun `updateRef patches the branch ref without force`() {
        val req = GitTreeApi.updateRef(gh, "NEW", "t")
        assertEquals("PATCH", req.method)
        assertTrue(req.url.endsWith("/git/refs/heads/main"))
        val body = JSONObject(req.body!!)
        assertEquals("NEW", body.getString("sha"))
        assertEquals(false, body.getBoolean("force"))
    }

    @Test fun `auth header differs by host kind`() {
        assertEquals("Bearer t", GitTreeApi.getRef(gh, "t").headers["Authorization"])
        assertEquals("token t", GitTreeApi.getRef(gitea, "t").headers["Authorization"])
    }
}
