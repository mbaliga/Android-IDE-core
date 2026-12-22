// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.chat

/** The Android app keeps this beside its Compose sheets, which can't be compiled here. */
data class NamedVersion(val tip: String, val name: String, val at: Long, val ends: String, val here: Boolean)
