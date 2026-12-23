package dev.fonebrew.domain.git

import dev.fonebrew.domain.agent.PublishChoice
import dev.fonebrew.domain.agent.PublishPlanner
import dev.fonebrew.domain.builds.BuildsApi
import dev.fonebrew.domain.builds.CheckConclusion
import dev.fonebrew.domain.builds.CiTrigger
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.FileChange
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** GitLab, Bitbucket and a plain address: shapes from docs.gitlab.com and Atlassian's pages, read 22 Dec 2026. */
class OtherHostsTest {
    private fun host(kind: GitHostKind, base: String = "", owner: String = "group/sub", repo: String = "notes") =
        GitHost("h", "Mine", kind, base, owner, repo, "main", "Me", "me@example.org")

    private val lab = host(GitHostKind.GITLAB)
    private val ownLab = host(GitHostKind.GITLAB, "https://git.example.org/")
    private val bucket = host(GitHostKind.BITBUCKET, owner = "team")
    private val plain = host(GitHostKind.PLAIN, "git@box.example.org:me/notes.git", "me")
    private val sha = "a".repeat(40)

    private fun ready(b: GitBuild) = (b as GitBuild.Ready).request

    @Test fun `each host is reached at its own address`() {
        assertEquals("https://gitlab.com/group/sub/notes.git", lab.remoteUrl)
        assertEquals("https://git.example.org/group/sub/notes.git", ownLab.remoteUrl)
        assertEquals("https://bitbucket.org/team/notes.git", bucket.remoteUrl)
        assertEquals("git@box.example.org:me/notes.git", plain.remoteUrl)
        assertEquals("https://git.example.org/api/v4", GitContentsApi.apiBase(ownLab))
        assertTrue(runCatching { GitContentsApi.apiBase(plain) }.isFailure)
    }

    @Test fun `a merge request on GitLab names both branches, and a draft says so in its title`() {
        val r = ready(GitPullRequestApi.create(lab, "Fix it", "Why", "fonebrew/x", "main", "tok"))
        assertEquals("https://gitlab.com/api/v4/projects/group%2Fsub%2Fnotes/merge_requests", r.url)
        assertEquals("Bearer tok", r.headers["Authorization"])
        val b = JSONObject(r.body!!)
        assertEquals(listOf("Draft: Fix it", "fonebrew/x", "main", "Why"), listOf("title", "source_branch", "target_branch", "description").map { b.getString(it) })
        val made = GitPullRequestApi.parseCreated(201, """{"id":84,"iid":14,"title":"Draft: Fix it","state":"opened","draft":true,"web_url":"https://gitlab.com/group/sub/notes/-/merge_requests/14"}""")
        assertEquals(GitPullRequestApi.PullRequest(14, "https://gitlab.com/group/sub/notes/-/merge_requests/14", "open", draft = true, merged = false), (made as GitApiResult.Ok).value)
    }

    @Test fun `a pull request on Bitbucket is never called a draft`() {
        assertTrue(GitPullRequestApi.create(bucket, "t", "b", "x", "main", "tok", draft = true) is GitBuild.Unsupported)
        val r = ready(GitPullRequestApi.create(bucket, "Fix it", "Why", "x", "main", "tok", draft = false))
        assertEquals("https://api.bitbucket.org/2.0/repositories/team/notes/pullrequests", r.url)
        assertEquals("x", JSONObject(r.body!!).getJSONObject("source").getJSONObject("branch").getString("name"))
        assertEquals("main", JSONObject(r.body!!).getJSONObject("destination").getJSONObject("branch").getString("name"))
        val made = GitPullRequestApi.parseCreated(201, """{"id":3,"title":"Fix it","state":"OPEN","links":{"html":{"href":"https://bitbucket.org/team/notes/pull-requests/3"}}}""")
        assertEquals("https://bitbucket.org/team/notes/pull-requests/3", (made as GitApiResult.Ok).value.htmlUrl)
        assertEquals("Token is wrong", (GitPullRequestApi.parseCreated(401, """{"type":"error","error":{"message":"Token is wrong"}}""") as GitApiResult.Err).error.message)
    }

    @Test fun `a plain address says it has no pull requests before anything is sent`() {
        val sheet = PublishPlanner.sheet(plain, "tidy", "ab12")
        assertEquals("New branch", sheet.branchPr.title)
        val plan = PublishPlanner.plan(PublishChoice.BranchAndPr("fonebrew/agent/tidy"), ChangeSet(listOf(FileChange("a", "1", "2"))), plain) as PublishPlanner.PlanResult.Ready
        assertEquals("New branch fonebrew/agent/tidy from main (Mine on Mine)", plan.plan.describe())
        assertTrue(PublishPlanner.sheet(lab, "tidy", "ab12").branchPr.title.contains("draft merge request"))
        assertTrue(GitPullRequestApi.create(plain, "t", "b", "x", "main", "", draft = false) is GitBuild.Unsupported)
    }

    @Test fun `results on a commit are read in each host's words, and what is unknown is not a pass`() {
        assertEquals("https://gitlab.com/api/v4/projects/group%2Fsub%2Fnotes/repository/commits/$sha/statuses?per_page=100", ready(GitActionsApi.combinedStatus(lab, sha, "t")).url)
        fun level(body: String) = GitActionsApi.ciState(null, (GitActionsApi.parseCombinedStatus(200, body) as GitApiResult.Ok).value).level
        assertEquals(CiLevel.PASSING, level("""[{"name":"test","status":"success"},{"name":"lint","status":"failed","allow_failure":true}]"""))
        assertEquals(CiLevel.FAILING, level("""[{"name":"test","status":"failed"}]"""))
        assertEquals(CiLevel.PENDING, level("""[{"name":"test","status":"waiting_for_callback"}]"""))
        assertEquals(CiLevel.NONE, level("[]"))
        assertEquals(CiLevel.PASSING, level("""{"size":1,"values":[{"key":"b","state":"SUCCESSFUL"}]}"""))
        assertEquals("one page isn't all of them", CiLevel.PENDING, level("""{"size":200,"values":[{"key":"b","state":"SUCCESSFUL"}]}"""))
        assertEquals(CheckConclusion.FAILURE, BuildsApi.parseChecks("""{"size":1,"values":[{"key":"b","state":"FAILED"}]}""", GitHostKind.BITBUCKET).conclusion)
    }

    @Test fun `pipelines are listed and started where the host keeps one per repository`() {
        assertEquals(1, CiTrigger.fixedWorkflows(GitHostKind.GITLAB)!!.size)
        assertNull(CiTrigger.fixedWorkflows(GitHostKind.GITHUB))
        assertEquals("https://gitlab.com/api/v4/projects/group%2Fsub%2Fnotes/pipeline?ref=main", CiTrigger.dispatch(lab, "pipeline", "main", "t").url)
        assertEquals("main", JSONObject(CiTrigger.dispatch(bucket, "pipeline", "main", "t").body!!).getJSONObject("target").getString("ref_name"))
        val l = CiTrigger.parseRuns("""[{"id":47,"iid":12,"status":"failed","source":"push","ref":"main","sha":"$sha","web_url":"https://gitlab.com/x/47","created_at":"2026-08-16T10:23:19.007Z"},{"id":48,"status":"manual","ref":"main"}]""", GitHostKind.GITLAB)
        assertEquals(listOf("failure", null), l.map { it.conclusion })
        assertEquals("queued", l[1].status)
        val b = CiTrigger.parseRuns("""{"values":[{"build_number":5,"state":{"name":"COMPLETED","result":{"name":"SUCCESSFUL"}},"target":{"ref_name":"main"},"created_on":"2026-08-16"}]}""", GitHostKind.BITBUCKET)
        assertEquals("success", b.single().conclusion); assertEquals("main", b.single().headBranch)
    }

    @Test fun `app files on a release or among the downloads are found`() {
        val l = BuildsApi.parseReleases("""[{"tag_name":"v1","released_at":"2026-01-01","assets":{"links":[{"id":2,"name":"app.apk","url":"https://x/a","direct_asset_url":"https://gitlab.com/x/app.apk"},{"id":3,"name":"notes.pdf","url":"https://x/n"}]}}]""")
        assertEquals("https://gitlab.com/x/app.apk", l.single().downloadUrl)
        val b = BuildsApi.parseReleases("""{"values":[{"name":"app-2.apk","size":9,"links":{"self":{"href":"https://api.bitbucket.org/2.0/x/app-2.apk"}}}]}""")
        assertEquals(9L, b.single().sizeBytes)
    }

    @Test fun `GitLab's own projects are offered with the group they live in`() {
        assertEquals("https://gitlab.com/api/v4/user", GitLookupApi.whoAmI(GitHostKind.GITLAB, "", "t").url)
        val r = GitLookupApi.parseRepos("""[{"path_with_namespace":"group/sub/notes","default_branch":"trunk","visibility":"private"}]""", GitHostKind.GITLAB).single()
        assertEquals(GitLookupApi.RepoInfo("group/sub", "notes", "trunk", true), r)
        assertEquals("me", GitLookupApi.parseUser("""{"username":"me","name":"Me","commit_email":"me@example.org"}""", GitHostKind.GITLAB).login)
    }

    @Test fun `an address is read the ways people paste it`() {
        val want = RepoAddress.Parts("team", "notes")
        for (t in listOf("team/notes", "https://bitbucket.org/team/notes", "https://me@bitbucket.org/team/notes.git", "git@bitbucket.org:team/notes.git", "https://bitbucket.org/team/notes/src/main/")) {
            assertEquals(t, want, RepoAddress.bitbucket(t))
        }
        for (t in listOf("notes", "https://example.org/team/notes", "", "a b/c")) assertNull(t, RepoAddress.bitbucket(t))
        assertEquals("notes", RepoAddress.plainName("git@box.example.org:me/notes.git"))
        assertEquals("notes", RepoAddress.plainName("https://example.org/notes/"))
        for (t in listOf("nonsense", "https://me:secret@example.org/x.git", "file:///x", "https://example.org/")) assertNull(t, RepoAddress.plainName(t))
        assertFalse(GitHostKind.PLAIN.hasBuilds)
    }
}
