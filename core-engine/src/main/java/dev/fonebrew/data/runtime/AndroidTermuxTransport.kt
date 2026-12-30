package dev.fonebrew.data.runtime

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import dev.fonebrew.domain.execution.TermuxExecutionProvider
import dev.fonebrew.domain.runtime.termux.TermuxCorrelation
import dev.fonebrew.domain.runtime.termux.TermuxPaths
import dev.fonebrew.domain.runtime.termux.TermuxRun
import dev.fonebrew.domain.runtime.termux.TermuxRunResult
import dev.fonebrew.domain.runtime.termux.TermuxSeen
import dev.fonebrew.domain.runtime.termux.TermuxTransport
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The only place that talks to Termux's RUN_COMMAND service. It sends an absolute executable and an
 * argv (never a shell line it assembled), correlates the answer with a random id + secret nonce on a
 * PendingIntent made unique by its data URI and a counter request code, and reports "no answer" as
 * [TermuxRunResult.unreachable] — which says nothing about whether the command ran.
 * Runtime behaviour (Termux config, the permission dialog, delivery timing) is owner-verified.
 */
class AndroidTermuxTransport(private val context: Context) : TermuxTransport {
    fun isInstalled(): Boolean = runCatching { context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0) }.isSuccess

    fun hasRunCommandPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, RUN_COMMAND_PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Whether this Termux defines that permission at all. The build on Google Play doesn't, and nothing can be asked of it. */
    fun takesCommands(): Boolean = runCatching { context.packageManager.getPermissionInfo(RUN_COMMAND_PERMISSION, 0) }.isSuccess

    private val remembered get() = context.getSharedPreferences("termux", Context.MODE_PRIVATE)

    fun seen() = TermuxSeen(isInstalled(), takesCommands(), hasRunCommandPermission(), remembered.getBoolean(ANSWERED, false))

    fun readiness(): TermuxExecutionProvider.Readiness = when {
        !isInstalled() -> TermuxExecutionProvider.Readiness.NotReady("Termux is not installed")
        !hasRunCommandPermission() -> TermuxExecutionProvider.Readiness.NotReady("Fonebrew does not have the 'Run commands in Termux environment' permission")
        else -> TermuxExecutionProvider.Readiness.Ready
    }

    fun setupHint(): String = when {
        !isInstalled() -> "Install Termux first."
        !hasRunCommandPermission() -> "Grant Fonebrew the Android 'Run commands in Termux environment' permission."
        else -> "In Termux set allow-external-apps=true in ~/.termux/termux.properties, then try again."
    }

    override suspend fun run(run: TermuxRun): TermuxRunResult {
        (readiness() as? TermuxExecutionProvider.Readiness.NotReady)?.let { return TermuxRunResult.unreachable(it.why) }
        val executable = try { TermuxPaths.normalizeExecutable(run.executable) } catch (e: IllegalArgumentException) { return TermuxRunResult.unreachable("refused: ${e.message}") }
        val id = TermuxCorrelation.newId(); val nonce = TermuxCorrelation.newNonce()
        val waiter = TermuxResultBus.register(id, nonce)
        try {
            val callback = Intent(context, TermuxResultService::class.java)
                .setData(Uri.parse(TermuxCorrelation.resultUri(id)))
                .putExtra(TermuxResultService.EXTRA_NONCE, nonce)
            val flags = PendingIntent.FLAG_ONE_SHOT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pending = PendingIntent.getService(context, TermuxCorrelation.nextRequestCode(), callback, flags)
            val intent = Intent().setClassName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE).setAction(RUN_COMMAND_ACTION)
                .putExtra("com.termux.RUN_COMMAND_PATH", executable)
                .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", run.args.toTypedArray())
                .putExtra("com.termux.RUN_COMMAND_WORKDIR", TermuxPaths.normalizeWorkDir(run.workDir))
                .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
                .putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pending)
                .putExtra("com.termux.RUN_COMMAND_COMMAND_LABEL", "Fonebrew")
                .apply { run.stdin?.let { putExtra("com.termux.RUN_COMMAND_STDIN", it) } }
            try { ContextCompat.startForegroundService(context, intent) }
            catch (e: SecurityException) { return TermuxRunResult.unreachable("Android refused to contact Termux (${e.javaClass.simpleName})") }
            catch (e: IllegalStateException) { return TermuxRunResult.unreachable("Android would not start Termux's service from the background (${e.javaClass.simpleName})") }
            val r = withTimeoutOrNull(run.timeoutMs) { waiter.await() }
            // Only the greeting decides this: an ordinary command may run longer than anyone waits for it.
            if (r?.ok == true || run === HELLO) remembered.edit().putBoolean(ANSWERED, r?.ok == true).apply()
            return r ?: TermuxRunResult.unreachable("Termux did not answer within ${run.timeoutMs / 1000}s")
        } finally {
            TermuxResultBus.unregister(id)
        }
    }

    companion object {
        private const val ANSWERED = "answered"
        /** The smallest thing that shows Termux takes commands from here. */
        val HELLO = TermuxRun(TermuxPaths.SH, listOf("-c", "echo hello"), timeoutMs = 15_000)
        const val TERMUX_PACKAGE = "com.termux"
        const val RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
        const val RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND"
        const val RUN_COMMAND_PERMISSION = "com.termux.permission.RUN_COMMAND"
    }
}
