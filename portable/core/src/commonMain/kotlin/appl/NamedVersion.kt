// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.chat

/** A point of a chat its person gave a name. [here] is true when the chat on screen runs through it. */
data class NamedVersion(val tip: String, val name: String, val at: Long, val ends: String, val here: Boolean)
