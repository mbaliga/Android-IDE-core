// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ubuntu

import android.content.Context
import com.sun.net.httpserver.HttpServer
import dev.fonebrew.FonebrewApp
import dev.fonebrew.security.KeystoreSecret
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** The whole core as the window meets it: lines in, lines out, with everything it keeps in a new folder. */
object Core {
    val home: File = Files.createTempDirectory("fonebrew").toFile().also { d -> Runtime.getRuntime().addShutdownHook(Thread { d.deleteRecursively() }) }
    val faults = CopyOnWriteArrayList<Throwable>()
    private val answers = ConcurrentHashMap<String, JSONObject>()
    private val states = ConcurrentHashMap<String, JSONObject>()
    private val pieces = ConcurrentHashMap<String, MutableList<JSONObject>>()
    private var n = 0
    val wire = Wire(CoroutineScope(SupervisorJob() + Dispatchers.Default), ::heard) { faults += it }

    init {
        KeystoreSecret.file = File(home, "keep.key")
        val app = FonebrewApp(Context(File(home, "data"), File(home, "cache")))
        // Under a name of its own: another thread may not touch this object until it is made.
        val to = wire
        runBlocking(Dispatchers.Main) { Rooms(app).into(to) }
    }

    private fun heard(line: String) {
        val m = JSONObject(line)
        check('\n' !in line) { "a message over two lines" }
        when {
            m.has("id") -> answers[m.get("id").toString()] = m
            m.has("state") -> states[m.getString("key")] = m.getJSONObject("state")
            m.has("piece") -> pieces.getOrPut(m.getString("key")) { CopyOnWriteArrayList() } += m.getJSONObject("piece")
        }
        synchronized(this) { (this as Object).notifyAll() }
    }
    private fun <T : Any> wait(what: String, seconds: Int, look: () -> T?): T {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        synchronized(this) {
            while (true) {
                look()?.let { return it }
                val left = (end - System.nanoTime()) / 1_000_000
                if (left <= 0) throw AssertionError("Waited $seconds seconds for $what. Faults: ${faults.map { it.stackTraceToString().take(1500) }}")
                (this as Object).wait(left.coerceAtMost(200))
            }
        }
        @Suppress("UNREACHABLE_CODE") error("never")
    }

    fun ask(op: String, vararg args: Pair<String, Any?>): JSONObject {
        val id = synchronized(this) { "${++n}" }
        wire.take(obj("id" to id, "op" to op, "args" to obj(*args)).toString())
        return wait("$op to answer", 30) { answers.remove(id) }
    }
    fun done(op: String, vararg args: Pair<String, Any?>): JSONObject = ask(op, *args).let { if (!it.getBoolean("ok")) throw AssertionError("$op said: ${it.optString("say")}\n${faults.lastOrNull()?.stackTraceToString()}"); it.getJSONObject("result") }

    fun watch(topic: String, vararg args: Pair<String, Any?>): String = (topic + JSONObject(args.toMap())).also { wire.take(obj("op" to "watch", "key" to it, "topic" to topic, "args" to obj(*args)).toString()) }
    fun leave(key: String) { wire.take(obj("op" to "unwatch", "key" to key).toString()); states.remove(key); pieces.remove(key) }
    fun written(key: String): String = pieces[key].orEmpty().joinToString("") { it.optString("text") }
    /** The first state of [key] that has what is looked for. */
    fun until(key: String, what: String, seconds: Int = 20, has: (JSONObject) -> Boolean): JSONObject =
        try { wait("$key: $what", seconds) { states[key]?.takeIf(has) } } catch (e: AssertionError) { throw AssertionError("${e.message}\nLast: ${states[key]?.toString()?.take(3000)}") }
    fun state(topic: String, vararg args: Pair<String, Any?>): JSONObject = watch(topic, *args).let { k -> until(k, "a state") { true }.also { leave(k) } }
}

fun JSONArray.all(): List<JSONObject> = (0 until length()).map(::getJSONObject)
fun JSONObject.rows(name: String = "rows"): List<JSONObject> = getJSONArray(name).all()

/** A model at an address on this computer. It answers what [says] makes of the messages it was sent. */
object Model {
    @Volatile var says: (String) -> String = { "All good." }
    /** How long it takes over a word. With none, an answer can be whole before anyone has looked. */
    @Volatile var pace = 0L
    val asked = CopyOnWriteArrayList<String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }
        createContext("/v1/models") { x -> """{"object":"list","data":[{"id":"stand-in","object":"model"}]}""".toByteArray().let { b -> x.responseHeaders.add("Content-Type", "application/json"); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { o -> o.write(b) } } }
        createContext("/v1/chat/completions") { x ->
            val body = x.requestBody.readBytes().decodeToString(); asked += body
            val words = says(body)
            x.responseHeaders.add("Content-Type", "text/event-stream"); x.sendResponseHeaders(200, 0)
            x.responseBody.use { o ->
                for (w in Regex("\\S*\\s*").findAll(words).map { it.value }.filter { it.isNotEmpty() }) { o.write("data: ${obj("choices" to listOf(obj("index" to 0, "delta" to obj("content" to w))))}\n\n".toByteArray()); o.flush(); if (pace > 0) Thread.sleep(pace) }
                o.write("data: {\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":5}}\n\ndata: [DONE]\n\n".toByteArray())
            }
        }
        start()
    }
    val address = "http://127.0.0.1:${server.address.port}/v1"

    /** Set up through Settings, as a person would, once. */
    val ready: Unit by lazy {
        Core.done("cloud.save", "id" to "other", "key" to "", "address" to address, "model" to "stand-in", "limit" to 0)
        val key = Core.watch("models")
        val id = Core.until(key, "the stand-in") { m -> m.rows().any { "stand-in" in it.getString("name") } }.rows().first { "stand-in" in it.getString("name") }.getString("id")
        Core.leave(key)
        Core.done("models.use", "id" to id)
        Unit
    }
}
