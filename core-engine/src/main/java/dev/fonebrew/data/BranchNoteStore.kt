package dev.fonebrew.data

import android.content.Context
import dev.fonebrew.domain.tree.BranchNote
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** What each branch came to, by the first turn that is its own. Beside the tree, never in it. */
class BranchNoteStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("fonebrew.branchnotes", Context.MODE_PRIVATE)
    private val _notes = MutableStateFlow(
        prefs.all.mapNotNull { (id, v) ->
            runCatching { JSONObject(v as String) }.getOrNull()?.let { id to BranchNote(it.optString("text"), it.optString("leaf"), if (it.isNull("by")) null else it.optString("by")) }
        }.toMap(),
    )
    val notes: StateFlow<Map<String, BranchNote>> = _notes.asStateFlow()

    fun set(childId: String, note: BranchNote) {
        _notes.value = _notes.value + (childId to note)
        prefs.edit().putString(childId, JSONObject().put("text", note.text).put("leaf", note.leafId).put("by", note.by ?: JSONObject.NULL).toString()).apply()
    }
}
