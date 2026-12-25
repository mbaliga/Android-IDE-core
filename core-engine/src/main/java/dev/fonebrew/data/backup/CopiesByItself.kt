package dev.fonebrew.data.backup

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import dev.fonebrew.domain.backup.CopiesKept
import dev.fonebrew.domain.backup.CopyEvery
import dev.fonebrew.domain.backup.CopySchedule
import dev.fonebrew.service.CopyJobService
import dev.fonebrew.service.JobIds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException
import java.time.LocalDate

/**
 * Saves a copy of everything into a folder the owner chose, once a day or once a week. Off until they turn
 * it on. It writes only into that folder and clears away only copies it made there itself.
 *
 * Android's own job scheduler wakes it a few times a day and it saves only when one is due, so a restart
 * or a missed night costs hours, not a whole turn. Opening the app sets the schedule again.
 */
class CopiesByItself(context: Context, private val copies: () -> CopyOfEverything) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("copies_by_itself", Context.MODE_PRIVATE)
    private val _kept = MutableStateFlow(read())
    /** Android can wake it while a first copy is still being written; the second waits, and finds nothing due. */
    private val turn = Mutex()
    val kept: StateFlow<CopiesKept> = _kept

    /** False when the app that owns the folder won't let anyone come back to it later. */
    fun chooseFolder(tree: Uri, every: CopyEvery): Boolean {
        if (runCatching { app.contentResolver.takePersistableUriPermission(tree, ACCESS) }.isFailure) return false
        val before = _kept.value
        if (before.folder.isNotEmpty() && before.folder != tree.toString()) letGo(before.folder)
        val same = before.folder == tree.toString()
        // A new folder starts afresh: the copies in the old one stay where they are.
        set(if (same) before.copy(every = every, folderName = nameOf(tree)) else CopiesKept(every, tree.toString(), nameOf(tree)))
        schedule(again = true)
        return true
    }

    fun setEvery(every: CopyEvery) {
        set(_kept.value.copy(every = every))
        schedule(again = true)
    }

    fun turnOff() {
        val before = _kept.value
        if (before.folder.isNotEmpty()) letGo(before.folder)
        set(CopiesKept())
        app.getSystemService(JobScheduler::class.java)?.cancel(JobIds.COPIES)
    }

    fun schedule(again: Boolean = false) {
        if (_kept.value.every == null) return
        val jobs = app.getSystemService(JobScheduler::class.java) ?: return
        if (!again && jobs.getPendingJob(JobIds.COPIES) != null) return
        jobs.schedule(
            JobInfo.Builder(JobIds.COPIES, ComponentName(app, CopyJobService::class.java))
                .setPeriodic(LOOK_EVERY_MS).setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build(),
        )
    }

    /** Saves one if it is time, or [now] whatever the time. A failure is kept for the owner to see. */
    suspend fun save(now: Boolean = false) = withContext(Dispatchers.IO) { turn.withLock { saveInTurn(now) } }

    private suspend fun saveInTurn(now: Boolean) {
        val k = _kept.value
        val at = System.currentTimeMillis()
        if (k.every == null || k.folder.isEmpty() || !(now || CopySchedule.due(k, at))) return
        var file: Uri? = null
        var done = false
        try {
            val tree = Uri.parse(k.folder)
            val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val made = DocumentsContract.createDocument(app.contentResolver, folder, "application/zip", CopySchedule.fileName(LocalDate.now()))
                ?: throw FileNotFoundException()
            file = made
            // Someone else's save or bring-back is under way: this one can wait for the next look.
            done = copies().saveQuietly { app.contentResolver.openOutputStream(made, "wt") }
            if (!done || _kept.value.folder != k.folder) { done = false; return }
            val makesWay = CopySchedule.makesWay(_kept.value, made.toString())
            set(CopySchedule.saved(_kept.value, made.toString(), System.currentTimeMillis()))
            makesWay.forEach { old -> runCatching { DocumentsContract.deleteDocument(app.contentResolver, Uri.parse(old)) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val why = when (e) {
                is SecurityException, is FileNotFoundException, is IllegalArgumentException -> "that folder can't be reached any more. Choose it again."
                else -> "the copy couldn't be written there."
            }
            if (_kept.value.folder == k.folder) set(CopySchedule.failed(_kept.value, why, System.currentTimeMillis()))
        } finally {
            // Half a copy is worse than none: it looks like a safe one.
            if (!done) file?.let { f -> runCatching { DocumentsContract.deleteDocument(app.contentResolver, f) } }
        }
    }

    private fun letGo(folder: String) { runCatching { app.contentResolver.releasePersistableUriPermission(Uri.parse(folder), ACCESS) } }

    private fun nameOf(tree: Uri): String = runCatching {
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        app.contentResolver.query(folder, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: "Your folder"

    private fun set(k: CopiesKept) {
        _kept.value = k
        prefs.edit().putString(
            KEY,
            JSONObject().put("every", k.every?.name ?: "").put("folder", k.folder).put("folderName", k.folderName).put("lastAt", k.lastAt)
                .put("failedAt", k.failedAt).put("failure", k.failure ?: "").put("made", JSONArray(k.made)).toString(),
        ).apply()
    }

    private fun read(): CopiesKept = runCatching {
        val o = JSONObject(prefs.getString(KEY, null) ?: return@runCatching CopiesKept())
        val made = o.optJSONArray("made") ?: JSONArray()
        CopiesKept(
            every = CopyEvery.entries.firstOrNull { it.name == o.optString("every") }, folder = o.optString("folder"), folderName = o.optString("folderName"),
            lastAt = o.optLong("lastAt"), failedAt = o.optLong("failedAt"), failure = o.optString("failure").ifEmpty { null },
            made = (0 until made.length()).map { made.getString(it) },
        )
    }.getOrDefault(CopiesKept())

    private companion object {
        const val KEY = "kept"
        const val LOOK_EVERY_MS = 6L * 60 * 60 * 1000
        const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
