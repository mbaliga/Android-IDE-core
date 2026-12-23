// SPDX-License-Identifier: GPL-3.0-or-later
// The network under okhttp3's stand-in: one request at a time, handed to the platform's own HTTP client.
package dev.fonebrew.portable

class HostRequest(
    val method: String, val url: String, val headers: List<Pair<String, String>>, val body: ByteArray?,
    val followRedirects: Boolean, val allowInsecureRedirect: Boolean, val idleTimeoutMs: Long, val totalTimeoutMs: Long,
)

/** Called from the platform's own thread, in order. [done] is always last and comes once. */
interface HostNetSink {
    fun response(code: Int, headers: List<Pair<String, String>>, url: String)
    fun data(bytes: ByteArray)
    fun done(error: String?, timedOut: Boolean)
}

interface HostCall {
    fun cancel()
    fun pause()
    fun resume()
}

expect object HostNet { fun start(r: HostRequest, sink: HostNetSink): HostCall }

/** A lock that threads can wait on. Node, which has one thread, refuses to wait. */
expect class HostGate() {
    fun lock()
    fun unlock()
    /** Lets go of the lock, waits to be woken, and takes it back. */
    fun await()
    fun wakeAll()
}

inline fun <T> HostGate.held(f: () -> T): T { lock(); try { return f() } finally { unlock() } }

/** The body of a response as it comes in. Holds a few megabytes and then asks the sender to wait. */
class NetPipe(private val onRead: () -> Unit) : java.io.InputStream() {
    private val gate = HostGate(); private val parts = ArrayDeque<ByteArray>(); private var at = 0; private var held = 0L
    private var ended = false; private var failure: java.io.IOException? = null; private var closed = false
    var call: HostCall? = null; private var paused = false

    fun push(b: ByteArray) = gate.held { if (!closed && b.isNotEmpty()) { parts.addLast(b); held += b.size; if (held > HIGH && !paused) { paused = true; call?.pause() }; gate.wakeAll() } }
    fun end(e: java.io.IOException?) = gate.held { ended = true; failure = failure ?: e; gate.wakeAll() }

    override fun read(): Int { val one = ByteArray(1); return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        onRead()
        gate.held {
            while (parts.isEmpty()) {
                if (closed) throw java.io.IOException("closed")
                failure?.let { throw it }
                if (ended) return -1
                gate.await()
            }
            val p = parts.first(); val n = minOf(len, p.size - at)
            p.copyInto(b, off, at, at + n); at += n; held -= n
            if (at == p.size) { parts.removeFirst(); at = 0 }
            if (paused && held < LOW) { paused = false; call?.resume() }
            return n
        }
    }
    override fun available(): Int = gate.held { if (parts.isEmpty()) 0 else parts.first().size - at }
    override fun close() { gate.held { if (closed) return; closed = true; parts.clear(); if (!ended) call?.cancel(); gate.wakeAll() } }
    private companion object { const val HIGH = 8L * 1024 * 1024; const val LOW = 2L * 1024 * 1024 }
}

/** Blocks this thread, as Thread.sleep does. */
expect fun pauseFor(ms: Long)
