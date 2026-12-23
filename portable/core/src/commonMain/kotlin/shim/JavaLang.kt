// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch")

package java.lang

object Long { fun toHexString(v: kotlin.Long): String = v.toULong().toString(16); fun parseLong(s: String): kotlin.Long = s.toLong() }
typealias Integer = kotlin.Integer
typealias Math = kotlin.Math
typealias System = kotlin.System
