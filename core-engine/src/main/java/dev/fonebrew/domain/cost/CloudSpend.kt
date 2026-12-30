// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.cost

/** When a run that may cost money may start: with a limit that can be kept, or with "No limit" said in as many words. */
object CloudSpend {
    /** [priced] false means the app can't tell what the model costs, so a limit would only stop the run at once. */
    fun settled(cloud: Boolean, limitMinor: Long?, noLimit: Boolean, priced: Boolean): Boolean = !cloud || noLimit || (limitMinor != null && priced)

    /** The limit to hand to the run; null for one on this phone, and where none was wanted. */
    fun limit(cloud: Boolean, limitMinor: Long?, noLimit: Boolean): Long? = limitMinor.takeIf { cloud && !noLimit }
}
