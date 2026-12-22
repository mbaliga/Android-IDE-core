// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ubuntu

import androidx.lifecycle.viewmodel.CreationExtras
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.format.LocaleFormat
import dev.fonebrew.domain.tree.MessageTree
import dev.fonebrew.ui.ChatViewModel
import dev.fonebrew.ui.search.SearchViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Every topic and every op, one file for each group of rooms. Made on the main thread. */
class Rooms(val app: FonebrewApp) {
    val container = app.container
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val chat = ChatViewModel.Factory.make(CreationExtras(app)) as ChatViewModel
    val search by lazy { SearchViewModel.Factory.make(CreationExtras(app)) as SearchViewModel }

    /** The message tree as last read, for the lists that look things up in it. */
    val tree: StateFlow<MessageTree?> = container.repository.observeTree().map<MessageTree, MessageTree?> { it }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    fun into(wire: Wire) {
        chatRoom(wire)
        shelves(wire)
        settings(wire)
        develop(wire)
        loops(wire)
    }

    /** The chat that is open, by its first message; null before anything was said. */
    fun openRoot(): String? = container.sessionStore.activeLeafId.value?.let { leaf -> tree.value?.pathToRoot(leaf)?.firstOrNull()?.id }
}

/** A state that is worked out again whenever one of [of] changes; a slow reader gets only the newest. */
fun whenAny(vararg of: Flow<*>, make: suspend () -> JSONObject?): Flow<JSONObject> =
    combine(of.toList()) { }.conflate().map { make() ?: JSONObject() }.flowOn(Dispatchers.Default)

fun gb(bytes: Long): String = if (bytes >= 100_000_000) "%.1f GB".format(Locale.ROOT, bytes / 1e9) else "%d MB".format(Locale.ROOT, bytes / 1_000_000)
fun number(n: Long): String = "%,d".format(Locale.ROOT, n)
fun some(n: Int, one: String, many: String = one + "s"): String = "${number(n.toLong())} ${if (n == 1) one else many}"
/** A cloud model's label carries its id after its name; the name is enough here. */
fun modelName(label: String): String = label.removePrefix("☁").trim().let { if (label.startsWith("☁")) it.substringBefore(" · ") else it }

/** "Just now", "3 hours ago", then the day. */
fun ago(at: Long): String = when {
    System.currentTimeMillis() - at < 60_000 -> "Just now"
    dayOf(at) == LocalDate.now().minusDays(1) -> "Yesterday"
    dayOf(at) == LocalDate.now() -> LocaleFormat.relativeOrAbsolute(at, System.currentTimeMillis(), ZoneId.systemDefault(), Locale.getDefault())
    else -> dayOf(at).let { d -> d.format(DateTimeFormatter.ofPattern(if (d.year == LocalDate.now().year) "d MMM" else "d MMM yyyy", Locale.ENGLISH)) }
}
fun dayOf(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
