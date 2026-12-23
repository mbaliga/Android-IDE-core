// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.components

/** An iPhone app can't start a program, so a message that begins with "!" is a message. */
fun isShellEscape(input: String): Boolean = false
fun shellEscapeCommand(input: String): String? = null
