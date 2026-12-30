// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every place the app keeps something, and what "Save a copy" does with it. A new table, settings file or
 * folder fails the build until somebody decides here whether it goes along. If it goes, write it in
 * `CopyProfile`, `CopyMore` or the folders of `CopyOfEverything`, with a test that it comes back. If it stays,
 * say why, and under which of the [LeftOut] words a person reads about it.
 */
class CopyHoldsEverythingTest {
    private sealed interface Decided
    /** In the copy, under this name in one of its files, or as this folder. */
    private data class In(val key: String) : Decided
    /** Left out, and the person is told so in the words of [said]. */
    private data class Out(val said: LeftOut, val why: String) : Decided
    /** Nothing a person made or set, so there is nothing to miss. */
    private data class NotTheirs(val why: String) : Decided

    private val tables: Map<String, Decided> = mapOf(
        "MessageNodeEntity" to In("fonebrew/nodes/"),
        "VerdictEntity" to In("ratings"),
        "MessageBookmarkEntity" to In("marks"),
        "VersionEntity" to In("versions"),
        "CompactionDirectiveEntity" to In("keep"),
        "GhostBranchEntity" to In("leftBranches"),
        "FormStateEntity" to In("forms"),
        "ThreadMarkerEntity" to In("markers"),
        // What chats were shortened to. The other kinds in this table are this phone's record of which command was allowed and ran.
        "ReceiptEntity" to In("shortened"),
        "DelegationEventEntity" to In("choicesMade"),
        "LedgerEntryEntity" to In("spending"),
        "TaskEntity" to In("tasks"),
        "TokenCountEntity" to NotTheirs("counted again from the messages"),
        "MessageEmbeddingEntity" to NotTheirs("worked out from the messages, and by a stand-in so far"),
        "BufferJournalEntryEntity" to NotTheirs("nothing in the app writes it yet; unsaved edits of a project are under projects/drafts"),
        "RecoverySnapshotEntity" to NotTheirs("nothing in the app writes it yet"),
        "BufferRegistryEntity" to NotTheirs("nothing in the app writes it yet"),
    )

    /** By what is written between the brackets of getSharedPreferences. */
    private val settingsFiles: Map<String, Decided> = mapOf(
        "\"fonebrew.session\"" to In("settings"), // key by key below
        "\"fonebrew.interaction_mode\"" to In("settings"),
        "\"fonebrew.loops\"" to In("loops"),
        "\"loops_by_themselves\"" to In("schedules"),
        "\"fonebrew.notes\"" to In("notes"),
        "\"fonebrew.incidents\"" to In("incidents"),
        "\"fonebrew.council\"" to In("councilParticipants"),
        "\"fonebrew.organise\"" to In("tags"),
        "\"fonebrew.branchnotes\"" to In("branchNotes"),
        "\"fonebrew.chatlimits\"" to In("chatLimits"),
        "\"fonebrew.pricing\"" to In("prices"),
        "\"fonebrew.tills\"" to NotTheirs("the parts of a cent that wait to make a whole one"),
        "\"fonebrew.providers\"" to Out(LeftOut.CONNECTIONS, "keys never leave the phone, and an address out of a file from outside could be handed the key typed next"),
        "\"fonebrew.image.providers\"" to Out(LeftOut.CONNECTIONS, "as for the text ones"),
        "\"fonebrew.object3d.providers\"" to Out(LeftOut.CONNECTIONS, "as for the text ones"),
        "\"fonebrew.video.providers\"" to Out(LeftOut.CONNECTIONS, "as for the text ones"),
        "\"fonebrew.clouduse\"" to Out(LeftOut.CONNECTIONS, "this month's count and limit of each connected service, which goes with the connection"),
        "\"fonebrew.freeallowance\"" to Out(LeftOut.CONNECTIONS, "the order of connected services, and it would send to them"),
        "\"fonebrew.freetierusage\"" to Out(LeftOut.CONNECTIONS, "today's count for each connected service"),
        "\"fonebrew.chooser\"" to Out(LeftOut.CONNECTIONS, "lets models of connected services answer by themselves, so it is switched on by hand on each phone"),
        "\"fonebrew.git\"" to Out(LeftOut.CONNECTIONS, "Git hosts and their tokens"),
        "\"fonebrew.gitaccess\"" to Out(LeftOut.CONNECTIONS, "Git logins and SSH keys"),
        "\"fonebrew.remote\"" to Out(LeftOut.CONNECTIONS, "SSH machines, their keys and which of them are trusted"),
        "\"loop_keys\"" to Out(LeftOut.CONNECTIONS, "this phone's signing key, and the names given to other people's: a file from outside must not vouch for a key"),
        "\"fonebrew.kindle.provisioning\"" to Out(LeftOut.CONNECTIONS, "how far setting up a Kindle got"),
        "\"workdeck_pairing\"" to Out(LeftOut.CONNECTIONS, "the secret shared with a paired Kindle"),
        "\"workdeck_macros\"" to Out(LeftOut.CONNECTIONS, "a key on the paired screen that types into a terminal, which a file from outside must not set"),
        "WorkdeckAccessibilityService.PREFERENCES" to Out(LeftOut.CONNECTIONS, "whether the paired screen may type"),
        "PREFERENCES" to Out(LeftOut.CONNECTIONS, "the same file, read by the service"),
        "\"fonebrew.loopsync\"" to Out(LeftOut.CONNECTIONS, "what was last sent to and fetched from each Git host"),
        "\"fonebrew.downloads\"" to Out(LeftOut.MODELS, "model downloads that are half done"),
        "\"fonebrew.semantic\"" to Out(LeftOut.MODELS, "search by meaning, which needs its downloaded model"),
        "\"fonebrew.loopdrafts\"" to Out(LeftOut.UNFINISHED, "changes to a loop that aren't saved"),
        "\"fonebrew.pickup\"" to Out(LeftOut.UNFINISHED, "messages typed and not sent, and where someone was reading"),
        "\"fonebrew.opqueue\"" to Out(LeftOut.UNFINISHED, "work waiting for a connection, which would send by itself"),
        "\"agent_choices\"" to Out(LeftOut.THIS_PHONE, "how far the agent may go without asking"),
        "\"loop.egress.confirmed\"" to Out(LeftOut.THIS_PHONE, "which addresses a loop was allowed to reach"),
        "\"copies_by_itself\"" to Out(LeftOut.THIS_PHONE, "a folder Android let the app into, and it would save by itself"),
        "\"git_copies_by_itself\"" to Out(LeftOut.THIS_PHONE, "it would send by itself"),
        "\"fonebrew.widget.privacy\"" to Out(LeftOut.THIS_PHONE, "what this phone's home screen may show"),
        "\"termux\"" to Out(LeftOut.THIS_PHONE, "whether Termux on this phone was allowed and answered"),
        "\"fonebrew_workbench_layout\"" to Out(LeftOut.THIS_PHONE, "where panes sit, for each screen this phone was used on"),
        "BEFORE_THE_RENAME" to NotTheirs("the widget choices under their earlier name, emptied once read"),
        "ENTRY_PREFS_NAME" to NotTheirs("whether the crash screen got as far as opening"),
    )

    /** The keys of SessionStore, by the name of their constant. */
    private val session: Map<String, Decided> = mapOf(
        "KEY_THEME_MODE" to In("mode"), "KEY_ACCENT" to In("accent"), "KEY_TEXTURE" to In("texture"), "KEY_GRADIENT" to In("gradient"), "KEY_THEME_COLORS" to In("colors"),
        "KEY_BOOKMARKS" to In("bookmarks"), "KEY_ARCHIVED" to In("archived"), "KEY_CONV_TITLES" to In("conversationTitles"), "KEY_CONV_PROJECTS" to In("conversationProjects"),
        "KEY_CONV_OPENS" to In("opened"),
        "KEY_INSTRUMENTS" to In("settings"), "KEY_ENTROPY" to In("settings"), "KEY_TERMINAL_CTRL_C" to In("settings"), "KEY_FINISHED_NOTICES" to In("settings"),
        "KEY_HEADER_INDICATOR" to In("settings"), "KEY_TAB_BAR_POSITION" to In("settings"), "KEY_COUNCIL_DEFAULT" to In("settings"), "KEY_DISCLOSURE" to In("settings"),
        "KEY_GESTURE_VERDICT" to In("settings"), "KEY_GESTURE_QUOTE_REPLY" to In("settings"), "KEY_GESTURE_RADIAL" to In("settings"),
        "KEY_OBSERVER" to In("settings"), "KEY_PER_TURN_COST" to In("settings"),
        "KEY_FT_AUTO" to Out(LeftOut.THIS_PHONE, "it would fetch by itself"), "KEY_FT_URL" to Out(LeftOut.THIS_PHONE, "an address out of a file from outside"),
        "KEY_MC_AUTO" to Out(LeftOut.THIS_PHONE, "it would fetch by itself"), "KEY_MC_URL" to Out(LeftOut.THIS_PHONE, "an address out of a file from outside"),
        "KEY_AICORE" to Out(LeftOut.THIS_PHONE, "whether this phone's own model was tried and works"),
        "KEY_MODEL" to Out(LeftOut.MODELS, "the model in use, which another phone may not have"),
        "KEY_LEAF" to NotTheirs("the chat that was open"), "KEY_ONBOARDED" to NotTheirs("the first run is over"), "KEY_LOOP_CATALOG_SEEDED" to NotTheirs("the example loops were put in"),
        "KEY_ASKED_TO_NOTIFY" to NotTheirs("Android's question was shown"), "KEY_SPATIAL_MAP" to NotTheirs("the map of the rooms was shown"),
    )

    /** Files and folders under the app's own, by the name in the code: a folder's text, or the constant that holds it. */
    private val folders: Map<String, Decided> = mapOf(
        "\"images\"" to In("images"), "\"attachments\"" to In("attachments"), "DIR_NAME" to In("objects3d"), "\"videos\"" to In("videos"),
        "\"themes\"" to In("themes"), "\"runs\"" to In("runs"), "\"documents\"" to In("documents"),
        "\"models\"" to Out(LeftOut.MODELS, "can be downloaded again"), "\"sd-models\"" to Out(LeftOut.MODELS, "can be downloaded again"),
        "\"embedding-models\"" to Out(LeftOut.MODELS, "can be downloaded again"),
        "\"projects\"" to Out(LeftOut.PROJECTS, "saved one by one, with their history"), "\"projects/trees\"" to Out(LeftOut.PROJECTS, "the projects themselves"),
        "\"projects/place.json\"" to NotTheirs("the project and file that were open"),
        "\"agent/suggestion.json\"" to Out(LeftOut.UNFINISHED, "changes the agent suggested that nobody has answered, for a Git host the other phone may not have"),
        "\"projects/agent-run.json\"" to Out(LeftOut.PROJECTS, "what the agent last did to a project, which goes with it"),
        "\"projects/drafts\"" to Out(LeftOut.UNFINISHED, "changes to a project's files that aren't saved"),
        "\"terminal\"" to Out(LeftOut.TERMINAL, "can hold whole programs"), "\"terminal/home\"" to Out(LeftOut.TERMINAL, "can hold whole programs"),
        "\"terminal/tmp\"" to NotTheirs("emptied by itself"), "\"terminal/bin\"" to NotTheirs("the app's own"), "\"terminal/fonebrew.rc\"" to NotTheirs("the app's own"),
        "\"loops/commands-allowed.json\"" to Out(LeftOut.THIS_PHONE, "which commands a loop was allowed to run, which is asked again on each phone"),
        "\"runs/logs\"" to Out(LeftOut.THIS_PHONE, "what commands printed"), "\"runs/away\"" to Out(LeftOut.THIS_PHONE, "runs whose files are still in Termux"), "\"runs/journal\"" to Out(LeftOut.THIS_PHONE, "which commands are running"),
        "\"ci-runs\"" to Out(LeftOut.THIS_PHONE, "builds followed on a Git host, which has them"), "\"build-artifacts\"" to Out(LeftOut.THIS_PHONE, "builds fetched from a Git host, which has them"),
        "BenchmarkHistoryStore.FILE_NAME" to Out(LeftOut.THIS_PHONE, "speed tests of this phone"),
        "\"semantic-vectors.db\"" to NotTheirs("worked out from the chats"), "\"search.db\"" to NotTheirs("worked out from the chats"),
        "\"model_catalog.json\"" to NotTheirs("a fetched list"), "\"model_catalog.json.new\"" to NotTheirs("a fetched list"), "\"free_tiers.json\"" to NotTheirs("a fetched list"),
        "OVERRIDE" to NotTheirs("the two fetched lists, where they are read"),
        "RELATIVE_PATH" to NotTheirs("the mirror's log of events, which nothing can switch on yet"),
        "EXIT_SEEN_FILE_NAME" to NotTheirs("crash screen"), "ATTEMPT_FILE_NAME" to NotTheirs("crash screen"), "HISTORY_DIR_NAME" to Out(LeftOut.THIS_PHONE, "crash reports"),
        "FILE_NAME" to NotTheirs("crash screen"), "STREAK_FILE_NAME" to NotTheirs("crash screen"), "QUARANTINE_META_FILE" to NotTheirs("crash screen"),
        "QUARANTINE_DIR" to Out(LeftOut.THIS_PHONE, "what was put aside after repeated crashes, which the crash screen brings back"),
    )

    /** Files that hand the app's whole folder on instead of naming one in it, and where it ends up. */
    private val handsOn = mapOf(
        "data/BuildsRepo.kt" to "build-artifacts",
        "ui/develop/SelfBuildSection.kt" to "build-artifacts, through BuildsRepo",
        "ui/ChatViewModel.kt" to "a command typed in a chat runs there; what it leaves is a file in the terminal",
        "data/terminal/NativePtyBackend.kt" to "terminal",
        "data/remote/TerminalSessionHolder.kt" to "terminal",
        "data/backup/CopyOfEverything.kt" to "the copy itself", "data/backup/CopyProfile.kt" to "the copy itself",
        "di/AppContainer.kt" to "LocalWorkspaceProvider, which nothing opens yet, the terminal and the copy",
        "FonebrewApp.kt" to "SetAside, what a reset put aside, which stays on this phone", "ui/MainActivity.kt" to "SetAside, as above", "ui/SetAsideUi.kt" to "SetAside, as above",
        "com/asystemofcells/crashrecovery/CrashRecovery.kt" to "crash screen", "com/asystemofcells/crashrecovery/Quarantine.kt" to "crash screen",
    )

    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() && File(it, "core-engine").isDirectory }
    private val main = File(root, "core-engine/src/main/java/dev/fonebrew")
    private fun code(f: File) = f.readLines().filterNot { val t = it.trimStart(); t.startsWith("*") || t.startsWith("//") || t.startsWith("/*") }.joinToString("\n")
    private val sources: Map<String, String> = listOf(
        "core-engine/src/main", "core-engine/src/full", "core-engine/src/google", "core-engine/src/foss", "core-engine/src/play",
        "app/src/main", "sdengine/src/main", "textengine/src/main/java", "watch-bridge/src/main",
        "shared-libraries/crash-recovery/src/main", "shared-libraries/interaction-mode/src/main", "hyle-design-system/hyle/src/main",
    ).map { File(root, it) }.filter { it.isDirectory }.flatMap { d -> d.walkTopDown().onEnter { it.name != "cpp" }.filter { it.isFile && it.extension in setOf("kt", "java") } }
        .associate { it.invariantSeparatorsPath.substringAfter("dev/fonebrew/").substringAfter("src/main/java/") to code(it) }

    /** The crash screen comes from its own repository, which the desktop's checks leave out. The app's have it. */
    private fun notHere(vararg names: String) = if (File(root, "shared-libraries/crash-recovery/src/main").isDirectory) emptySet() else names.toSet()

    private val ask = "Something is kept in a new place, or no longer is. Decide what a copy does with it and say so in this file."

    @Test fun everyTableIsDecided() {
        val listed = code(File(main, "data/AppDatabase.kt")).substringAfter("entities = [").substringBefore("]")
        assertEquals(ask, tables.keys.toSortedSet(), Regex("""(\w+)::class""").findAll(listed).map { it.groupValues[1] }.toSortedSet())
        assertEquals("One Room database", listOf("data/AppDatabase.kt"), sources.filter { "@Database(" in it.value }.keys.toList())
    }

    @Test fun everySettingsFileIsDecided() {
        val found = sources.values.flatMap { t -> Regex("""getSharedPreferences\(\s*([^,)]+),""").findAll(t).map { it.groupValues[1].trim() } }.toSortedSet()
        assertEquals(ask, (settingsFiles.keys - notHere("ENTRY_PREFS_NAME")).toSortedSet(), found)
        val others = sources.filter { (_, t) -> Regex("""DataStore|getDefaultSharedPreferences|SQLiteOpenHelper|openOrCreateDatabase|openFileOutput|getDir\(|noBackupFilesDir|getExternalFilesDir|externalMediaDirs""").containsMatchIn(t) }
        assertEquals("A way of keeping things that this test doesn't know", emptySet<String>(), others.keys)
    }

    @Test fun everyKeyOfTheSessionIsDecided() {
        val t = sources.getValue("data/SessionStore.kt")
        assertEquals(ask, session.keys.toSortedSet(), Regex("""const val (KEY_\w+)""").findAll(t).map { it.groupValues[1] }.toSortedSet())
        val carried = t.substringAfter("CARRIED = listOf(").substringBefore(")").split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        assertEquals(session.filterValues { it == In("settings") }.keys, carried)
        val taken = t.substringAfter("fun takeOver(").substringBefore("fun bringOpens(")
        for (k in carried) assertTrue("$k never comes back", "($k," in taken)
    }

    @Test fun everyFolderIsDecided() {
        val whole = Regex("""\b(?:app)?(?:files|data)Dir\b|getDatabasePath\(""", RegexOption.IGNORE_CASE)
        val named = Regex("""(?:\bapp)?(?:files|data)Dir\s*(?:,|\.resolve\()\s*((?:\w+\.)*\w+|"[^"]+")\s*\)|getDatabasePath\(("[^"]+")\)""", RegexOption.IGNORE_CASE)
        val found = sortedSetOf<String>()
        val rest = sortedSetOf<String>()
        for ((path, t) in sources) {
            named.findAll(t).forEach { m -> found += (m.groupValues[1] + m.groupValues[2]).let { if (it.startsWith('"')) it else it.substringAfter("benchmark.") } }
            if (whole.containsMatchIn(named.replace(t, ""))) rest += path
        }
        // A copy writes under names out of its own list, and goes through these by a variable.
        found -= setOf("folder", "place.folder", "name", "filesDir.absolutePath")
        assertEquals(ask, (folders.keys - notHere("EXIT_SEEN_FILE_NAME", "ATTEMPT_FILE_NAME", "HISTORY_DIR_NAME", "FILE_NAME", "STREAK_FILE_NAME", "QUARANTINE_META_FILE", "QUARANTINE_DIR")).toSortedSet(), found)
        assertEquals("A file hands on the app's whole folder. Say here where it ends up.", (handsOn.keys - notHere(*handsOn.keys.filter { "/crashrecovery/" in it }.toTypedArray())).toSortedSet(), rest)
        assertTrue(handsOn.values.all { it.isNotBlank() })
    }

    @Test fun whatIsInReallyIsWrittenAndRead() {
        val profile = sources.getValue("data/backup/CopyProfile.kt"); val more = sources.getValue("domain/backup/CopyMore.kt"); val all = sources.getValue("data/backup/CopyOfEverything.kt")
        for ((where, d) in tables + settingsFiles + session) if (d is In) {
            val k = "\"${d.key}\""
            val inTwo = listOf(profile, more).any { "put($k" in it && (Regex.escape(k).toRegex().findAll(it).count() >= 2) } || Regex.escape(k).toRegex().findAll(all).count() >= 2
            assertTrue("$where: nothing writes and reads ${d.key}", inTwo || d.key == "fonebrew/nodes/")
        }
        for ((_, d) in folders) if (d is In) assertTrue(d.key, "\"${d.key}\"" in all.substringAfter("companion object"))
    }

    @Test fun everyReasonIsThereAndEveryWordIsUsed() {
        val every = (tables.values + settingsFiles.values + session.values + folders.values)
        assertTrue(every.all { (it as? Out)?.why?.isNotBlank() ?: true && (it as? NotTheirs)?.why?.isNotBlank() ?: true })
        assertEquals(LeftOut.entries.toSet(), every.filterIsInstance<Out>().map { it.said }.toSet())
    }
}
