package dev.fonebrew.domain.loop

/**
 * Undo and redo for something edited as a whole: it keeps what the thing looked like each time the
 * editing paused, so one undo takes back one change whatever kind it was, and a drag is one change and
 * not a hundred. Linear: a new change after an undo forgets what was undone. Bounded by [most].
 */
class EditHistory<T : Any>(private val most: Int = 60) {
    private val past = ArrayDeque<T>()
    private val future = ArrayDeque<T>()
    private var present: T? = null

    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    /** Another thing is being edited now: nothing before this can be brought back. */
    fun startOver() { past.clear(); future.clear(); present = null }

    /** The editing paused, and this is how it looks. */
    fun settle(now: T) {
        val before = present
        present = now
        if (before == null || before == now) return
        past.addLast(before)
        if (past.size > most) past.removeFirst()
        future.clear()
    }

    /** What to show after taking one change back. [now] is what is on screen, settled or not. */
    fun undo(now: T): T? {
        settle(now)
        val back = past.removeLastOrNull() ?: return null
        future.addLast(now)
        present = back
        return back
    }

    fun redo(now: T): T? {
        settle(now)
        val next = future.removeLastOrNull() ?: return null
        past.addLast(now)
        present = next
        return next
    }
}
