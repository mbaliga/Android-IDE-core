package dev.fonebrew.data

import android.content.Context
import dev.fonebrew.domain.cost.ChatLimit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The most each chat may take from the cloud, by the chat's first message, and what a chat without its own gets. */
class ChatLimitStore(context: Context) {
    data class Limits(val forEach: ChatLimit? = null, val byChat: Map<String, ChatLimit> = emptyMap()) {
        /** A chat's own limit wins, a cleared one included. */
        fun of(rootId: String?): ChatLimit? = (rootId?.let { byChat[it] } ?: forEach)?.takeIf { it.isSet }
    }

    private val prefs = context.applicationContext.getSharedPreferences("fonebrew.chatlimits", Context.MODE_PRIVATE)
    private val _limits = MutableStateFlow(
        Limits(
            ChatLimit.decode(prefs.getString(EACH, null)),
            prefs.all.mapNotNull { (k, v) -> if (k == EACH) null else ChatLimit.decode(v as? String)?.let { k to it } }.toMap(),
        ),
    )
    val limits: StateFlow<Limits> = _limits.asStateFlow()

    /** With no [rootId] there is no chat yet, so the limit is kept as what every chat gets. */
    fun set(rootId: String?, limit: ChatLimit, everyChat: Boolean) {
        var next = _limits.value
        val e = prefs.edit()
        if (everyChat || rootId == null) { next = next.copy(forEach = limit.takeIf { it.isSet }); e.putString(EACH, limit.encode()) }
        if (rootId != null) { next = next.copy(byChat = next.byChat + (rootId to limit)); e.putString(rootId, limit.encode()) }
        e.apply()
        _limits.value = next
    }

    /** Every limit in money, changed by [to]; null takes it off. Limits in tokens stay. */
    fun changeMoney(to: (Long) -> Long?) {
        fun ChatLimit.new() = costMinor?.let { copy(costMinor = to(it)) } ?: this
        val old = _limits.value
        val next = Limits(old.forEach?.new()?.takeIf { it.isSet }, old.byChat.mapValues { it.value.new() })
        if (next == old) return
        val e = prefs.edit()
        if (next.forEach != old.forEach) e.putString(EACH, (next.forEach ?: ChatLimit()).encode())
        next.byChat.forEach { (id, l) -> if (l != old.byChat[id]) e.putString(id, l.encode()) }
        e.apply()
        _limits.value = next
    }

    private companion object { const val EACH = "each" }
}
