package dev.fonebrew.domain.language

import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A language server as a child process speaking LSP over stdin/stdout. The environment is explicit
 * (only [env] plus PATH), the working directory is the workspace root, and stderr is drained into a
 * bounded tail so a chatty server can never block on a full pipe. Which server binary exists on a
 * phone, and how it gets there, is a toolchain question this class does not answer.
 */
class ProcessLspTransport private constructor(private val process: Process) : LspTransport {
    private val tail = StringBuilder()

    /** The last few KB the server wrote to stderr, for "why did it die" messages. */
    val stderrTail: String get() = synchronized(tail) { tail.toString() }

    init {
        Thread {
            val buffer = ByteArray(1024)
            try {
                while (true) {
                    val n = process.errorStream.read(buffer)
                    if (n < 0) break
                    synchronized(tail) {
                        tail.append(String(buffer, 0, n, Charsets.UTF_8))
                        if (tail.length > TAIL_MAX) tail.delete(0, tail.length - TAIL_MAX)
                    }
                }
            } catch (_: IOException) {
            }
        }.apply { isDaemon = true; name = "lsp-stderr" }.start()
    }

    override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
        process.outputStream.write(bytes)
        process.outputStream.flush()
    }

    override suspend fun read(buffer: ByteArray): Int = withContext(Dispatchers.IO) {
        try { process.inputStream.read(buffer) } catch (_: IOException) { -1 }
    }

    override fun close() {
        process.destroy()
        // A server that ignores SIGTERM must not outlive its session.
        Thread { if (!process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) process.destroyForcibly() }.apply { isDaemon = true }.start()
    }

    companion object {
        private const val TAIL_MAX = 4096

        fun start(command: List<String>, workDir: File, env: Map<String, String> = emptyMap()): ProcessLspTransport {
            require(command.isNotEmpty()) { "empty command" }
            val builder = ProcessBuilder(command).directory(workDir)
            val keepPath = System.getenv("PATH")
            builder.environment().clear()
            if (keepPath != null) builder.environment()["PATH"] = keepPath
            builder.environment().putAll(env)
            return ProcessLspTransport(builder.start())
        }
    }
}
