// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data

import android.content.Context
import dev.fonebrew.domain.loop.KeptDraft
import dev.fonebrew.domain.loop.LoopDraftShelf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The loops being worked on, on this phone only. Kept apart from [LoopStore], so half-made changes never
 * reach search, a copy of everything or the Git host.
 */
class LoopDraftStore(context: Context, loops: LoopStore) {
    private val prefs = context.applicationContext.getSharedPreferences("fonebrew.loopdrafts", Context.MODE_PRIVATE)
    private val _shelf = MutableStateFlow(LoopDraftShelf.decode(prefs.getString(KEY, null)))
    val shelf: StateFlow<LoopDraftShelf> = _shelf.asStateFlow()

    init {
        loops.get(LoopDraftShelf.OLD_SLOT)?.let { old ->
            if (_shelf.value.open == null) LoopDraftShelf.fromOldSlot(old, loops::get)?.let { set(_shelf.value.keep(it)) }
            loops.delete(old.id)
        }
    }

    fun keep(draft: KeptDraft) {
        if (_shelf.value.open?.copy(at = draft.at) != draft) set(_shelf.value.keep(draft))
    }

    fun letGo(key: String) {
        if (_shelf.value.of(key) != null) set(_shelf.value.letGo(key))
    }

    private fun set(shelf: LoopDraftShelf) {
        prefs.edit().putString(KEY, shelf.encode()).apply()
        _shelf.value = shelf
    }

    private companion object { const val KEY = "drafts.v1" }
}
