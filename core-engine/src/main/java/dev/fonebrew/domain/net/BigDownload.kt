// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.net

/** Whether to ask before a download on a connection that may charge by the amount, such as mobile data. */
object BigDownload {
    /** Less than this is not worth a question. */
    const val SMALL = 50_000_000L

    /** [total] is null when nobody knows how big it is, which is a reason to ask. [have] is what came before. */
    fun asks(metered: Boolean, saidYes: Boolean, total: Long?, have: Long): Boolean =
        metered && !saidYes && (total == null || total - have > SMALL)

    fun words(name: String, total: Long?, have: Long): String {
        val what = when {
            total == null -> "How big $name is shows only once it starts, and a model is often several GB."
            have > 0 -> "$name still needs ${size(total - have)}."
            else -> "$name is ${size(total)}."
        }
        return "$what This connection counts how much you use, so it can cost you."
    }

    private fun size(bytes: Long) = if (bytes < 1_000_000_000) "%.0f MB".format(bytes / 1e6) else "%.1f GB".format(bytes / 1e9)
}
