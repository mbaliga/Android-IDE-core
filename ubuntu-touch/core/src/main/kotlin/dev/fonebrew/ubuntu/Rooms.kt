// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ubuntu

import dev.fonebrew.FonebrewApp

/** Every topic and every op, one file for each room. */
class Rooms(val app: FonebrewApp) {
    val container = app.container
    fun into(wire: Wire) {}
}
