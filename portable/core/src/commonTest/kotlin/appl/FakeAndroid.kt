// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.chatharness

import android.content.Context
import java.io.File
import java.nio.file.Files

private class Room { val root: File = Files.createTempDirectory("chatharness").toFile() }
/** A context over a fresh folder, so tests never see each other's files. */
internal class FakeContext private constructor(r: Room) : Context(File(r.root, "files").apply { mkdirs() }, File(r.root, "cache").apply { mkdirs() }, File(r.root, "assets"), "dev.fonebrew.test", "1.0-test") {
    constructor() : this(Room())
    fun rawPref(file: String, key: String): Any? = getSharedPreferences(file, 0).all[key]
}
