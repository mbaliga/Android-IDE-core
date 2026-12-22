// SPDX-License-Identifier: GPL-3.0-or-later
package android.database

interface Cursor : java.io.Closeable {
    fun moveToFirst(): Boolean
    fun getString(column: Int): String?
}
