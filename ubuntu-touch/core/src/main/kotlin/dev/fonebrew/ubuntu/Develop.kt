// SPDX-License-Identifier: GPL-3.0-or-later
// Projects and their history, the agent, the terminal, and the records of what ran.
package dev.fonebrew.ubuntu

import dev.fonebrew.data.Chooser
import dev.fonebrew.data.ProjectAgentWork
import dev.fonebrew.data.project.ProjectRecord
import dev.fonebrew.data.project.ProjectRegistry
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.AgentModelDefault
import dev.fonebrew.domain.agent.CallStatus
import dev.fonebrew.domain.agent.StopReason
import dev.fonebrew.domain.diff.ChangeOp
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.LineDiff
import dev.fonebrew.domain.execution.RunCommandPresets
import dev.fonebrew.domain.gitcore.Change
import dev.fonebrew.domain.gitcore.GitException
import dev.fonebrew.domain.gitcore.JvmFileSystem
import dev.fonebrew.domain.gitcore.ObjectId
import dev.fonebrew.domain.gitcore.Repository
import dev.fonebrew.domain.gitcore.client.CloneOptions
import dev.fonebrew.domain.gitcore.client.GitClientException
import dev.fonebrew.domain.gitcore.client.TransferEvent
import dev.fonebrew.domain.gitcore.diffStaged
import dev.fonebrew.domain.gitcore.diffTrees
import dev.fonebrew.domain.gitcore.diffWorktree
import dev.fonebrew.domain.gitcore.unifiedDiff
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.project.DocumentSession
import dev.fonebrew.domain.project.Draft
import dev.fonebrew.domain.project.FileAnswer
import dev.fonebrew.domain.project.PracticeProject
import dev.fonebrew.domain.project.ProjectEvent
import dev.fonebrew.domain.project.ProjectFinder
import dev.fonebrew.domain.project.ProjectStatus
import dev.fonebrew.domain.project.ProjectWork
import dev.fonebrew.domain.project.ProjectWorkspace
import dev.fonebrew.domain.project.PullResult
import dev.fonebrew.domain.project.SaveOutcome
import dev.fonebrew.domain.project.WorkOrders
import dev.fonebrew.domain.project.WorkspaceErrorKind
import dev.fonebrew.domain.project.WorkspaceException
import dev.fonebrew.domain.record.RunRecordView
import dev.fonebrew.domain.record.RunSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

internal fun Rooms.develop(wire: Wire) {
    val c = container
    val git = c.projectGit
    /** Goes up when something changed files or history, so what shows them is worked out again. */
    val touched = MutableStateFlow(0)
    val busy = MutableStateFlow<String?>(null)

    fun project(id: String): ProjectRecord = c.projectRegistry.find(id) ?: say("That project isn't on this phone any more.")
    fun dir(p: ProjectRecord): String = c.projectRegistry.directoryOf(p).absolutePath
    suspend fun <T> work(line: String, body: suspend () -> T): T {
        if (busy.value != null) say("Wait until this is done: ${busy.value}.")
        busy.value = line
        return try { explained { withContext(Dispatchers.IO) { body() } } } finally { busy.value = null; touched.value++ }
    }
    suspend fun <T> files(a: Args, body: suspend (ProjectWorkspace, ProjectRecord) -> T): T = explained { withContext(Dispatchers.IO) { project(a.must("id")).let { body(c.projectWorkspace(it), it) } } }
    fun arriving(e: TransferEvent): String? = (e as? TransferEvent.Receiving)?.let { "${number(it.bytes / 1024)} KB so far" }

    wire.topic("projects") {
        whenAny(c.projectRegistry.projects, touched, busy) {
            obj(
                "busy" to busy.value?.let { obj("line" to it) },
                "rows" to c.projectRegistry.projects.value.map { p ->
                    val s = runCatching { git.status(dir(p)) }.getOrNull()
                    obj("id" to p.id, "name" to p.name, "line" to (s?.let { "${it.branch ?: "no branch"}, ${changed(it)}" } ?: "Its history can't be read"))
                },
            )
        }
    }
    wire.op("projects.new") { a ->
        val practice = a.on("practice")
        val name = if (practice) PracticeProject.NAME else a.must("name").trim()
        c.projectRegistry.projects.value.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { if (practice) return@op obj("id" to it.id) else say("There is a project called $name already.") }
        // The practice project is thrown away, so it doesn't wait for a name for its commits.
        val who = c.gitAccessStore.identity() ?: if (practice) dev.fonebrew.domain.gitcore.Identity("You", "you@this.phone") else throw Say("Git needs your name and e-mail first. They are in Settings, Dev.", "who")
        val p = c.projectRegistry.reserve(name, null)
        work("Starting $name") {
            val d = File(dir(p))
            try {
                (if (practice) PracticeProject.files else mapOf("README.md" to "# $name\n")).forEach { (path, text) -> File(d, path).apply { parentFile.mkdirs() }.writeText(text) }
                git.initWithCommit(d.path, "Start $name", who)
                c.projectRegistry.commit(p)
            } catch (e: Throwable) { d.deleteRecursively(); throw e }
        }
        obj("id" to p.id)
    }
    wire.op("projects.clone") { a ->
        val url = a.must("url").trim()
        val p = try { c.projectRegistry.reserve(ProjectRegistry.nameFromUrl(url), url) } catch (_: IllegalArgumentException) { say("Leave the password out of the address. Sign-ins are in Settings, Dev.") }
        work("Bringing ${p.name} here") {
            val d = File(dir(p)); d.parentFile.mkdirs()
            try {
                git.clone(url, d.path, CloneOptions()).collect { e -> if (e is ProjectEvent.Transfer) arriving(e.event)?.let { busy.value = "Bringing ${p.name} here, $it" } }
                c.projectRegistry.commit(p)
            } catch (e: Throwable) { d.deleteRecursively(); throw e }
        }
        obj("id" to p.id)
    }
    wire.op("projects.remove") { a -> val p = project(a.must("id")); if (c.projectAgentWork.state.value.let { it.busy && it.ask?.project?.id == p.id }) say("The agent is working on it. Stop it first."); work("Deleting ${p.name}") { c.projectRegistry.remove(p.id) }; null }

    wire.topic("project") { a ->
        whenAny(c.projectRegistry.projects, touched, c.projectAgentWork.state) {
            val p = c.projectRegistry.find(a.text("id")) ?: return@whenAny obj("changes" to emptyList<Any>(), "branches" to emptyList<Any>(), "log" to emptyList<Any>())
            try {
                val s = git.status(dir(p))
                obj(
                    "id" to p.id, "name" to p.name, "branch" to (s.branch ?: ""), "branches" to git.branches(dir(p)).local, "remote" to p.remoteUrl, "ahead" to s.ahead, "behind" to s.behind,
                    "line" to listOfNotNull(
                        changed(s), "${s.ahead} to push".takeIf { s.ahead > 0 }, "${s.behind} to pull".takeIf { s.behind > 0 },
                        s.operation?.let { "a merge is waiting: ${it.unresolved.size} to settle" },
                    ).joinToString(", ").replaceFirstChar { it.uppercase() },
                    "changes" to s.files.map { obj("path" to it.path, "what" to word(it.unstaged ?: it.staged)) },
                    "merge" to s.operation?.let { obj("files" to it.unresolved, "ready" to it.ready) },
                    "log" to git.log(dir(p), 30).map { obj("id" to it.id.take(10), "line" to it.subject, "when" to ago(it.atMs)) },
                )
            } catch (e: CancellationException) { throw e } catch (e: Exception) { obj("id" to p.id, "name" to p.name, "line" to reason(e), "changes" to emptyList<Any>(), "branches" to emptyList<Any>(), "log" to emptyList<Any>()) }
        }
    }

    // ---- files
    wire.op("project.files") { a ->
        files(a) { ws, p ->
            val at = a.text("dir")
            val state = runCatching { git.status(dir(p)).files.associate { it.path to word(it.unstaged ?: it.staged) } }.getOrDefault(emptyMap())
            obj("dir" to at, "rows" to ws.list(at).map { e -> obj("path" to e.path, "name" to e.name, "dir" to e.isDirectory, "line" to if (e.isDirectory) "" else state[e.path] ?: size(e.size)) })
        }
    }
    wire.op("project.open") { a ->
        files(a) { ws, p ->
            val path = a.must("path")
            when (val o = DocumentSession.open(ws, path, c.draftJournal(p))) {
                is DocumentSession.Companion.Opened.Refused -> say(o.detail.replaceFirstChar { it.uppercase() })
                is DocumentSession.Companion.Opened.Ok -> obj("path" to path, "text" to o.session.text, "revision" to o.session.revision, "readOnly" to o.session.readOnly, "note" to if (o.session.readOnly) "This file can be read and not changed." else "", "kept" to o.recovered?.let { obj("text" to it.text, "revision" to (it.baseRevision ?: "")) })
            }
        }
    }
    // Ubuntu Touch may close an app that was left, without another word, so what isn't saved is kept beside the project.
    wire.op("project.keep") { a ->
        files(a) { _, p ->
            val j = c.draftJournal(p); val path = a.must("path")
            if (!a.on("unsaved")) j.clear(path)
            else if (!j.put(Draft(path, a.text("revision").ifEmpty { null }, a.text("text"), System.currentTimeMillis()))) say("There is no room on this phone to keep what you haven't saved.")
            null
        }
    }
    wire.op("project.save") { a ->
        files(a) { ws, p ->
            val s = when (val o = DocumentSession.open(ws, a.must("path"), c.draftJournal(p))) {
                is DocumentSession.Companion.Opened.Refused -> say(o.detail.replaceFirstChar { it.uppercase() })
                is DocumentSession.Companion.Opened.Ok -> o.session
            }
            if (!a.on("over") && s.revision != a.text("revision").ifEmpty { null }) return@files obj("conflict" to true)
            // Through the editor's own session, so the file keeps its encoding and its line endings.
            s.setText(a.text("text"))
            when (val r = s.save()) {
                is SaveOutcome.Saved -> { touched.value++; obj("revision" to r.revision) }
                is SaveOutcome.Conflict -> obj("conflict" to true)
                SaveOutcome.ReadOnly -> say("This file can be read and not changed.")
                is SaveOutcome.Unrepresentable -> say("A letter in it can't be written in this file's encoding (${r.detail}).")
                is SaveOutcome.Failed -> say(r.message)
            }
        }
    }
    wire.op("project.make") { a -> files(a) { ws, _ -> a.must("path").let { if (it.endsWith("/")) ws.mkdirs(it.trimEnd('/')) else if (ws.stat(it) != null) say("There is a file called $it already.") else ws.write(it, ByteArray(0), createOnly = true) }; touched.value++; null } }
    wire.op("project.move") { a -> files(a) { ws, _ -> ws.rename(a.must("from"), a.must("to")); touched.value++; null } }
    wire.op("project.delete") { a ->
        val p = project(a.must("id")); val path = a.must("path")
        withContext(Dispatchers.IO) {
            val r = c.projectFiles(p).let { if (a.on("forGood")) it.deleteForGood(path) else it.delete(path) }
            touched.value++
            when (r) { is FileAnswer.Done -> obj("back" to r.token?.id); is FileAnswer.No -> if (r.tooBig) obj("tooBig" to true, "say" to r.words) else say(r.words) }
        }
    }
    // Deleted files wait in a trash beside the project.
    wire.op("project.putBack") { a ->
        val p = project(a.must("id"))
        withContext(Dispatchers.IO) {
            val f = c.projectFiles(p)
            val r = f.trashed().firstOrNull { it.token.id == a.must("back") }?.let { f.putBack(it.token) } ?: say("It is no longer in the trash.")
            touched.value++
            if (r is FileAnswer.No) say(r.words) else null
        }
    }
    wire.op("project.restore") { a ->
        val p = project(a.must("id")); val path = a.must("path")
        work("Putting $path back") {
            val f = git.status(dir(p)).files.firstOrNull { it.path == path }
            if (f?.unstaged == Change.UNTRACKED) c.projectWorkspace(p).delete(path) else { if (f?.staged != null) git.unstage(dir(p), listOf(path)); git.discard(dir(p), listOf(path)) }
        }
        null
    }
    wire.op("project.find") { a ->
        files(a) { ws, p ->
            val words = a.must("words")
            val f = ProjectFinder(File(dir(p))); f.refresh()
            val named = f.byName(words, System.currentTimeMillis()).map { obj("path" to it.path, "line" to "") }
            val inside = if (words.trim().length < 2) null else f.byWords(words).last()
            obj("rows" to named + inside?.files.orEmpty().flatMap { h -> h.matches.take(3).map { m -> obj("path" to h.path, "line" to "${m.line}: ${m.lineText.trim().take(120)}") } }, "cut" to (inside?.cut ?: ""))
        }
    }

    // ---- history
    wire.op("project.diff") { a ->
        val p = project(a.must("id"))
        explained {
            withContext(Dispatchers.IO) {
                Repository.open(JvmFileSystem(), dir(p)).use { r ->
                    val commit = a.text("commit")
                    if (commit.isNotEmpty()) {
                        val id = r.refs.resolve(commit) ?: ObjectId.fromHex(git.log(dir(p), 300).firstOrNull { it.id.startsWith(commit) }?.id ?: say("That commit isn't here."))
                        val at = r.db.readCommit(id)
                        val before = at.parents.firstOrNull()?.let { r.db.readCommit(it).tree }
                        val lines = r.db.diffTrees(before, at.tree).flatMap { f -> listOf(obj("k" to "@", "text" to f.path)) + (r.unifiedDiff(f)?.let(::lines) ?: listOf(obj("k" to " ", "text" to "Not text, or too large to show"))) }
                        obj("title" to at.message.lineSequence().first(), "path" to "", "lines" to lines)
                    } else {
                        val path = a.must("path")
                        val f = r.diffWorktree().firstOrNull { it.path == path }?.let { r.unifiedDiff(it, newFromWorktree = true) }
                            ?: r.diffStaged().firstOrNull { it.path == path }?.let { r.unifiedDiff(it) }
                        val whole = f?.let(::lines) ?: File(dir(p), path).takeIf { it.isFile && it.length() < 2_000_000 }?.readText()?.takeIf { '\u0000' !in it }?.trimEnd('\n')?.split('\n')?.map { obj("k" to "+", "text" to it) }
                        obj("path" to path, "lines" to (whole ?: listOf(obj("k" to " ", "text" to "Not text, or too large to show"))))
                    }
                }
            }
        }
    }
    wire.op("project.commit") { a ->
        val p = project(a.must("id"))
        val who = c.gitAccessStore.identity() ?: throw Say("who", "who")
        work("Committing") {
            val s = git.status(dir(p))
            if (s.operation?.unresolved?.isNotEmpty() == true) say("A merge is waiting. Settle its files first.")
            if (s.files.isEmpty() && s.operation == null) say("Nothing has changed since the last commit.")
            git.stage(dir(p), s.files.map { it.path })
            if (s.operation != null) git.continueOperation(dir(p), a.must("message"), who) else git.commit(dir(p), a.must("message"), who)
        }
        null
    }
    wire.op("project.push") { a -> val p = project(a.must("id")); work("Pushing ${p.name}") { git.push(dir(p)) }; obj("line" to "Pushed.") }
    wire.op("project.sendTo") { a ->
        val p = project(a.must("id")); val url = a.must("url").trim()
        if (p.remoteUrl != null) say("It goes to ${p.remoteUrl} already.")
        try { ProjectRegistry.checkAddress(url) } catch (_: IllegalArgumentException) { say("Leave the password out of the address. Sign-ins are in Settings, Dev.") }
        // Kept only once it has worked, so an address with a slip in it can be typed again.
        work("Pushing ${p.name}") { git.firstPush(dir(p), url); c.projectRegistry.commit(p.copy(remoteUrl = url)) }
        obj("line" to "Pushed. From now on it goes there.")
    }
    wire.op("project.pull") { a ->
        val p = project(a.must("id"))
        obj("line" to work("Pulling ${p.name}") {
            when (val r = git.pull(dir(p), identity = c.gitAccessStore.identity(), onEvent = { e -> arriving(e)?.let { busy.value = "Pulling ${p.name}, $it" } })) {
                PullResult.UpToDate -> "Nothing new there."
                is PullResult.FastForwarded -> "Up to date now."
                is PullResult.Merged -> "Joined with what you had. Push when you are ready."
                is PullResult.Conflicts -> "${some(r.paths.size, "file")} changed in both places. Open each, keep what is right, then commit."
            }
        })
    }
    wire.op("project.unmerge") { a -> val p = project(a.must("id")); work("Taking the merge back") { git.abortOperation(dir(p)) }; null }
    wire.op("project.branch") { a -> val p = project(a.must("id")); val name = a.must("name").trim(); work("Going to $name") { if (a.on("make")) git.createBranch(dir(p), name) else git.checkout(dir(p), name) }; null }

    // ---- the agent
    val agent = c.projectAgentWork
    fun bytes(s: ModelSpec): Long = s.modelPath?.let { File(it).length() } ?: 0L
    fun seat(): String? {
        val active = c.sessionStore.activeModelId.value
        return when {
            active == Chooser.MODEL_ID && c.chooser.ready() -> active
            active != null && c.modelRegistry.byId(active)?.let(c.engineProvider::isRunnable) == true -> active
            else -> AgentModelDefault.defaultModelId(c.modelRegistry.allSpecs().filter { it.runtime != dev.fonebrew.domain.model.Runtime.ECHO_DEV && c.engineProvider.isRunnable(it) }, ::bytes)
        }
    }
    fun priced(id: String?): Boolean = c.modelRegistry.byId(id ?: "")?.let { s -> s.isOnDevice || c.engineProvider.engineFor(s)?.let { c.pricingStore.book.value.isExplicit(it.tokenizerId) } == true } ?: true
    fun inCloud(id: String?): Boolean = if (id == Chooser.MODEL_ID) c.chooser.seats().any { it.cloud } else c.modelRegistry.byId(id ?: "")?.isOnDevice == false
    fun test(p: ProjectRecord): String = if (p.name == PracticeProject.NAME) PracticeProject.TEST_COMMAND else RunCommandPresets.detect(File(dir(p)).list().orEmpty().toList()).orEmpty()

    wire.topic("agent") { a ->
        whenAny(agent.state, c.agentChoices.state, c.sessionStore.activeModelId, c.localModelStore.models, c.providerStore.providers, c.projectRegistry.projects) {
            val now = agent.state.value
            val p = c.projectRegistry.find(a.text("project"))
            val mine = p != null && now.ask?.project?.id == p.id
            val id = seat()
            val ch = c.agentChoices.state.value
            val cloud = inCloud(id)
            val o = now.outcome.takeIf { mine && !now.busy }
            obj(
                "model" to id?.let { if (it == Chooser.MODEL_ID) "This phone chooses" else c.modelRegistry.byId(it)?.let { s -> modelName(s.displayName) + if (s.isOnDevice) ", on this phone" else ", in the cloud" } },
                "hint" to if (c.modelRegistry.byId(id ?: "")?.let { AgentModelDefault.seldomFinishes(bytes(it)) } == true) "A model this small seldom finishes this kind of work. One of 4B or more does better, and 7B does best." else "",
                "cloud" to if (mine && now.busy) now.ask?.onDevice == false else cloud,
                "canStart" to (id != null && p != null && !now.busy && c.gitAccessStore.identity() != null && (!cloud || ch.spendingSettled && (ch.noSpendLimit || priced(id)))),
                "why" to when {
                    now.busy && !mine -> "The agent is working on ${now.ask?.project?.name}. It takes one project at a time."
                    id == null -> "Get a model first."
                    c.gitAccessStore.identity() == null -> "Git needs your name and e-mail for its commits. They are in Settings, Dev."
                    cloud && !ch.spendingSettled -> "A cloud model costs money each step. Say how much it may spend."
                    cloud && !ch.noSpendLimit && !priced(id) -> "This model has no price here, so a limit can't be kept. Pick no limit, or another model."
                    else -> ""
                },
                "job" to if (p?.name == PracticeProject.NAME) PracticeProject.OBJECTIVE else "", "test" to p?.let(::test),
                "free" to ch.withoutAsking, "ownBranch" to ch.ownBranch, "spend" to (ch.spendLimitMinor?.let { "%.2f".format(java.util.Locale.ROOT, it / 100.0) } ?: ""), "noLimit" to ch.noSpendLimit, "currency" to c.pricingStore.currencyCode.value,
                "busy" to (mine && now.busy), "status" to (if (mine) now.status else null),
                "steps" to if (!mine) emptyList<Any>() else now.steps.flatMap { s -> s.calls.map { k -> obj("n" to s.number, "line" to did(k.tool, k.argsSummary), "ok" to (k.status == CallStatus.OK), "detail" to if (k.status == CallStatus.OK) "" else k.summary) } },
                "question" to now.question?.takeIf { mine }?.let { question(it, now.ask?.orders) },
                "outcome" to o?.let { x ->
                    obj(
                        "words" to if (x.stop == StopReason.FINISHED && !x.undone) "Done" else now.status ?: x.words, "summary" to (x.summary ?: ""),
                        "tests" to when (x.testsPassed) { true -> "The tests passed on what is there now"; false -> "The tests failed the last time they ran"; null -> "The tests haven't run on what is there now" },
                        "branch" to listOfNotNull(if (x.commits.isEmpty()) "Nothing is committed" else "Committed ${some(x.commits.size, "time")}", now.branch?.let { "on $it" }).joinToString(" "),
                        "changes" to x.changes.effective.map { f ->
                            obj(
                                "path" to f.path, "op" to when (f.op) { ChangeOp.CREATE -> "new"; ChangeOp.DELETE -> "deleted"; ChangeOp.MODIFY -> "changed" },
                                "lines" to LineDiff.diff(f.oldText, f.newText).flatMap { h -> h.lines.map { l -> obj("k" to when (l) { is LineDiff.Line.Add -> "+"; is LineDiff.Line.Remove -> "-"; is LineDiff.Line.Context -> " " }, "text" to l.text) } }.take(400),
                            )
                        },
                    )
                },
            )
        }
    }
    wire.op("agent.choose") { a ->
        val ch = c.agentChoices.state.value
        c.agentChoices.set(
            ch.copy(
                withoutAsking = a.optBoolean("free", ch.withoutAsking), ownBranch = a.optBoolean("ownBranch", ch.ownBranch), noSpendLimit = a.optBoolean("noLimit", ch.noSpendLimit),
                spendLimitMinor = if (a.has("spend")) a.text("spend").replace(',', '.').toBigDecimalOrNull()?.movePointRight(2)?.toLong()?.takeIf { it > 0 } else ch.spendLimitMinor,
            ),
        )
    }
    wire.op("agent.start") { a ->
        val p = project(a.must("project"))
        val id = seat() ?: say("Get a model first.")
        val ch = c.agentChoices.state.value
        val cloud = inCloud(id)
        if (c.gitAccessStore.identity() == null) say("Git needs your name and e-mail first. They are in Settings, Dev.")
        if (cloud && !ch.spendingSettled) say("Say how much it may spend first.")
        val test = (if (a.has("test")) a.text("test") else test(p)).trim().ifEmpty { null }
        val started = agent.start(
            ProjectAgentWork.Ask(
                p, a.must("objective").trim(), id, !cloud, WorkOrders(ch.withoutAsking, test, "phone", ch.withoutAsking, ch.withoutAsking), a.optBoolean("ownBranch", ch.ownBranch),
                AgentBudgets(maxSteps = AgentBudgets.DEFAULT_WORK_STEPS, maxContextBytes = 2_000_000, maxSpendMinor = if (cloud) ch.spendLimitMinor else null), askJudge = ch.askJudge,
            ),
        )
        if (!started) say("It is still at work on something else.")
        null
    }
    wire.op("agent.answer") { a -> agent.answer(a.on("yes")) }
    wire.op("agent.stop") { agent.stop() }
    wire.op("agent.keep") { a ->
        val o = agent.state.value.outcome ?: say("There is nothing to keep any more.")
        val keep = a.optJSONArray("paths")?.let { l -> (0 until l.length()).map(l::getString).toSet() }.orEmpty()
        agent.keep(ChangeSet(o.changes.effective.filter { it.path in keep }))
        touched.value++
        obj("line" to (agent.state.value.status ?: "Kept."))
    }
    wire.op("agent.clear") { agent.clear(); touched.value++ }

    // ---- the terminal
    val home = File(app.applicationContext.filesDir, "terminal/home")
    val terminal = Terminal(c, scope, home)
    wire.topic("terminal") {
        channelFlow {
            // Said words come first, so nothing falls between the state and what follows it.
            launch { terminal.said.collect { send(Piece(obj("text" to it))) } }
            launch {
                whenAny(terminal.state, c.remoteHostStore.hosts) {
                    val s = terminal.state.value
                    obj(
                        "place" to s.place, "places" to listOf(obj("id" to Terminal.PHONE, "name" to "This phone")) + c.remoteHostStore.hosts.value.map { obj("id" to it.alias, "name" to it.alias) },
                        "cwd" to s.cwd, "running" to s.running, "turn" to s.turn, "text" to terminal.words(),
                    )
                }.collect { send(it) }
            }
        }
    }
    wire.op("terminal.run") { a ->
        val trees = File(app.applicationContext.filesDir, "projects/trees")
        withContext(Dispatchers.IO) { home.mkdirs(); trees.mkdirs(); File(home, "projects").toPath().let { if (!java.nio.file.Files.exists(it, java.nio.file.LinkOption.NOFOLLOW_LINKS)) runCatching { java.nio.file.Files.createSymbolicLink(it, trees.toPath()) } } }
        try { terminal.run(a.text("line")) } catch (e: java.io.IOException) { say("The shell didn't start: ${e.message}") }
    }
    wire.op("terminal.stop") { terminal.stop() }
    wire.op("terminal.clear") { terminal.clear() }
    wire.op("terminal.place") { a -> terminal.place(a.must("id")) }

    // ---- what ran
    scope.launch { c.runRecords.refresh() }
    wire.topic("records") {
        whenAny(c.runRecords.runs) { obj("rows" to c.runRecords.runs.value.orEmpty().map { r -> obj("id" to r.id, "title" to r.title, "line" to ranLine(r), "when" to ago(r.startedAt), "ok" to (r.reason == "finished")) }) }
    }
    wire.op("records.open") { a ->
        val id = a.must("id")
        val r = c.runRecords.open(id) ?: say("That record isn't on this phone any more.")
        val view = RunRecordView(money = { minor, cur -> "${cur ?: c.pricingStore.currencyCode.value} ${"%.2f".format(java.util.Locale.ROOT, minor / 100.0)}" })
        val sum = c.runRecords.runs.value?.firstOrNull { it.id == id }
        obj(
            "title" to (sum?.title ?: "Run"), "line" to (sum?.let(::ranLine) ?: ""),
            "parts" to listOfNotNull(r.problem).map { obj("head" to "Mind this", "text" to it) } + view.facts(r).map { (n, v) -> obj("head" to n, "text" to v) } +
                view.lines(r).map { l -> obj("head" to l.title, "text" to (l.more?.takeIf { it.isNotBlank() } ?: l.detail ?: "").take(6_000)) },
        )
    }
    wire.op("records.file") { a -> obj("path" to recordFile(a.must("id"), a.on("words")).path) }
    wire.op("records.delete") { a -> c.runRecords.delete(a.must("id")) }
    wire.op("records.import") { a ->
        val got = try { c.runRecords.import(File(a.must("path")).inputStream()) } catch (e: CancellationException) { throw e } catch (e: Exception) { say(e.message ?: "That file couldn't be read.") }
        obj("id" to got.id, "note" to if (got.unreadable > 0) "${some(got.unreadable, "line")} of that file couldn't be read." else "")
    }
}

private fun size(n: Long) = if (n < 1_024) "$n B" else if (n < 1_048_576) "${n / 1_024} KB" else gb(n)
private fun changed(s: ProjectStatus): String = if (s.files.isEmpty()) "nothing changed" else "${some(s.files.size, "file")} changed"
private fun word(c: Change?): String = when (c) { Change.ADDED, Change.UNTRACKED -> "new"; Change.DELETED -> "deleted"; Change.CONFLICTED -> "in both"; null -> ""; else -> "changed" }

internal fun lines(unified: String): List<JSONObject> = unified.trimEnd('\n').split('\n').filter { !it.startsWith("--- ") && !it.startsWith("+++ ") && !it.startsWith("diff ") && !it.startsWith("index ") && !it.startsWith("\\") }
    .map { l -> if (l.startsWith("@@")) obj("k" to "@", "text" to l.substringAfter("@@").substringBefore("@@").trim()) else obj("k" to (l.firstOrNull()?.toString() ?: " "), "text" to l.drop(1)) }

private fun reason(e: Throwable): String = when (e) {
    is GitClientException -> e.failure.explanation
    is GitException -> e.message ?: "Git couldn't do that."
    is WorkspaceException -> when (e.kind) {
        WorkspaceErrorKind.PROTECTED -> "Git looks after that folder itself."
        WorkspaceErrorKind.EXISTS -> "There is something with that name already."
        WorkspaceErrorKind.NOT_FOUND -> "That file isn't there any more."
        WorkspaceErrorKind.INVALID_PATH, WorkspaceErrorKind.OUTSIDE_ROOT -> "That name leads out of the project."
        else -> e.message ?: "That file couldn't be used."
    }
    else -> e.message ?: "That didn't work."
}
private suspend fun <T> explained(body: suspend () -> T): T = try { body() } catch (e: CancellationException) { throw e } catch (e: Say) { throw e } catch (e: Exception) { throw Say(reason(e).replaceFirstChar { it.uppercase() }) }

private fun ranLine(r: RunSummary): String = listOfNotNull(
    r.importedFrom?.substringBefore(" session") ?: r.kind?.label,
    when (r.reason) { "stopped" -> "stopped"; "limit" -> "reached a limit"; "error" -> "failed"; null -> "didn't finish"; else -> null },
    r.inCloud?.takeIf { it > 0 }?.let { if (it == r.turns) "in the cloud" else "partly in the cloud" },
).joinToString(", ")

/** A step in everyday words; the tool's own name is only for one this doesn't know. */
private fun did(tool: String, args: String): String {
    val of = args.substringBefore(", body").substringAfter("path=", args).trim('"', ' ').take(120)
    return when (tool) {
        "read_file" -> "Read $of"; "list_dir" -> "Looked in ${of.ifEmpty { "the project" }}"; "search" , "grep" -> "Searched for $of"
        ProjectWork.WRITE -> "Wrote $of"; ProjectWork.REPLACE -> "Changed $of"; ProjectWork.DELETE -> "Deleted $of"; ProjectWork.TEST -> "Ran the tests"
        ProjectWork.COMMAND -> "Ran $of"; ProjectWork.COMMIT -> "Committed"; "git_push" -> "Pushed"; "git_pull" -> "Pulled"; "finish" -> "Finished"
        else -> "$tool $of".trim()
    }
}

private fun question(q: ProjectAgentWork.Question, orders: WorkOrders?): JSONObject = when (q) {
    is ProjectAgentWork.Question.GoOn -> obj("line" to q.sign.kind.label, "detail" to q.sign.detail, "yes" to "Let it go on", "no" to "Stop here")
    is ProjectAgentWork.Question.Allow -> q.request.let { r ->
        obj(
            "line" to when (r.tool) {
                ProjectWork.WRITE, ProjectWork.REPLACE -> "May it change this file?"
                ProjectWork.DELETE -> "May it delete this file?"
                ProjectWork.TEST -> "May it run the tests?"
                ProjectWork.COMMAND -> "May it run this command?"
                ProjectWork.COMMIT -> "May it commit?"
                "git_push" -> "May it push to your Git site?"
                "git_pull" -> "May it pull from your Git site?"
                else -> "May it use ${r.tool}?"
            },
            "detail" to (if (r.tool == ProjectWork.TEST) orders?.testCommand else r.detail ?: r.argsSummary.substringBefore(", body")).orEmpty().take(4_000), "yes" to "Allow", "no" to "Refuse",
        )
    }
}
