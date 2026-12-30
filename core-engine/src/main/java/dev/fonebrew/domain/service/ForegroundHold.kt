// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.service

/**
 * Who still needs a foreground service, and when it may be stopped. Android closes the whole app when a
 * service it was asked for is stopped before the service has said it is in the foreground, and work can be
 * over sooner than that: a download that is refused at once, a server that isn't there. So until Android has
 * delivered every start, nobody stops the service; it is told by [shown] to stop itself.
 *
 * Every service of this kind has one of these. Asking and stopping happen under its lock, so that a start
 * can't slip in between the look and the stop. JVM-tested with a stand-in for Android.
 */
class ForegroundHold {
    private val holders = HashSet<String>()
    /** Starts Android was asked for and hasn't delivered. */
    private var waiting = 0

    /** [who] is at work. [ask] asks Android for the service, and is false when it said no: then the work goes on without. */
    @Synchronized fun start(who: String, ask: () -> Boolean) { holders += who; askFor(ask) }

    /** Android had stopped the service. Whoever still works gets it back. */
    @Synchronized fun again(ask: () -> Boolean) { if (holders.isNotEmpty()) askFor(ask) }

    /** [who] is done. [stop] is called when nobody else holds the service and Android has delivered every start. */
    @Synchronized fun stop(who: String, stop: () -> Unit) { holders -= who; if (holders.isEmpty() && waiting == 0) stop() }

    /**
     * The service says it was started and is in the foreground. True when the work was over before it got here:
     * then it stops itself, by the id of this start, so that a newer one keeps it.
     */
    @Synchronized fun shown(): Boolean { if (waiting > 0) waiting--; return holders.isEmpty() && waiting == 0 }

    private fun askFor(ask: () -> Boolean) { waiting++; if (!ask()) waiting-- }
}
