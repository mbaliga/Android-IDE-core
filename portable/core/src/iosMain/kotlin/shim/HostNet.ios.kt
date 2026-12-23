// SPDX-License-Identifier: GPL-3.0-or-later
// NSURLSession under okhttp3's stand-in. Nothing is cached, no cookies are kept, and nothing is logged.
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.fonebrew.portable

import kotlinx.cinterop.*
import platform.Foundation.*
import platform.darwin.NSObject
import platform.posix.memcpy

actual class HostGate {
    private val c = NSCondition()
    actual fun lock() = c.lock()
    actual fun unlock() = c.unlock()
    actual fun await() = c.wait()
    actual fun wakeAll() = c.broadcast()
}

fun NSData.bytesOut(): ByteArray { val n = length.toInt(); val b = ByteArray(n); if (n > 0) b.usePinned { memcpy(it.addressOf(0), bytes, length) }; return b }
fun ByteArray.nsData(): NSData = if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.convert()) }

actual object HostNet {
    private class Live(val r: HostRequest, val sink: HostNetSink) { var done = false; var clock: NSTimer? = null }
    private val gate = HostLock(); private val live = HashMap<ULong, Live>()
    private fun of(t: NSURLSessionTask): Live? { gate.lock(); try { return live[t.taskIdentifier] } finally { gate.unlock() } }

    private val session: NSURLSession by lazy {
        val c = NSURLSessionConfiguration.ephemeralSessionConfiguration
        c.HTTPCookieStorage = null; c.URLCache = null; c.HTTPShouldSetCookies = false
        c.requestCachePolicy = NSURLRequestReloadIgnoringLocalCacheData
        c.timeoutIntervalForResource = 7.0 * 24 * 3600
        NSURLSession.sessionWithConfiguration(c, Delegate(), NSOperationQueue().apply { maxConcurrentOperationCount = 1 })
    }

    actual fun start(r: HostRequest, sink: HostNetSink): HostCall {
        val url = NSURL.URLWithString(r.url) ?: run { sink.done("bad address", false); return Nothing }
        val q = NSMutableURLRequest.requestWithURL(url)
        q.setHTTPMethod(r.method)
        r.headers.forEach { (k, v) -> q.addValue(v, forHTTPHeaderField = k) }
        r.body?.let { q.setHTTPBody(it.nsData()) }
        q.setTimeoutInterval(if (r.idleTimeoutMs > 0) r.idleTimeoutMs / 1000.0 else 24.0 * 3600)
        val t = session.dataTaskWithRequest(q); val l = Live(r, sink)
        gate.lock(); live[t.taskIdentifier] = l; gate.unlock()
        t.resume()
        if (r.totalTimeoutMs > 0) platform.darwin.dispatch_after(platform.darwin.dispatch_time(platform.darwin.DISPATCH_TIME_NOW, r.totalTimeoutMs * 1_000_000), platform.darwin.dispatch_get_global_queue(0, 0u)) { if (!l.done) { l.done = true; sink.done("timeout", true); t.cancel() } }
        return object : HostCall { override fun cancel() = t.cancel(); override fun pause() = t.suspend(); override fun resume() = t.resume() }
    }
    private object Nothing : HostCall { override fun cancel() {}; override fun pause() {}; override fun resume() {} }

    private val secret = setOf("authorization", "x-api-key", "x-goog-api-key", "cookie", "proxy-authorization")

    private class Delegate : NSObject(), NSURLSessionDataDelegateProtocol {
        override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveResponse: NSURLResponse, completionHandler: (NSURLSessionResponseDisposition) -> Unit) {
            val l = of(dataTask); val h = didReceiveResponse as? NSHTTPURLResponse
            if (l == null || h == null) { completionHandler(NSURLSessionResponseCancel); return }
            l.sink.response(h.statusCode.toInt(), h.allHeaderFields.map { (k, v) -> k.toString() to v.toString() }, h.URL?.absoluteString ?: l.r.url)
            completionHandler(NSURLSessionResponseAllow)
        }
        override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveData: NSData) { of(dataTask)?.sink?.data(didReceiveData.bytesOut()) }
        override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
            gate.lock(); val l = live.remove(task.taskIdentifier); gate.unlock()
            if (l == null || l.done) return
            l.done = true
            l.sink.done(didCompleteWithError?.localizedDescription, didCompleteWithError?.let { it.domain == NSURLErrorDomain && it.code == NSURLErrorTimedOut } == true)
        }
        /** A key or a sign-in never follows a redirect to another server, and https never falls back to http. */
        override fun URLSession(session: NSURLSession, task: NSURLSessionTask, willPerformHTTPRedirection: NSHTTPURLResponse, newRequest: NSURLRequest, completionHandler: (NSURLRequest?) -> Unit) {
            val l = of(task); val from = willPerformHTTPRedirection.URL; val to = newRequest.URL
            if (l == null || !l.r.followRedirects || from == null || to == null || from.scheme != to.scheme && (!l.r.allowInsecureRedirect || to.scheme != "https")) { completionHandler(null); return }
            if (from.host == to.host && from.port == to.port && from.scheme == to.scheme) { completionHandler(newRequest); return }
            val q = newRequest.mutableCopy() as NSMutableURLRequest
            q.allHTTPHeaderFields?.keys?.map { it.toString() }?.filter { it.lowercase() in secret }?.forEach { q.setValue(null, forHTTPHeaderField = it) }
            completionHandler(q)
        }
    }
}
