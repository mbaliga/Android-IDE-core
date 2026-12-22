package dev.fonebrew.data

import android.content.Context
import dev.fonebrew.domain.cloud.CloudProvider
import dev.fonebrew.domain.cost.FreeAllowance
import dev.fonebrew.domain.cost.FreeCandidate
import dev.fonebrew.domain.cost.FreeNeeds
import dev.fonebrew.domain.cost.FreePick
import dev.fonebrew.domain.cost.FreeTierCatalog
import dev.fonebrew.domain.cost.FreeTierMatch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/**
 * Which providers' free allowances may be used, in the order the person put them, and which of them said
 * today that theirs is used up. Off until it is turned on, and turning it on names nobody by itself.
 */
class FreeAllowanceStore(
    context: Context,
    private val providers: ProviderStore,
    private val usage: FreeTierUsageStore,
    private val catalog: () -> FreeTierCatalog,
    private val today: () -> String = { LocalDate.now().toString() },
) {
    data class Choices(val on: Boolean = false, val order: List<String> = emptyList(), val turnedAway: Map<String, String> = emptyMap())

    private val prefs = context.applicationContext.getSharedPreferences("fonebrew.freeallowance", Context.MODE_PRIVATE)
    private val _choices = MutableStateFlow(
        Choices(
            prefs.getBoolean("on", false), prefs.getString("order", "").orEmpty().split('\n').filter { it.isNotBlank() },
            prefs.getString("away", "").orEmpty().split('\n').mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap(),
        ),
    )
    val choices: StateFlow<Choices> = _choices.asStateFlow()

    fun setOn(on: Boolean) = save(_choices.value.copy(on = on))

    /** Adds [id] at the end, or takes it out. */
    fun toggle(id: String) = _choices.value.let { c -> save(c.copy(order = if (id in c.order) c.order - id else c.order + id)) }

    /** Moves [id] one place earlier. */
    fun sooner(id: String) = _choices.value.let { c ->
        val i = c.order.indexOf(id)
        if (i > 0) save(c.copy(order = c.order.toMutableList().apply { add(i - 1, removeAt(i)) }))
    }

    fun turnedAway(id: String) = _choices.value.let { c -> save(c.copy(turnedAway = c.turnedAway + (id to today()))) }

    fun candidate(p: CloudProvider): FreeCandidate {
        val u = usage.today()[p.id] ?: ProviderUsage()
        return FreeCandidate(
            p.id, p.displayName, p.model, FreeTierMatch.match(p, catalog()), providers.hasApiKey(p.id),
            u.requestsToday, u.tokensToday, u.tokensThisMonth, p.supportsVision, p.kind.supportsSearch, p.contextWindow,
            _choices.value.turnedAway[p.id] == today(),
        )
    }

    /** Who would take a question for free now; null when this is off. */
    fun pick(needs: FreeNeeds = FreeNeeds()): FreePick? =
        if (!_choices.value.on) null else FreeAllowance.pick(_choices.value.order.mapNotNull { providers.byId(it) }.map { candidate(it) }, needs)

    private fun save(c: Choices) {
        _choices.value = c
        prefs.edit().putBoolean("on", c.on).putString("order", c.order.joinToString("\n"))
            .putString("away", c.turnedAway.entries.joinToString("\n") { "${it.key}\t${it.value}" }).apply()
    }

    companion object {
        /** Stands for "whoever has room" where a model's id is asked for. */
        const val MODEL_ID = "free-allowance"
    }
}
