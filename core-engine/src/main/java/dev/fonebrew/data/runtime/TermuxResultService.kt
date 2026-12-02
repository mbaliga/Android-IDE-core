package dev.fonebrew.data.runtime

import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import dev.fonebrew.domain.runtime.termux.TermuxCorrelation
import dev.fonebrew.domain.runtime.termux.TermuxPluginResult
import dev.fonebrew.domain.runtime.termux.TermuxRunResult
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

/**
 * Receives Termux's RUN_COMMAND result PendingIntent. A result is delivered to a waiter only if BOTH
 * the id carried in the intent's data URI and the secret nonce in its extras match the request that
 * is waiting (see [TermuxCorrelation]); anything else — a stale result for a request whose caller
 * died, a forged intent (the service is not exported, but defence in depth is cheap) — is dropped.
 * Nothing here is persisted: long-running work is supervised through the job's files, not through
 * this one-shot callback.
 */
class TermuxResultService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent != null) TermuxResultBus.deliver(intent.data, intent.getStringExtra(EXTRA_NONCE), intent.getBundleExtra(EXTRA_RESULT_BUNDLE)?.let(::parse))
        stopSelf(startId)
        return START_NOT_STICKY
    }

    private fun parse(b: android.os.Bundle): TermuxRunResult {
        val stdout = b.getString("stdout").orEmpty(); val stderr = b.getString("stderr").orEmpty()
        val origOut = b.getString("stdout_original_length")?.toLongOrNull(); val origErr = b.getString("stderr_original_length")?.toLongOrNull()
        if ((origOut != null && origOut > stdout.length) || (origErr != null && origErr > stderr.length)) {
            return TermuxRunResult.unreachable("Termux truncated the command's output (${stdout.length} of ${origOut ?: stdout.length} characters), so the reply cannot be trusted")
        }
        // two channels: `err` is the PLUGIN's status (Activity.RESULT_OK == -1 means the plugin ran it); exitCode is the command's.
        val p = TermuxPluginResult.parse(
            err = if (b.containsKey("err")) b.getInt("err") else null, errmsg = b.getString("errmsg"),
            exitCode = if (b.containsKey("exitCode")) b.getInt("exitCode") else null,
        )
        return TermuxRunResult(p.pluginOk, p.exitCode, stdout, stderr, p.pluginMessage)
    }

    companion object {
        const val EXTRA_NONCE = "dev.fonebrew.runtime.NONCE"
        const val EXTRA_RESULT_BUNDLE = "result"
    }
}

/** In-process rendezvous between a waiting request and its result callback. */
object TermuxResultBus {
    private class Waiter(val nonce: String, val result: CompletableDeferred<TermuxRunResult>)
    private val waiting = ConcurrentHashMap<String, Waiter>()

    fun register(id: String, nonce: String): CompletableDeferred<TermuxRunResult> {
        val d = CompletableDeferred<TermuxRunResult>()
        check(waiting.putIfAbsent(id, Waiter(nonce, d)) == null) { "duplicate request id" }
        return d
    }

    fun unregister(id: String) { waiting.remove(id) }

    fun deliver(data: Uri?, nonce: String?, result: TermuxRunResult?) {
        val id = TermuxCorrelation.idFromUri(data?.toString()) ?: return
        val w = waiting[id] ?: return
        if (nonce == null || !java.security.MessageDigest.isEqual(nonce.toByteArray(), w.nonce.toByteArray())) return
        waiting.remove(id)
        w.result.complete(result ?: TermuxRunResult.unreachable("Termux returned no result"))
    }
}
