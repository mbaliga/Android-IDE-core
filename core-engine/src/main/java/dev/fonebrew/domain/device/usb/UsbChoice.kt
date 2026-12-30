// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.device.usb

/**
 * The board that is meant once the cable has been looked at again. [chosen] stays while it is among [here]. A board that
 * was unplugged comes back under another name, so when one that the phone [canOpen] is all there is, that is the one.
 */
fun stillChosen(chosen: String?, canOpen: List<String>, here: List<String>): String? = if (chosen in here) chosen else canOpen.singleOrNull()
