// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.portable

/** Node, for tests: whatever the test put in [fake] answers. */
actual object HostNet {
    var fake: ((HostRequest) -> Triple<Int, List<Pair<String, String>>, ByteArray>)? = null
    val seen = ArrayList<HostRequest>()
    actual fun start(r: HostRequest, sink: HostNetSink): HostCall {
        seen += r
        val f = fake
        if (f == null) sink.done("no network in this test", false)
        else { val (code, headers, body) = f(r); sink.response(code, headers, r.url); sink.data(body); sink.done(null, false) }
        return object : HostCall { override fun cancel() {}; override fun pause() {}; override fun resume() {} }
    }
}

actual class HostGate { actual fun lock() {}; actual fun unlock() {}; actual fun await() { throw IllegalStateException("Node can't wait") }; actual fun wakeAll() {} }
