// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import dev.fonebrew.domain.net.Trouble

/**
 * The last net under everything that writes. What a coroutine throws and nobody catches would end the app, also when
 * all that happened is that the phone is full. Then the one thing that couldn't be kept is said, and the app goes on.
 * Anything else goes where it went before, to the crash report.
 */
object FullPhone {
    fun install(app: Application) {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            if (goesOn(e, Thread.currentThread().stackTrace)) runCatching {
                Handler(Looper.getMainLooper()).post { Toast.makeText(app, "This phone is full, so that wasn't kept. Make some room and try again.", Toast.LENGTH_LONG).show() }
            } else before?.uncaughtException(thread, e)
        }
    }

    /**
     * A coroutine hands over what went wrong with an ordinary call, and its thread goes on afterwards. A thread that
     * really ends comes by way of its own dispatch, and nothing may hold that up.
     */
    internal fun goesOn(e: Throwable, stack: Array<StackTraceElement>): Boolean =
        Trouble.isFull(e) && stack.none { it.className == "java.lang.Thread" && it.methodName == "dispatchUncaughtException" }
}
