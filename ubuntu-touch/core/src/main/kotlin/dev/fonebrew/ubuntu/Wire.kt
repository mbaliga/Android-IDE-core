// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ubuntu

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** A sentence for the person. Thrown by an op that can't be done; anything else thrown is a fault of ours. */
class Say(val sentence: String, val code: String? = null) : Exception(sentence)

fun say(sentence: String): Nothing = throw Say(sentence)

typealias Args = JSONObject

fun Args.text(name: String): String = optString(name, "")
fun Args.on(name: String): Boolean = optBoolean(name, false)
fun Args.must(name: String): String = text(name).ifBlank { say("Something was missing from that. Try it again.") }

/** JSON objects written the way Kotlin reads; a null stays out, which QML reads as undefined. */
fun obj(vararg of: Pair<String, Any?>): JSONObject = JSONObject().also { o -> of.forEach { (k, v) -> if (v != null) o.put(k, plain(v)) } }
fun arr(of: Iterable<Any?>): JSONArray = JSONArray().also { a -> of.forEach { a.put(plain(it)) } }
private fun plain(v: Any?): Any = when (v) {
    null -> JSONObject.NULL
    is Iterable<*> -> if (v is JSONArray) v else arr(v)
    is Map<*, *> -> JSONObject().also { o -> v.forEach { (k, x) -> o.put(k.toString(), plain(x)) } }
    else -> v
}

/** What a topic may send between two states: a piece of text as it is written. */
class Piece(val piece: JSONObject)

/**
 * The other side of app/src/core.cpp: one JSON message per line each way (see PROTOCOL.md).
 * Topics are flows of JSON state; only what some screen is watching is worked out at all.
 */
class Wire(private val scope: CoroutineScope, private val write: (String) -> Unit, private val fault: (Throwable) -> Unit = {}) {
    private val ops = HashMap<String, suspend (Args) -> Any?>()
    private val topics = HashMap<String, (Args) -> Flow<Any>>()
    private val watched = ConcurrentHashMap<String, Job>()

    val opNames: Set<String> get() = ops.keys
    val topicNames: Set<String> get() = topics.keys

    /** [work] runs on the main thread, as a tap on Android would. */
    fun op(name: String, work: suspend (Args) -> Any?) { check(ops.put(name, work) == null) { "two of $name" } }

    /** [state] gives [JSONObject]s, and [Piece]s between them. States that say the same twice are sent once. */
    fun topic(name: String, state: (Args) -> Flow<Any>) { check(topics.put(name, state) == null) { "two of $name" } }

    fun hello(version: String) = send(obj("hello" to "fonebrew", "version" to version))

    fun take(line: String) {
        val m = runCatching { JSONObject(line) }.getOrNull() ?: return
        when (val op = m.optString("op")) {
            "watch" -> watch(m.optString("key"), m.optString("topic"), m.optJSONObject("args") ?: JSONObject())
            "unwatch" -> watched.remove(m.optString("key"))?.cancel()
            else -> answer(m.opt("id"), op, m.optJSONObject("args") ?: JSONObject())
        }
    }

    private fun watch(key: String, topic: String, args: Args) {
        val make = topics[topic] ?: return
        val job = scope.launch(Dispatchers.Default) {
            var last = ""
            make(args).catch { if (it is CancellationException) throw it; fault(it) }.collect { v ->
                if (v is Piece) send(obj("key" to key, "piece" to v.piece))
                else v.toString().let { s -> if (s != last) { last = s; sendRaw("{\"key\":${JSONObject.quote(key)},\"state\":$s}") } }
            }
        }
        watched.put(key, job)?.cancel()
    }

    private fun answer(id: Any?, op: String, args: Args) {
        scope.launch {
            val said = try {
                val work = ops[op] ?: throw Say("Fonebrew here doesn't know how to do that yet.")
                val r = withContext(Dispatchers.Main) { work(args) }
                obj("id" to id, "ok" to true, "result" to (r as? JSONObject ?: JSONObject()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Say) {
                obj("id" to id, "ok" to false, "say" to e.sentence, "code" to e.code)
            } catch (e: Throwable) {
                fault(e)
                obj("id" to id, "ok" to false, "say" to "That didn't work. ${e.message ?: e.javaClass.simpleName}")
            }
            if (id != null) send(said)
        }
    }

    private fun send(o: JSONObject) = sendRaw(o.toString())
    private fun sendRaw(line: String) = synchronized(this) { write(line) }
}

/** States only: a slow screen gets the newest one and not all of those before it. */
fun Flow<JSONObject>.newest(): Flow<Any> = conflate().distinctUntilChanged { a, b -> a === b }.flowOn(Dispatchers.Default)
