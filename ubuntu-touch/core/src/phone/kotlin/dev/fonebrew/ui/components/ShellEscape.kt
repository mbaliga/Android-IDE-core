// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.components

// CommandPalette.kt holds these two beside its Compose code; the chat needs only them.
fun isShellEscape(input: String): Boolean = input.trimStart().startsWith("!")
fun shellEscapeCommand(input: String): String? =
    if (isShellEscape(input)) input.trimStart().removePrefix("!").trim().ifEmpty { null } else null
