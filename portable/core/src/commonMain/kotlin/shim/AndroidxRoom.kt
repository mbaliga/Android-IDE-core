// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused")
package androidx.room

import kotlin.reflect.KClass

// Room's marks, which say nothing here: rooms.py reads them out of the source and writes the tables itself.
annotation class Entity(val tableName: String = "", val indices: Array<Index> = [], val foreignKeys: Array<ForeignKey> = [], val primaryKeys: Array<String> = [])
annotation class Index(vararg val value: String, val unique: Boolean = false)
annotation class ForeignKey(val entity: KClass<*>, val parentColumns: Array<String>, val childColumns: Array<String>, val onDelete: Int = 1) { companion object { const val CASCADE = 5 } }
annotation class PrimaryKey(val autoGenerate: Boolean = false)
annotation class ColumnInfo(val name: String = "", val defaultValue: String = "")
annotation class Dao
annotation class Query(val value: String)
annotation class Insert(val onConflict: Int = 3)
annotation class Update
annotation class Delete
annotation class Transaction
annotation class TypeConverter
object OnConflictStrategy { const val REPLACE = 1; const val ABORT = 3; const val IGNORE = 5 }
