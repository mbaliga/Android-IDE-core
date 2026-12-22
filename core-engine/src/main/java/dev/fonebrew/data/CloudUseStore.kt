package dev.fonebrew.data

import android.content.Context
import dev.fonebrew.domain.cloud.CloudProvider
import dev.fonebrew.domain.cost.CloudUse
import dev.fonebrew.domain.cost.UsageReport
import dev.fonebrew.domain.cost.UseMeter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.YearMonth

/**
 * Counts what every cloud text model reports using, whoever asked it (a chat, a council, a loop, the agent),
 * and holds the owner's monthly limits. The counting sits inside the engine, so nothing can go round it.
 */
class CloudUseStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("fonebrew.clouduse", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(CloudUse.fromJson(prefs.getString(KEY, null) ?: "{}"))
    val state: StateFlow<CloudUse> = _state.asStateFlow()

    fun setLimit(providerId: String, tokens: Long?) = change { it.limit(providerId, tokens) }

    fun meterFor(p: CloudProvider): UseMeter = object : UseMeter {
        override fun check() { _state.value.refusal(p.id, p.displayName, YearMonth.now())?.let { error(it) } }
        override fun used(report: UsageReport) = change { it.record(p.id, report, YearMonth.now()) }
    }

    @Synchronized private fun change(f: (CloudUse) -> CloudUse) {
        val next = f(_state.value)
        if (next == _state.value) return
        prefs.edit().putString(KEY, next.toJson()).apply()
        _state.value = next
    }

    private companion object { const val KEY = "use" }
}
