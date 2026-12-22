// SPDX-License-Identifier: GPL-3.0-or-later
// The part of OkHttp that Fonebrew uses, over HostNet.
package okhttp3

import dev.fonebrew.portable.*
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okio.BufferedSink
import okio.BufferedSource

internal val netScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

class HttpUrl internal constructor(val scheme: String, val host: String, val port: Int, val pathSegments: List<String>, val encodedQuery: String?) {
    val isHttps get() = scheme == "https"
    val encodedPath: String get() = "/" + pathSegments.joinToString("/")
    val query: String? get() = encodedQuery?.let { pct(it) }
    fun newBuilder() = Builder(this)
    fun resolve(link: String): HttpUrl? {
        val l = link.trim(); if (l.isEmpty()) return this
        if (Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(l)) return parse(l)
        val origin = "$scheme://$authority"
        val noFrag = l.substringBefore('#')
        return when {
            noFrag.startsWith("//") -> parse("$scheme:$noFrag")
            noFrag.startsWith("/") -> parse(origin + noFrag)
            noFrag.startsWith("?") -> parse(origin + encodedPath + noFrag)
            else -> parse(origin + "/" + (pathSegments.dropLast(1) + "").joinToString("/") + noFrag)
        }
    }
    private val authority: String get() = (if (':' in host) "[$host]" else host) + if (port == (if (isHttps) 443 else 80)) "" else ":$port"
    override fun toString() = "$scheme://$authority$encodedPath" + (encodedQuery?.let { "?$it" } ?: "")
    override fun equals(other: Any?) = other is HttpUrl && other.toString() == toString()
    override fun hashCode() = toString().hashCode()

    class Builder internal constructor(u: HttpUrl) {
        private val scheme = u.scheme; private val host = u.host; private val port = u.port
        private val segs = u.pathSegments.toMutableList(); private var q = u.encodedQuery
        private fun push(s: String) { if (segs.last().isEmpty()) segs[segs.size - 1] = s else segs += s }
        fun addPathSegment(s: String) = apply { push(enc(s, SEG)) }
        fun addPathSegments(s: String) = apply { s.split('/').forEach { push(enc(it, SEG)) } }
        fun removePathSegment(i: Int) = apply { segs.removeAt(i); if (segs.isEmpty()) segs += "" }
        fun addQueryParameter(k: String, v: String?) = apply { q = (q?.let { "$it&" } ?: "") + enc(k, QUERY) + (v?.let { "=" + enc(it, QUERY) } ?: "") }
        fun query(s: String?) = apply { q = s?.let { enc(it, "$QUERY&=+") } }
        fun build() = HttpUrl(scheme, host, port, segs.toList(), q)
    }

    companion object {
        private const val SEG = "-._~!$&'()*+,;=:@"; private const val QUERY = "-._~!$'()*,;:@/?"
        private fun enc(s: String, safe: String): String = buildString {
            for (b in s.encodeToByteArray()) { val c = (b.toInt() and 0xff).toChar(); if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in safe) append(c) else { append('%'); append(HEX[c.code shr 4]); append(HEX[c.code and 15]) } }
        }
        private const val HEX = "0123456789ABCDEF"
        internal fun pct(s: String): String { val o = java.io.ByteArrayOutputStream(); var i = 0; while (i < s.length) { val c = s[i]; val v = if (c == '%' && i + 2 < s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null; if (v != null) { o.write(v); i += 3 } else { o.write(c.toString().encodeToByteArray()); i++ } }; return o.toByteArray().decodeToString() }
        /** Keeps what is already escaped and escapes the rest. */
        private fun tidy(s: String, safe: String): String = buildString { var i = 0; while (i < s.length) { if (s[i] == '%' && i + 2 < s.length && s.substring(i + 1, i + 3).toIntOrNull(16) != null) { append(s, i, i + 3); i += 3 } else { val n = if (s[i].isHighSurrogate() && i + 1 < s.length) 2 else 1; append(enc(s.substring(i, i + n), safe)); i += n } } }

        private fun parse(text: String): HttpUrl? {
            val t = text.trim(); val scheme = t.substringBefore(':', "").lowercase(); if (scheme != "http" && scheme != "https") return null
            var rest = t.substring(scheme.length + 1); if (!rest.startsWith("//")) return null
            rest = rest.trimStart('/', '\\').substringBefore('#')
            val end = rest.indexOfAny(charArrayOf('/', '\\', '?')).let { if (it < 0) rest.length else it }
            val auth = rest.substring(0, end).substringAfterLast('@'); val tail = rest.substring(end)
            val v6 = auth.startsWith("[")
            val h = (if (v6) auth.substringAfter('[').substringBefore(']', "") else auth.substringBefore(':')).lowercase()
            val p = (if (v6) auth.substringAfter(']', "") else auth.removePrefix(auth.substringBefore(':'))).removePrefix(":")
            if (h.isEmpty() || h.length > 253) return null
            if (if (v6) !h.all { it.isDigit() || it in 'a'..'f' || it == ':' || it == '.' } else !h.all { it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '.' || it == '_' }) return null
            val port = if (p.isEmpty()) (if (scheme == "https") 443 else 80) else p.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            val path = tail.substringBefore('?').replace('\\', '/'); val q = if ('?' in tail) tail.substringAfter('?') else null
            val segs = ArrayList<String>()
            val raw = path.removePrefix("/").split('/')
            raw.forEachIndexed { i, s ->
                val last = i == raw.size - 1
                when (s.lowercase()) {
                    ".", "%2e" -> if (last) segs += ""
                    "..", "%2e%2e", ".%2e", "%2e." -> { if (segs.isNotEmpty()) segs.removeAt(segs.size - 1); if (last) segs += "" }
                    else -> segs += tidy(s, SEG)
                }
            }
            if (segs.isEmpty()) segs += ""
            return HttpUrl(scheme, h, port, segs, q?.let { tidy(it, "$QUERY&=+[]") })
        }
        fun String.toHttpUrlOrNull(): HttpUrl? = parse(this)
        fun String.toHttpUrl(): HttpUrl = parse(this) ?: throw IllegalArgumentException("Expected an http or https address")
    }
}

class MediaType private constructor(private val text: String) {
    val type get() = text.substringBefore('/').lowercase()
    val subtype get() = text.substringAfter('/').substringBefore(';').trim().lowercase()
    override fun toString() = text
    companion object {
        fun String.toMediaType(): MediaType = toMediaTypeOrNull() ?: throw IllegalArgumentException("No subtype found for: \"$this\"")
        fun String.toMediaTypeOrNull(): MediaType? = if (Regex("^[A-Za-z0-9!#$%&'*+.^_`{|}~-]+/[A-Za-z0-9!#$%&'*+.^_`{|}~-]+").containsMatchIn(this)) MediaType(this) else null
    }
}

class Headers internal constructor(internal val all: List<Pair<String, String>>) : Iterable<Pair<String, String>> {
    operator fun get(n: String): String? = all.lastOrNull { it.first.equals(n, true) }?.second
    fun values(n: String): List<String> = all.filter { it.first.equals(n, true) }.map { it.second }
    fun names(): Set<String> = all.map { it.first }.toSet()
    override fun iterator() = all.iterator()
}

abstract class RequestBody {
    abstract fun contentType(): MediaType?
    open fun contentLength(): Long = -1
    open fun isOneShot() = false
    abstract fun writeTo(sink: BufferedSink)
    internal fun bytes(): ByteArray { val o = java.io.ByteArrayOutputStream(); writeTo(BufferedSink(o)); return o.toByteArray() }
    companion object {
        fun ByteArray.toRequestBody(contentType: MediaType? = null, offset: Int = 0, byteCount: Int = size): RequestBody { val b = copyOfRange(offset, offset + byteCount); return object : RequestBody() { override fun contentType() = contentType; override fun contentLength() = b.size.toLong(); override fun writeTo(sink: BufferedSink) { sink.write(b) } } }
        fun String.toRequestBody(contentType: MediaType? = null): RequestBody = encodeToByteArray().toRequestBody(if (contentType != null && "charset" !in contentType.toString()) with(MediaType) { "$contentType; charset=utf-8".toMediaType() } else contentType)
    }
}

class MultipartBody private constructor(private val boundary: String, private val type: MediaType, private val parts: List<Triple<String, MediaType?, RequestBody>>) : RequestBody() {
    override fun contentType(): MediaType = with(MediaType) { "$type; boundary=$boundary".toMediaType() }
    override fun writeTo(sink: BufferedSink) {
        for ((disposition, ct, body) in parts) { sink.write("--$boundary\r\nContent-Disposition: $disposition\r\n${ct?.let { "Content-Type: $it\r\n" } ?: ""}\r\n".encodeToByteArray()); body.writeTo(sink); sink.write("\r\n".encodeToByteArray()) }
        sink.write("--$boundary--\r\n".encodeToByteArray())
    }
    class Builder { private val parts = ArrayList<Triple<String, MediaType?, RequestBody>>(); private var type = FORM
        fun setType(t: MediaType) = apply { type = t }
        private fun q(s: String) = "\"" + s.replace("\r", "%0D").replace("\n", "%0A").replace("\"", "%22") + "\""
        fun addFormDataPart(name: String, value: String) = apply { parts += Triple("form-data; name=${q(name)}", null, with(RequestBody) { value.encodeToByteArray().toRequestBody() }) }
        fun addFormDataPart(name: String, filename: String?, body: RequestBody) = apply { parts += Triple("form-data; name=${q(name)}" + (filename?.let { "; filename=${q(it)}" } ?: ""), body.contentType(), body) }
        fun build() = MultipartBody("fb-" + java.util.UUID.randomUUID(), type, parts.toList()) }
    companion object { val FORM: MediaType = with(MediaType) { "multipart/form-data".toMediaType() } }
}

object Credentials { fun basic(user: String, password: String, cs: java.nio.charset.Charset = Charsets.UTF_8): String = "Basic " + java.util.Base64.getEncoder().encodeToString("$user:$password".toByteArray(cs)) }

class Request internal constructor(val url: HttpUrl, val method: String, val headers: Headers, val body: RequestBody?) {
    fun header(n: String): String? = headers[n]
    fun newBuilder() = Builder().also { b -> b.u = url; b.m = method; b.h += headers.all; b.b = body }
    class Builder {
        internal var u: HttpUrl? = null; internal var m = "GET"; internal val h = ArrayList<Pair<String, String>>(); internal var b: RequestBody? = null
        fun url(s: String) = apply { u = with(HttpUrl) { s.toHttpUrl() } }
        fun url(x: HttpUrl) = apply { u = x }
        fun header(n: String, v: String) = apply { check(n, v); h.removeAll { it.first.equals(n, true) }; h += n to v }
        fun addHeader(n: String, v: String) = apply { check(n, v); h += n to v }
        fun removeHeader(n: String) = apply { h.removeAll { it.first.equals(n, true) } }
        fun get() = apply { m = "GET"; b = null }
        fun post(x: RequestBody) = apply { m = "POST"; b = x }
        fun put(x: RequestBody) = apply { m = "PUT"; b = x }
        fun delete(x: RequestBody? = null) = apply { m = "DELETE"; b = x }
        fun method(x: String, y: RequestBody?) = apply { require(!(y != null && (x == "GET" || x == "HEAD"))) { "method $x must not have a request body." }; require(!(y == null && x in setOf("POST", "PUT", "PATCH"))) { "method $x must have a request body." }; m = x; b = y }
        fun build() = Request(u ?: throw IllegalStateException("url == null"), m, Headers(h.toList()), b)
        // The value never goes into the message: it can be a key.
        private fun check(n: String, v: String) { require(n.isNotEmpty() && n.all { it.code in 33..126 }) { "Unexpected header name" }; require(v.all { it == '\t' || it.code in 32..126 }) { "Unexpected character in the $n value" } }
    }
}

class ResponseBody internal constructor(private val s: java.io.InputStream, private val ct: MediaType?, private val n: Long) : Closeable {
    private val src = BufferedSource(s)
    fun byteStream(): java.io.InputStream = src.inputStream()
    fun source(): BufferedSource = src
    fun contentLength() = n
    fun contentType() = ct
    fun bytes(): ByteArray = try { src.readByteArray() } finally { close() }
    fun string(): String = bytes().decodeToString().removePrefix("\uFEFF")
    override fun close() = s.close()
}

class Response internal constructor(val request: Request, val code: Int, val headers: Headers, val body: ResponseBody?) : Closeable {
    val message: String get() = ""
    val isSuccessful get() = code in 200..299
    fun header(n: String, d: String? = null): String? = headers[n] ?: d
    fun headers(n: String): List<String> = headers.values(n)
    override fun close() { body?.close() }
}

interface Callback { fun onFailure(call: Call, e: IOException); fun onResponse(call: Call, response: Response) }

class Call internal constructor(private val client: OkHttpClient, private val req: Request) {
    private val gate = HostGate(); private var live: HostCall? = null; private var stopped = false; private var begun = false
    private var answer: Response? = null; private var failure: IOException? = null
    private var then: (() -> Unit)? = null
    fun request() = req
    fun isCanceled() = gate.held { stopped }
    fun cancel() { val c = gate.held { stopped = true; if (answer == null && failure == null) failure = IOException("Canceled"); gate.wakeAll(); live }; c?.cancel(); settle() }
    private fun settle() { val t = gate.held { if (answer == null && failure == null) null else then.also { then = null } }; t?.invoke() }

    private fun start() {
        gate.held { check(!begun) { "Already Executed" }; begun = true; if (stopped) throw IOException("Canceled") }
        val pipe = NetPipe {}
        val b = req.body; val hs = ArrayList(req.headers.all)
        b?.contentType()?.let { t -> if (hs.none { it.first.equals("Content-Type", true) }) hs += "Content-Type" to t.toString() }
        val c = HostNet.start(HostRequest(req.method, req.url.toString(), hs, b?.bytes(), client.follow, client.followSsl, client.idleMs, client.totalMs), object : HostNetSink {
            override fun response(code: Int, headers: List<Pair<String, String>>, url: String) {
                val h = Headers(headers); val n = h["Content-Length"]?.toLongOrNull()?.takeIf { h["Content-Encoding"] == null } ?: -1
                val final = with(HttpUrl) { url.toHttpUrlOrNull() } ?: req.url
                val r = Response(if (final == req.url) req else Request(final, req.method, req.headers, null), code, h, ResponseBody(pipe, h["Content-Type"]?.let { with(MediaType) { it.toMediaTypeOrNull() } }, n))
                gate.held { if (failure == null) answer = r; gate.wakeAll() }; settle()
            }
            override fun data(bytes: ByteArray) = pipe.push(bytes)
            override fun done(error: String?, timedOut: Boolean) {
                val e = when { isCanceled() -> IOException("Canceled"); timedOut -> java.net.SocketTimeoutException(error ?: "timeout"); error != null -> IOException(error); else -> null }
                pipe.end(e); gate.held { if (answer == null && failure == null) failure = e ?: IOException("no answer"); gate.wakeAll() }; settle()
            }
        })
        pipe.call = c
        gate.held { live = c; if (stopped) c else null }?.cancel()
    }
    fun execute(): Response { start(); return gate.held { while (answer == null && failure == null) gate.await(); failure?.let { throw it }; answer!! } }
    fun enqueue(cb: Callback) {
        then = { netScope.launch { val e = failure; if (e != null) cb.onFailure(this@Call, e) else try { cb.onResponse(this@Call, answer!!) } catch (_: IOException) {} } }
        try { start() } catch (e: IOException) { failure = e; settle() }
    }
}

class OkHttpClient private constructor(internal val b: Builder) {
    constructor() : this(Builder())
    internal val follow get() = b.follow; internal val followSsl get() = b.followSsl; internal val idleMs get() = b.read; internal val totalMs get() = b.call
    fun newCall(r: Request) = Call(this, r)
    fun newBuilder() = Builder().also { it.follow = b.follow; it.followSsl = b.followSsl; it.read = b.read; it.call = b.call }
    class Builder {
        internal var follow = true; internal var followSsl = true; internal var read = 10_000L; internal var call = 0L
        fun connectTimeout(n: Long, u: TimeUnit) = this
        fun writeTimeout(n: Long, u: TimeUnit) = this
        fun readTimeout(n: Long, u: TimeUnit) = apply { read = u.toMillis(n) }
        fun callTimeout(n: Long, u: TimeUnit) = apply { call = u.toMillis(n) }
        fun followRedirects(x: Boolean) = apply { follow = x }
        fun followSslRedirects(x: Boolean) = apply { followSsl = x }
        fun retryOnConnectionFailure(x: Boolean) = this
        fun build() = OkHttpClient(Builder().also { it.follow = follow; it.followSsl = followSsl; it.read = read; it.call = call })
    }
}
