// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch")

package java.time.temporal

import java.time.LocalDate

object IsoFields {
    class Field(internal val of: (LocalDate) -> Int)
    private fun thursday(d: LocalDate) = d.plusDays((3 - d.dayOfWeek.ordinal).toLong())
    val WEEK_BASED_YEAR = Field { thursday(it).year }
    val WEEK_OF_WEEK_BASED_YEAR = Field { (thursday(it).dayOfYear - 1) / 7 + 1 }
}
