// SPDX-License-Identifier: GPL-3.0-or-later
package okhttp3.sse

import java.io.IOException
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

interface EventSource { fun request(): Request; fun cancel(); interface Factory { fun newEventSource(request: Request, listener: EventSourceListener): EventSource } }

abstract class EventSourceListener {
    open fun onOpen(eventSource: EventSource, response: Response) {}
    open fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {}
    open fun onClosed(eventSource: EventSource) {}
    open fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {}
}

object EventSources {
    fun createFactory(client: OkHttpClient): EventSource.Factory = object : EventSource.Factory {
        override fun newEventSource(request: Request, listener: EventSourceListener): EventSource {
            val r = if (request.header("Accept") == null) request.newBuilder().addHeader("Accept", "text/event-stream").build() else request
            val call = client.newCall(r)
            val es = object : EventSource { override fun request() = r; override fun cancel() = call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: IOException) = listener.onFailure(es, e, null)
                override fun onResponse(call: okhttp3.Call, response: Response) = response.use {
                    val ct = response.body?.contentType()
                    if (!response.isSuccessful) return listener.onFailure(es, null, response)
                    if (ct == null || ct.type != "text" || ct.subtype != "event-stream") return listener.onFailure(es, IllegalStateException("Invalid content-type: $ct"), response)
                    try { listener.onOpen(es, response); SseReader { id, type, data -> listener.onEvent(es, id, type, data) }.read(response.body!!.byteStream()) } catch (e: Exception) { listener.onFailure(es, e, response); return }
                    listener.onClosed(es)
                }
            })
            return es
        }
    }
}

/** Reads a text/event-stream, as the HTML standard writes it down. An event left unfinished at the end is dropped. */
internal class SseReader(private val event: (String?, String?, String) -> Unit) {
    fun read(input: java.io.InputStream) {
        var id: String? = null; var type: String? = null; var data: StringBuilder? = null; var first = true
        val line = java.io.ByteArrayOutputStream(); val buf = ByteArray(8192); var cr = false
        fun take() {
            var l = line.toByteArray().decodeToString(); line.reset()
            if (first) { l = l.removePrefix("\uFEFF"); first = false }
            if (l.isEmpty()) { data?.let { event(id, type, it.toString()) }; data = null; type = null; return }
            val k = l.substringBefore(':'); val v = if (':' in l) l.substringAfter(':').removePrefix(" ") else ""
            when (k) { "data" -> data = (data?.append('\n') ?: StringBuilder()).append(v); "event" -> type = v.ifEmpty { null }; "id" -> if ('\u0000' !in v) id = v.ifEmpty { null } }
        }
        while (true) {
            val n = input.read(buf, 0, buf.size); if (n < 0) break
            var from = 0
            for (i in 0 until n) {
                val c = buf[i].toInt()
                if (c == 10 && cr) { cr = false; from = i + 1; continue }
                cr = false
                if (c == 10 || c == 13) { line.write(buf, from, i - from); from = i + 1; take(); cr = c == 13 }
            }
            line.write(buf, from, n - from)
        }
    }
}
