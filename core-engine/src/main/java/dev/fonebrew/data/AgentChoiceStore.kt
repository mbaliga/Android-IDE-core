package dev.fonebrew.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How the person last let the agent work, so the next run starts from it. Each run still shows it before it begins. */
data class AgentChoices(
    /** False: it only suggests, and nothing is written until the changes are reviewed. */
    val works: Boolean = true,
    /** False: it asks before each change, test and commit. */
    val withoutAsking: Boolean = false,
    val ownBranch: Boolean = true,
    val askJudge: Boolean = false,
    /** The most one run may spend on a cloud model, in the smallest unit of the person's currency. */
    val spendLimitMinor: Long? = null,
    /** Said in words that a run may go without a limit. With neither this nor a limit, a cloud run can't start. */
    val noSpendLimit: Boolean = false,
) {
    val spendingSettled: Boolean get() = noSpendLimit || spendLimitMinor != null
}

class AgentChoiceStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("agent_choices", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        AgentChoices(
            prefs.getBoolean("works", true), prefs.getBoolean("without_asking", false), prefs.getBoolean("own_branch", true), prefs.getBoolean("judge", false),
            prefs.getLong("spend", -1).takeIf { it >= 0 }, prefs.getBoolean("no_limit", false),
        ),
    )
    val state: StateFlow<AgentChoices> = _state.asStateFlow()

    fun set(c: AgentChoices) {
        _state.value = c
        prefs.edit().putBoolean("works", c.works).putBoolean("without_asking", c.withoutAsking).putBoolean("own_branch", c.ownBranch)
            .putBoolean("judge", c.askJudge).putLong("spend", c.spendLimitMinor ?: -1).putBoolean("no_limit", c.noSpendLimit).apply()
    }
}
