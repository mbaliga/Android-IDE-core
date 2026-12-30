package dev.fonebrew.data.backup

import dev.fonebrew.data.Participant
import dev.fonebrew.di.AppContainer
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.backup.Brought
import dev.fonebrew.domain.backup.CopiedLoops
import dev.fonebrew.domain.backup.CopyFile
import dev.fonebrew.domain.backup.CopyMore
import dev.fonebrew.domain.sync.TreeArchive
import dev.fonebrew.domain.sync.TreeBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipException

/**
 * Saves everything to one file, and brings one back. Bringing back only ever adds: a message, to-do, persona
 * or document that is already on this phone stays as it is here. A loop that differs comes in beside the one
 * here ([CopiedLoops]). What stayed out is said.
 *
 * Left out on purpose: keys and tokens (they never leave the Keystore), downloaded models (they can be
 * downloaded again), code projects, which are saved one by one from Develop
 * ([dev.fonebrew.domain.project.ProjectZip]), and the rest of [dev.fonebrew.domain.backup.LeftOut]. What was
 * left out is said each time. CopyHoldsEverythingTest names every place the app keeps something, so a new
 * one can't be forgotten here.
 */
class CopyOfEverything(private val container: AppContainer, private val filesDir: File) {
    private val _note = MutableStateFlow<String?>(null)
    /** How the last one went, in a sentence, or that one is under way. */
    val note: StateFlow<String?> = _note
    private val _busy = MutableStateFlow(false)
    private val more = CopyMoreStores(container)
    val busy: StateFlow<Boolean> = _busy

    /** [undo] takes away a file that was only half written, which nobody should take for a copy. */
    fun save(undo: () -> Unit = {}, open: () -> OutputStream?) = go("Saving a copy", "That copy couldn't be saved.") {
        val out = open() ?: error("That place couldn't be opened.")
        try { write(out) } catch (t: Throwable) { undo(); throw t }
        dev.fonebrew.domain.backup.saidOfCopy(container.projectRegistry.projects.value.map { it.name })
    }

    /** The same copy with nothing said about it, for one that saves itself. False when another is under way. */
    suspend fun saveQuietly(open: () -> OutputStream?): Boolean {
        if (!_busy.compareAndSet(expect = false, update = true)) return false
        try {
            withContext(Dispatchers.IO) { write(open() ?: error("That place couldn't be opened.")) }
            return true
        } finally {
            _busy.value = false
        }
    }

    fun bringBack(open: () -> InputStream?) = go("Bringing it back", "That file isn't a Fonebrew copy, or it is damaged.") {
        val input = open() ?: error("That file couldn't be opened.")
        read(input).toString()
    }

    private fun go(doing: String, failed: String, work: suspend () -> String) {
        if (!_busy.compareAndSet(expect = false, update = true)) return
        _note.value = doing
        container.keepAlive("copy", true)
        container.workScope.launch {
            var said = failed
            try {
                said = withContext(Dispatchers.IO) { work() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: ZipException) {
            } catch (_: org.json.JSONException) {
            } catch (_: java.io.EOFException) { // it was broken off when it was made or copied
            } catch (e: java.io.IOException) {
                said = dev.fonebrew.domain.net.Trouble.of(e, failed)
            } catch (e: Exception) {
                said = e.message ?: failed
            } finally {
                // First what became of it, then that it is over: whoever waits for the end reads it right after.
                _note.value = said
                _busy.value = false
                container.keepAlive("copy", false)
            }
        }
    }

    private suspend fun write(out: OutputStream) {
        val s = container.sessionStore
        val documents = container.documentStore.documents.value
        val profile = CopyProfile(
            filesDir = filesDir.absolutePath,
            looks = looks(),
            starred = s.bookmarkedRoots.value, archived = s.archivedRoots.value,
            titles = s.conversationTitles.value, projects = s.conversationProjects.value,
            notes = container.notesStore.notes.value, incidents = container.incidentsStore.incidents.value,
            loops = container.loopStore.loops.value, tasks = container.taskStore.tasks.first(),
            council = container.councilStore.participants.value, documents = documents,
        )
        val rest = more.read()
        val nodes = container.repository.tree().allNodes()
        val files = FLAT.asSequence().flatMap { folder ->
            File(filesDir, folder).listFiles { f -> f.isFile && !(folder == "videos" && f.extension != "mp4") }.orEmpty().asSequence().map { CopyFile.Place(folder, listOf(it.name)) to it }
        } + documents.asSequence().flatMap { d ->
            container.documentStore.filesOf(d.id).asSequence().map { CopyFile.Place(DOCUMENTS, listOf(d.id, it.name)) to it }
        }
        CopyFile.write(
            out,
            sequenceOf(CopyFile.PROFILE to profile.toJson(System.currentTimeMillis()), CopyFile.MORE to rest.toJson()) +
                sequenceOf(TreeArchive.MANIFEST_PATH to TreeArchive.write(emptyList()).getValue(TreeArchive.MANIFEST_PATH)) +
                nodes.asSequence().map { TreeArchive.write(listOf(it)).entries.last().toPair() },
            files,
        )
    }

    private suspend fun read(input: InputStream): Brought {
        val start = java.io.PushbackInputStream(input.buffered(), 1)
        val first = start.read()
        if (first >= 0) start.unread(first)
        val texts = LinkedHashMap<String, String>()
        var profile: CopyProfile? = null
        var rest: CopyMore? = null
        if (first == '{'.code) {
            // The single JSON file this app exported before copies were zips.
            val json = start.use { it.readBytes() }.toString(Charsets.UTF_8)
            val tree = JSONObject(json).optJSONObject("tree") ?: error("That file isn't a Fonebrew copy.")
            for (k in tree.keys()) texts[k] = tree.getString(k)
            TreeArchive.readObject3dFiles(texts).forEach { (name, bytes) ->
                CopyFile.placeOf(CopyFile.nameOf(CopyFile.Place("objects3d", listOf(name))), FOLDERS)?.let { put(it, bytes.inputStream()) }
            }
            profile = CopyProfile.fromJson(json)
        } else {
            CopyFile.read(start, FOLDERS, { name, text ->
                when (name) {
                    CopyFile.PROFILE -> profile = CopyProfile.fromJson(text)
                    // The chats matter more than what is around them, so a damaged one of these costs only itself.
                    CopyFile.MORE -> rest = runCatching { CopyMore.fromJson(text) }.getOrNull()
                    else -> texts[name] = text
                }
            }) { place, bytes -> put(place, bytes) }
        }
        val p = profile ?: if (texts.keys.any { it == TreeArchive.MANIFEST_PATH }) CopyProfile() else error("That file isn't a Fonebrew copy.")

        val had = container.repository.tree().allNodes().map { it.id }.toSet()
        val incoming = texts.entries.flatMap { (k, v) -> runCatching { TreeArchive.read(mapOf(k to v)) }.getOrDefault(emptyList()) }
        val plan = TreeBackup.importPlan(incoming, had)
        // What is said about a chat goes in before the chat: if the app is closed in between, a second try still sees the chat as new and puts both right.
        val s = container.sessionStore
        val newRoots = plan.toInsert.filter { it.parentId == null }.map { it.id }.toSet()
        for (id in p.starred) if (id in newRoots && id !in s.bookmarkedRoots.value) s.toggleBookmark(id)
        for (id in p.archived) if (id in newRoots && id !in s.archivedRoots.value) s.toggleArchived(id)
        for ((id, title) in p.titles) if (id in newRoots) s.setConversationTitle(id, title)
        for ((id, name) in p.projects) if (id in newRoots) s.setConversationProject(id, name)

        container.repository.insertAll(plan.toInsert.map { it.movedFrom(p.filesDir, filesDir.absolutePath) })

        val loops = CopiedLoops.toBring(p.loops, container.loopStore.loops.value)
        for (loop in loops) {
            container.loopCommandYes.forget(loop.id)
            if (!container.loopStore.save(loop)) error("This phone is full. Make some room and bring the copy back again.")
        }
        val tasks = container.taskStore.addMissing(p.tasks)
        val notes = container.notesStore.addMissing(p.notes)
        container.incidentsStore.addMissing(p.incidents)
        val documents = container.documentStore.bringIn(p.documents)
        // Looks and which personas there are, and how, are choices, so a phone already in use keeps its own. Personas it hasn't got are added.
        val looksHere = looks()
        val personas = if (had.isEmpty()) emptyList() else missingPersonas(p.council, container.councilStore.participants.value)
        val otherPersonas = if (had.isEmpty()) 0 else container.councilStore.participants.value.associateBy { it.id }.let { here -> p.council.count { c -> here[c.id]?.let { it != c } == true } }
        personas.forEach(container.councilStore::put)
        if (had.isEmpty()) {
            p.looks["mode"]?.let(s::setThemeMode); p.looks["accent"]?.let(s::setAccentColor); p.looks["gradient"]?.let(s::setGradientColor)
            p.looks["texture"]?.toFloatOrNull()?.let(s::setTextureIntensity)
            // Only what a theme could have set: the copy is a file from outside too.
            p.looks["mode"]?.let { s.setThemeColors(p.looks["colors"]?.takeIf { c -> dev.fonebrew.domain.extension.ThemeColors.decode(c) != null }.orEmpty()) }
            if (p.council.isNotEmpty()) container.councilStore.setAll(p.council)
        }
        val here = more.read()
        val new = rest?.missingFrom(here, had + plan.toInsert.map { it.id }, container.loopStore.loops.value.map { it.id }.toSet(), fresh = had.isEmpty(), now = System.currentTimeMillis())
        if (new != null) more.add(new)
        container.runRecords.refresh()
        container.installedThemes.refresh()
        return Brought(newRoots.size, plan.toInsert.size, loops.size, tasks, notes, documents, plan.orphans.size, aroundChats = new?.aroundChats ?: 0, schedules = new?.schedules?.size ?: 0, besides = new?.addsTo(here) ?: false,
            otherMoney = rest?.takeIf { !it.sameMoney(here) }?.let { it.prices.currency to here.prices.currency },
            personas = personas.size, otherPersonas = otherPersonas,
            otherLook = had.isNotEmpty() && p.looks.any { (k, v) -> looksHere[k] != v },
            otherSettings = had.isNotEmpty() && rest?.settings.orEmpty().any { (k, v) -> here.settings[k] != v })
    }

    private fun looks(): Map<String, String> = container.sessionStore.let { s ->
        mapOf("mode" to s.themeMode.value, "accent" to s.accentColor.value, "texture" to s.textureIntensity.value.toString(), "gradient" to s.gradientColor.value, "colors" to s.themeColors.value)
    }

    /** Written beside and swapped in; a file already here is left as it is. */
    private fun put(place: CopyFile.Place, bytes: InputStream) {
        if (place.path.size != if (place.folder == DOCUMENTS) 2 else 1) return
        val to = place.path.fold(File(filesDir, place.folder)) { dir, name -> File(dir, name) }
        if (to.exists()) return
        to.parentFile?.mkdirs()
        val temp = File(to.path + ".new")
        try {
            temp.outputStream().use { bytes.copyTo(it) }
            temp.renameTo(to)
        } finally {
            temp.delete()
        }
    }

    private companion object {
        const val DOCUMENTS = "documents"
        val FLAT = listOf("images", "attachments", "objects3d", "runs", "videos", "themes")
        val FOLDERS = (FLAT + DOCUMENTS).toSet()
    }
}

/** The personas of a copy that a phone with [here] hasn't got. Each phone gives the first ones ids of its own, so one that is the same in all but that is here already. */
internal fun missingPersonas(copied: List<Participant>, here: List<Participant>): List<Participant> =
    copied.filter { c -> here.none { it.id == c.id || it == c.copy(id = it.id) } }.distinctBy { it.id }

/** A picture's path includes this app's own folder, which is different on another phone or in another build. */
internal fun MessageNode.movedFrom(old: String, new: String): MessageNode {
    if (old.isBlank() || old == new) return this
    fun slashed(s: String) = s.replace("/", "\\/")
    return copy(metadata = metadata.mapValues { (_, v) -> v.replace("$old/", "$new/").replace(slashed("$old/"), slashed("$new/")) })
}
