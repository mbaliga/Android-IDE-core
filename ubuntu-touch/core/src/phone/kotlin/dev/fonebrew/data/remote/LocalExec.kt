// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * The shell and the tools that come inside the package. Ubuntu Touch lets an app run only programs from its
 * own folder, so the phone's /bin/sh is out of reach. The window says where they are; a desktop has its own.
 */
object Tools {
    private val folder: File? = System.getenv("FONEBREW_TOOLS")?.let(::File)?.takeIf { it.isDirectory }
    val shell: String = folder?.let { File(it, "sh") }?.takeIf { it.canExecute() }?.path ?: "/bin/sh"
    fun into(p: ProcessBuilder): ProcessBuilder = p.apply {
        folder?.let { environment()["PATH"] = it.path; environment()["SHELL"] = shell }
        environment()["TERM"] = "dumb"
    }

    /**
     * [words] as a group of processes of their own, so that all of them can be stopped at once. A confined
     * app may not look up which process started which.
     */
    fun group(vararg words: String): ProcessBuilder = into(ProcessBuilder(folder?.let { File(it, "setsid").path } ?: "setsid", *words))

    /** Sends [signal] to everything that [first], started with [group], has started. */
    fun signal(first: Process, signal: String) {
        runCatching { into(ProcessBuilder(shell, "-c", "kill -$signal -${first.pid()}")).redirectErrorStream(true).start().run { outputStream.close(); waitFor(2, java.util.concurrent.TimeUnit.SECONDS) } }
    }
}

/** One command from a chat, run to its end: the Android app's object of the same name, with our shell. */
object LocalExec {
    private const val MOST = 20_000

    suspend fun run(command: String, workingDir: File, timeoutSeconds: Long = 30): String = coroutineScope {
        val process = withContext(Dispatchers.IO) {
            workingDir.mkdirs()
            Tools.group(Tools.shell, "-c", command).directory(workingDir).redirectErrorStream(true).start().also { it.outputStream.close() }
        }
        val reading = async(Dispatchers.IO) { runCatching { process.inputStream.bufferedReader().readText() }.getOrDefault("") }
        if (withTimeoutOrNull(timeoutSeconds * 1000) { reading.join() } != null) {
            process.waitFor()
            cut(reading.await())
        } else {
            withContext(Dispatchers.IO) { Tools.signal(process, "KILL") }
            process.destroyForcibly()
            "${cut(withTimeoutOrNull(2_000) { reading.await() } ?: "")}\n[stopped after $timeoutSeconds seconds]"
        }
    }

    private fun cut(out: String) = if (out.length > MOST) "${out.take(MOST)}\n[cut here, ${out.length} characters in all]" else out
}
