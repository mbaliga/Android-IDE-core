package dev.fonebrew.domain.device.flipper

/**
 * The one device lease (H02). A Flipper's USB serial link has a single reader; the serial console and
 * an RPC session must never share it, or each would eat the other's bytes. One [FlipperLease] belongs
 * to one [FlipperAttachment]'s link and at most one [Handle] is live at a time. A second claimant is
 * refused by name rather than queued: the user is told who has the device instead of being left waiting.
 */
class FlipperLease {
    class Busy(val heldBy: String) : IllegalStateException("The Flipper is in use by $heldBy")

    private val lock = Any()
    private var current: Handle? = null

    val heldBy: String? get() = synchronized(lock) { current?.holder }

    /** Null when somebody else holds the lease. */
    fun tryAcquire(holder: String): Handle? = synchronized(lock) {
        if (current != null) null else Handle(holder).also { current = it }
    }

    fun acquire(holder: String): Handle = tryAcquire(holder) ?: throw Busy(heldBy ?: "another task")

    /** Run [block] while holding the lease; always released, including on failure or cancellation. */
    suspend fun <T> hold(holder: String, block: suspend (Handle) -> T): T {
        val handle = acquire(holder)
        try {
            return block(handle)
        } finally {
            handle.release()
        }
    }

    inner class Handle internal constructor(val holder: String) {
        val isHeld: Boolean get() = synchronized(lock) { current === this }

        /** Idempotent. Releasing a stale handle never frees a lease somebody else now holds. */
        fun release() {
            synchronized(lock) { if (current === this) current = null }
        }
    }
}
