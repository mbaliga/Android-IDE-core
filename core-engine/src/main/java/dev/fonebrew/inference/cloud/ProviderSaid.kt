// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.inference.cloud

import dev.fonebrew.domain.net.Trouble
import java.io.IOException

/** What to tell a person when a cloud model didn't answer, or stopped. Whatever comes in here has had the key taken out already. */
internal object ProviderSaid {
    /** [t] is the connection failing; without one, the provider answered with [code] and [body]. */
    fun failed(who: String, code: Int?, body: String?, t: Throwable?): Exception = when {
        code != null && code !in 200..299 -> IllegalStateException(Trouble.answered(who, code, Trouble.reasonIn(body)), t)
        t != null -> IOException("$who didn't answer. " + Trouble.of(t, "The connection was lost. Try again."), t)
        else -> IllegalStateException("$who gave an answer Fonebrew can't use. Try again.")
    }

    /** An error in the middle of an answer comes as "kind: words". The kind stays, in brackets, because it names what to look up. */
    fun midway(who: String, error: String): String {
        val kind = error.substringBefore(": ", "").takeIf { it.isNotBlank() && it != "error" }
        val words = error.substringAfter(": ").trim().take(300)
        val what = "$who stopped before the end" + (kind?.let { " ($it)" } ?: "") + "."
        return if (words.isEmpty()) "$what Try again." else "$what It said: $words" + if (words.last() in ".!?") "" else "."
    }
}
