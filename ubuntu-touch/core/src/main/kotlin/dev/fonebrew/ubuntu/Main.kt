// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ubuntu

import android.app.job.JobScheduler
import android.content.Context
import dev.fonebrew.FonebrewApp
import dev.fonebrew.security.KeystoreSecret
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.PrintStream
import kotlin.system.exitProcess

/**
 * Fonebrew's core as a program of its own: `java -jar … <where it keeps things> <where it may lose things>`.
 * The window starts it, writes requests to its input and reads answers from its output. When the window
 * goes, the input ends and so does this.
 */
fun main(args: Array<String>) {
    val out = PrintStream(java.io.FileOutputStream(java.io.FileDescriptor.out), false, "UTF-8")
    // Anything a library prints must not land between two messages.
    System.setOut(System.err)
    val data = File(args.getOrNull(0) ?: error("Say where Fonebrew may keep its files."))
    val cache = File(args.getOrNull(1) ?: "${data.path}/cache")
    val context = Context(data, cache)
    KeystoreSecret.file = File(context.filesDir, "settings/keep.key")
    val app = FonebrewApp(context)
    val log = File(context.cacheDir, "faults.log")
    val wire = Wire(
        CoroutineScope(SupervisorJob() + Dispatchers.Default),
        write = { out.write((it + "\n").toByteArray()); out.flush() },
        fault = { e -> runCatching { if (log.length() > 500_000) log.delete(); log.appendText("${java.time.Instant.now()} ${e.stackTraceToString()}\n") } },
    )
    // View models belong to the main thread, as on Android.
    runBlocking(Dispatchers.Main) { Rooms(app).into(wire) }
    JobScheduler.wake = { app.container.workScope.launch { app.container.loopsByThemselves.look() } }
    app.container.startOrganiser()
    wire.hello(app.container.appVersion ?: "")
    System.`in`.bufferedReader().forEachLine { wire.take(it) }
    exitProcess(0)
}
