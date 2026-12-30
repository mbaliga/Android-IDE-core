// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.ledger

/** Amounts are kept without their currency, so only those since it last changed can be added up. */
object LedgerMoney {
    /** [entries] with the cost of those before [since] unknown: 0, and marked as a guess. Their tokens still count. */
    fun countedFrom(entries: List<LedgerEntry>, since: Long): List<LedgerEntry> =
        if (since <= 0) entries else entries.map { if (it.timestampMillis < since && it.estCostMinor != 0L) it.copy(estCostMinor = 0, estimated = true) else it }
}
