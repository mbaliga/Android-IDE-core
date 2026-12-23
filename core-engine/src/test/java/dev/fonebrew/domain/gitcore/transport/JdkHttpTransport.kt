package dev.fonebrew.domain.gitcore.transport

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/** Smart HTTP on the JDK's own client, for tests of what is built on the engine. The app uses OkHttpGitTransport. */
class JdkHttpTransport(private val base: String, private val login: Pair<String, String>? = null) : GitTransport {
    override val displayUrl get() = base

    override fun open(service: GitService, requestV2: Boolean, cancel: CancelToken): GitSession = object : GitSession {
        private val v2 = requestV2 && service == GitService.UPLOAD_PACK

        private fun connect(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
            login?.let { (u, p) -> setRequestProperty("Authorization", "Basic " + Base64.getEncoder().encodeToString("$u:$p".toByteArray())) }
            if (v2) setRequestProperty("Git-Protocol", "version=2")
        }

        private fun answer(c: HttpURLConnection): InputStream = when (c.responseCode) {
            200 -> c.inputStream
            401 -> throw TransportException(TransportErrorKind.AUTH_REQUIRED, "sign in first")
            else -> throw TransportException(TransportErrorKind.NOT_FOUND, "HTTP ${c.responseCode}")
        }

        override val advertisement: InputStream by lazy { answer(connect("$base/info/refs?service=${service.wire}")) }

        override fun send(payload: Payload, protocolV2: Boolean): InputStream {
            val body = ByteArrayOutputStream().also { payload.write(it) }.toByteArray()
            return answer(connect("$base/${service.wire}").apply {
                requestMethod = "POST"; doOutput = true
                setRequestProperty("Content-Type", "application/x-${service.wire}-request")
                outputStream.use { it.write(body) }
            })
        }

        override fun close() {}
    }
}
