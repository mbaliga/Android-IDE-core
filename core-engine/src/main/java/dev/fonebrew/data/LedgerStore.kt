package dev.fonebrew.data

import dev.fonebrew.data.dao.LedgerDao
import dev.fonebrew.domain.ledger.LedgerEntry
import dev.fonebrew.domain.ledger.LedgerMoney
import dev.fonebrew.ui.state.LedgerSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

/**
 * Room-backed implementation of the [LedgerSource] seam.
 *
 * This is the concrete data-layer source the UI seam ([dev.fonebrew.ui.state.LedgerSource])
 * deliberately omits from the open-core interface set — the host wires it at startup with a real
 * [LedgerDao]. It does two things and nothing more:
 *
 * - [entries] streams the persisted ledger, mapping each row through the pure
 *   [LedgerMapper] so the presenter only ever sees domain [LedgerEntry]s, never Room entities.
 * - [append] writes one entry per turn (and one per Council member on a fan-out).
 *
 * The append-only contract lives in the DAO (insert-only, no update/delete); this store is a
 * thin, side-effect-free adapter over it. On-thesis: an **on-device** read/write only — no
 * telemetry, no server rollup.
 */
class LedgerStore(
    private val dao: LedgerDao,
    /** When the person's currency last changed. */
    private val moneySince: () -> Flow<Long> = { flowOf(0L) },
) : LedgerSource {

    /** The full ledger as domain entries, re-emitted on every append. Money from before the currency changed is left out of it. */
    override fun entries(): Flow<List<LedgerEntry>> =
        combine(dao.all(), moneySince()) { rows, since -> LedgerMoney.countedFrom(rows.map(LedgerMapper::toDomain), since) }

    /** Append one ledger entry (mapped to its persistable row). */
    suspend fun append(entry: LedgerEntry) = dao.insert(LedgerMapper.toEntity(entry))

    /** Adds what a copy brought. Only what isn't here yet may be in [list]. */
    suspend fun bringIn(list: List<LedgerEntry>) = dao.insertAll(list.map(LedgerMapper::toEntity))
}
