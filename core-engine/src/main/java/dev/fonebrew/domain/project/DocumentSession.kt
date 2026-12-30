package dev.fonebrew.domain.project

import dev.fonebrew.domain.editor.edit.EditKind
import dev.fonebrew.domain.editor.buffer.EncodeResult
import dev.fonebrew.domain.editor.buffer.OpenResult
import dev.fonebrew.domain.editor.buffer.RefusalReason
import dev.fonebrew.domain.editor.buffer.TextBuffer
import dev.fonebrew.domain.editor.edit.CommandResult
import dev.fonebrew.domain.editor.edit.Editor

/**
 * One open file of a project: the ONE buffer/save path for human typing, undo/redo, and hunks the
 * agent proposed and the user approved. It sits on the existing editor engine ([Editor] over a
 * rope [TextBuffer], so encoding, BOM and line endings round-trip byte-exact) and on the
 * [ProjectWorkspace] port, whose compare-and-set save is what makes "the file changed underneath
 * me" a typed state instead of silent data loss.
 *
 * State machine (all decided here, rendered by the UI):
 *  - [isDirty]            unsaved edits exist
 *  - [save] Saved         written; the base revision advances; the draft journal entry is cleared
 *  - [save] Conflict      the file on disk is no longer the revision this buffer started from;
 *                         NOTHING was written; choose [reloadFromDisk] (discard mine) or
 *                         [saveOverExternal] (keep mine, overwrite theirs — explicit)
 *  - [checkExternal]      cheap poll the UI calls on resume/focus
 *
 * Crash safety: every edit is mirrored into a [DraftJournal] (the caller decides when; a debounced
 * [persistDraft] is enough), so a killed process reopens with [Opened.recovered] holding the unsaved text.
 */
class DocumentSession private constructor(
    private val ws: ProjectWorkspace,
    val path: String,
    val editor: Editor,
    private var baseRevision: String?,
    private val journal: DraftJournal,
    /** The text and revision as last read from / written to disk; what "unchanged" means. */
    private var diskText: String,
) {
    val text: String get() = editor.text
    val isDirty: Boolean get() = editor.isDirty
    val revision: String? get() = baseRevision
    val readOnly: Boolean get() = editor.buffer.readOnly
    val encodingLabel: String get() = editor.buffer.encoding.label
    /** True when the encoding was a guess (invalid UTF-8 fell back to Latin-1): the UI must say so. */
    val encodingIsGuess: Boolean get() = editor.buffer.encoding.isGuess

    // ------------------------------------------------------------------ editing

    /**
     * Makes the document equal [newText] with ONE minimal transaction (common prefix/suffix trimmed),
     * so undo history, selections and listeners behave as for typing. This is how a Compose text
     * field's value and an approved agent hunk both enter the buffer.
     */
    fun setText(newText: String, nowMs: Long = 0): CommandResult {
        val old = editor.text
        if (old == newText) return CommandResult.NoOp("unchanged")
        var p = 0
        val max = minOf(old.length, newText.length)
        while (p < max && old[p] == newText[p]) p++
        // do not split a surrogate pair
        if (p > 0 && p < old.length && Character.isHighSurrogate(old[p - 1])) p--
        var s = 0
        while (s < max - p && old[old.length - 1 - s] == newText[newText.length - 1 - s]) s++
        if (s > 0 && old.length - s > p && Character.isLowSurrogate(old[old.length - s])) s--
        val gone = old.length - s - p
        // A phone's keyboard writes a bare line feed, whatever the file uses.
        val put = newText.substring(p, newText.length - s).let { if (it == "\n") editor.newline else it }
        val kind = when {
            put.contains('\n') || old.substring(p, p + gone).contains('\n') -> EditKind.REPLACE
            gone == 0 -> EditKind.TYPING
            put.isEmpty() && gone <= 2 -> EditKind.DELETE_BACKWARD
            else -> EditKind.REPLACE
        }
        return editor.replaceRange(p, old.length - s, put, nowMs, kind)
    }

    /** Applies an approved agent change for this file; refuses (typed) if the buffer moved on since the agent read it. */
    fun applyApproved(oldText: String, newText: String, nowMs: Long = 0): ApplyResult {
        if (editor.text != oldText) return ApplyResult.Stale
        return when (val r = setText(newText, nowMs)) {
            CommandResult.Applied -> ApplyResult.Applied
            is CommandResult.NoOp -> ApplyResult.Applied
            is CommandResult.Rejected -> ApplyResult.Refused("the editor rejected the change (${r.error})")
        }
    }

    fun undo(): Boolean = editor.undo()
    fun redo(): Boolean = editor.redo()

    // ------------------------------------------------------------------ journal

    /** Mirrors the unsaved text into the crash journal (call debounced after edits). A clean buffer clears the entry. False when it couldn't be kept. */
    fun persistDraft(nowMs: Long): Boolean {
        if (isDirty) return journal.put(Draft(path, baseRevision, editor.text, nowMs))
        journal.clear(path); return true
    }

    // ------------------------------------------------------------------ saving

    fun save(): SaveOutcome {
        if (readOnly) return SaveOutcome.ReadOnly
        val bytes = when (val e = editor.buffer.toBytes()) {
            is EncodeResult.Ok -> e.bytes
            is EncodeResult.Unrepresentable -> return SaveOutcome.Unrepresentable(e.offset, e.detail)
        }
        return write(bytes, baseRevision)
    }

    /** The user chose to keep THEIR text over an external change: re-baselines to the file's current revision, then saves. */
    fun saveOverExternal(): SaveOutcome {
        val bytes = when (val e = editor.buffer.toBytes()) {
            is EncodeResult.Ok -> e.bytes
            is EncodeResult.Unrepresentable -> return SaveOutcome.Unrepresentable(e.offset, e.detail)
        }
        return write(bytes, ws.revisionOf(path))
    }

    private fun write(bytes: ByteArray, expected: String?): SaveOutcome {
        val createOnly = expected == null
        return try {
            when (val r = ws.write(path, bytes, expectedRevision = expected, createOnly = createOnly)) {
                is WsWrite.Saved -> {
                    baseRevision = r.revision
                    diskText = editor.text
                    editor.markSaved()
                    journal.clear(path)
                    SaveOutcome.Saved(r.revision)
                }
                is WsWrite.Conflict -> SaveOutcome.Conflict(r.actualRevision)
            }
        } catch (e: WorkspaceException) {
            SaveOutcome.Failed(e.kind, e.message ?: "save failed")
        }
    }

    // ------------------------------------------------------------------ external changes

    /** Compares the file on disk with the revision this buffer started from. Never touches the buffer. */
    fun checkExternal(): ExternalState {
        val now = try { ws.revisionOf(path) } catch (_: WorkspaceException) { null }
        return when {
            now == baseRevision -> ExternalState.Unchanged
            now == null -> ExternalState.Deleted
            else -> ExternalState.Changed(now, bufferIsDirty = isDirty)
        }
    }

    /** Discards the buffer and adopts what is on disk now (the explicit answer to a conflict, or an auto-reload of a clean buffer). */
    fun reloadFromDisk(): Boolean {
        val f = try { ws.read(path) } catch (_: WorkspaceException) { return false }
        val opened = TextBuffer.open(f.bytes) as? OpenResult.Opened ?: return false
        if (opened.buffer.encoding != editor.buffer.encoding) return false // keep it simple: reopen the file instead
        editor.buffer.setAll(opened.buffer.toString())
        editor.refreshLineEndings()
        editor.markSaved()
        baseRevision = f.revision
        diskText = editor.text
        journal.clear(path)
        return true
    }

    companion object {
        sealed interface Opened {
            data class Ok(val session: DocumentSession, val recovered: Draft?) : Opened
            data class Refused(val reason: RefusalReason?, val detail: String) : Opened
        }

        /**
         * Opens [path]. A missing file opens as a NEW empty document (first save creates it, and refuses
         * to overwrite a file that appears meanwhile). A [Draft] left by a killed process is returned in
         * [Opened.Ok.recovered] — never applied silently; the UI offers it ([DocumentSession.adoptDraft]).
         */
        fun open(ws: ProjectWorkspace, path: String, journal: DraftJournal): Opened {
            val rel = WorkspacePaths.normalize(path)
            val existing = try { ws.read(rel) } catch (e: WorkspaceException) {
                if (e.kind != WorkspaceErrorKind.NOT_FOUND) return Opened.Refused(null, e.message ?: "cannot open")
                null
            }
            val buffer: TextBuffer; val rev: String?
            if (existing == null) { buffer = TextBuffer(""); rev = null }
            else when (val o = TextBuffer.open(existing.bytes)) {
                is OpenResult.Refused -> return Opened.Refused(o.reason, o.detail)
                is OpenResult.Opened -> { buffer = o.buffer; rev = existing.revision }
            }
            val s = DocumentSession(ws, rel, Editor(buffer), rev, journal, buffer.toString())
            val draft = journal.get(rel)?.takeIf { it.text != s.diskText }
            if (draft == null && journal.get(rel) != null) journal.clear(rel) // a stale draft equal to disk is noise
            return Opened.Ok(s, draft)
        }
    }

    /**
     * Puts a recovered [draft] into the buffer as an ordinary (undoable, dirty) edit. It was written on top of
     * the file as it was then, so if the file is another now, [save] says so instead of writing over it.
     */
    fun adoptDraft(draft: Draft) { setText(draft.text); baseRevision = draft.baseRevision }
}

sealed interface ApplyResult {
    object Applied : ApplyResult
    /** The buffer no longer equals what the agent read; ask the agent to re-read instead of guessing. */
    object Stale : ApplyResult
    data class Refused(val reason: String) : ApplyResult
}

sealed interface SaveOutcome {
    data class Saved(val revision: String) : SaveOutcome
    /** Nothing was written. [diskRevision] is null when the file was deleted/created underneath. */
    data class Conflict(val diskRevision: String?) : SaveOutcome
    object ReadOnly : SaveOutcome
    data class Unrepresentable(val offset: Int, val detail: String) : SaveOutcome
    data class Failed(val kind: WorkspaceErrorKind, val message: String) : SaveOutcome
}

sealed interface ExternalState {
    object Unchanged : ExternalState
    object Deleted : ExternalState
    /** [bufferIsDirty] false → safe to auto-reload; true → ask the user (reload vs keep mine). */
    data class Changed(val diskRevision: String, val bufferIsDirty: Boolean) : ExternalState
}

/** An unsaved buffer mirrored to storage for crash recovery. */
data class Draft(val path: String, val baseRevision: String?, val text: String, val savedAtMs: Long)

/** Where drafts live. A fake in tests; [dev.fonebrew.data.project.FileDraftJournal] in the app. */
interface DraftJournal {
    /** False when there was no room to keep it. */
    fun put(draft: Draft): Boolean
    fun get(path: String): Draft?
    fun clear(path: String)
    /** Every path that has a draft. */
    fun paths(): Set<String> = emptySet()
}
