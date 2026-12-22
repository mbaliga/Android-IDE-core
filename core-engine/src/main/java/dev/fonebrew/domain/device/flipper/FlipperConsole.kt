package dev.fonebrew.domain.device.flipper

import dev.fonebrew.domain.device.usb.SerialLink
import dev.fonebrew.domain.remote.ExecChunk
import dev.fonebrew.domain.remote.ShellSession
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * H02: the Flipper's CLI as a [ShellSession], so the existing terminal surface renders it unchanged.
 * Opening it needs the device lease, so it can never run beside an RPC session on the same link, and a
 * console is only offered for a [FlipperIdentity.Normal] attachment that is still current.
 *
 * Bytes pass through untouched in both directions except one: the Flipper CLI takes carriage return as
 * Enter, so a bare line feed from the terminal is sent as CR. Resize is accepted and ignored (the CLI
 * has no window-size channel). Output is raw CLI bytes, ANSI included, for the terminal's own parser.
 */
class FlipperConsole private constructor(
    private val link: SerialLink,
    private val handle: FlipperLease.Handle,
    private val pump: Job,
) : ShellSession {
    private val closed = AtomicBoolean()

    val isOpen: Boolean get() = !closed.get() && handle.isHeld

    override suspend fun send(text: String) {
        if (!isOpen) throw IOException("Flipper console is closed")
        link.write(text.replace(Regex("(?<!\r)\n"), "\r").encodeToByteArray())
    }

    override suspend fun resize(rows: Int, cols: Int) = Unit

    override suspend fun close() {
        if (!closed.compareAndSet(false, true)) return
        withContext(NonCancellable) {
            try {
                pump.cancelAndJoin()
                withTimeoutOrNull(500L) { link.setDtr(false) }
            } catch (_: IOException) {
                // USB detach can race the DTR drop; the lease is still released below.
            } finally {
                handle.release()
            }
        }
    }

    companion object {
        /** Refusal reasons are user-facing: the console states why it did not open. */
        class Refused(message: String) : IOException(message)

        suspend fun open(
            attachment: FlipperAttachment,
            identity: FlipperIdentity,
            link: SerialLink,
            lease: FlipperLease,
            scope: CoroutineScope,
            onOutput: (ExecChunk) -> Unit,
            onEnded: (String) -> Unit = {},
        ): FlipperConsole {
            if (!attachment.allows(identity, FlipperOperation.SERIAL_CONSOLE)) {
                throw Refused("This is not a verified, currently attached Flipper; the console stays closed.")
            }
            val handle = lease.tryAcquire("serial console")
                ?: throw Refused("The Flipper is in use by ${lease.heldBy ?: "another task"}.")
            try {
                link.setDtr(true)
                link.write("\r".encodeToByteArray())
            } catch (failure: Throwable) {
                handle.release()
                throw failure
            }
            lateinit var console: FlipperConsole
            val pump = scope.launch {
                var reason = "Flipper console closed"
                try {
                    while (isActive && handle.isHeld) {
                        val byte = try {
                            link.read(1, IDLE_POLL_MS)
                        } catch (failure: IOException) {
                            // An idle CLI is not an error; a detached or closed link is. Both surface as IOException,
                            // and only the transport's timeout wording is treated as idle.
                            if (failure.message?.contains("timed out") == true) continue
                            reason = "Flipper disconnected: ${failure.message}"
                            break
                        }
                        onOutput(ExecChunk(ExecChunk.StdStream.OUT, byte))
                    }
                } finally {
                    handle.release()
                    onEnded(reason)
                }
            }
            console = FlipperConsole(link, handle, pump)
            return console
        }

        private const val IDLE_POLL_MS = 250L
    }
}
