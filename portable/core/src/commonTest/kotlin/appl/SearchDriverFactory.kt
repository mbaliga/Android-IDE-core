// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.search

/** The search tests ask for a database this way; here it is the one the iPhone uses. */
class SearchDatabaseHandle(val database: SearchDatabase)
object SearchDriverFactory { fun createInMemory() = SearchDatabaseHandle(SearchDatabase()) }
