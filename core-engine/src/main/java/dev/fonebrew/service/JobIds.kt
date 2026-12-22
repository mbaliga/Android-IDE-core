// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.service

/** The numbers Android knows this app's scheduled jobs by. Two jobs with one number push each other out, whatever service they start. */
object JobIds {
    const val COPIES = 4107
    const val LOOPS = 4108
    const val TIDY = 4109
    const val GIT = 4110
    val ALL = listOf(COPIES, LOOPS, TIDY, GIT)
}
