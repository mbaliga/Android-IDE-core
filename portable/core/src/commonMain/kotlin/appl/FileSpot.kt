// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.develop.project

/** A place in a file: [line] is 1-based, and the columns are where the words sit on it. */
data class FileSpot(val path: String, val line: Int, val startCol: Int, val endCol: Int)
