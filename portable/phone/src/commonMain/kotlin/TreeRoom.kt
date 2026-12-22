// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.iphone

import dev.fonebrew.domain.Role
import dev.fonebrew.domain.tree.Conversations
import dev.fonebrew.domain.tree.TreeOutline
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

/** One message in the chat's tree. [forks] is how many forks stand above it, which is how far it is set in. */
class UiTreeRow(val id: String, val who: String, val text: String, val forks: Int, val here: Boolean, val branches: Int, val last: Boolean)
class UiWay(val id: String, val preview: String, val detail: String, val active: Boolean)
class UiFamily(val id: String, val title: String, val detail: String, val depth: Int)
class TreeState(val rows: List<UiTreeRow>, val family: List<UiFamily>, val note: String?, val canBackUp: Boolean, val busy: Boolean, val compare: List<UiWay>)

class TreeRoom internal constructor(private val f: Fonebrew) {
    private val vm = f.chatModel; private val c = f.container
    private val note = MutableStateFlow<String?>(null)
    private class Said(val note: String?, val compare: List<UiWay>)
    private val extra = combine(note, vm.compareSheet, vm.branchNotes) { n, cmp, notes ->
        Said(n, cmp?.alternatives.orEmpty().map { a -> UiWay(a.leafId, notes[a.leafId]?.text ?: a.preview, listOf(count(a.turnCount, "message"), ago(a.lastUpdatedAt)).joinToString("  ·  "), a.isActive) })
    }
    val state: Feed<TreeState> = combine(vm.treeOutline, vm.threadChains, vm.uiState, c.gitHostStore.hosts, extra) { rows, chains, s, hosts, e ->
        TreeState(rows.map(::row), chains.firstOrNull { ch -> ch.links.any { it.rootId == s.steps.firstOrNull()?.node?.id } }?.links.orEmpty().map { UiFamily(it.rootId, it.title, listOfNotNull(ago(it.lastUpdatedAt), it.lineage?.let { l -> if (l.lineageKind == dev.fonebrew.domain.tree.TreeFork.LineageKind.SPAWN) "started from a message" else "forked" }).joinToString(", "), if (it.lineage == null) 0 else 1) }, e.note, hosts.isNotEmpty(), s.isGenerating, e.compare)
    }.feed(f.scope, TreeState(emptyList(), emptyList(), null, false, false, emptyList()))

    private fun row(r: TreeOutline.Row) = UiTreeRow(
        r.node.id, when (r.node.role) { Role.USER -> "You"; Role.ASSISTANT -> r.node.metadata["agent"] ?: r.node.modelId?.let { c.modelRegistry.byId(it)?.displayName ?: it.substringAfter(':') }?.removePrefix("☁")?.trim() ?: "Reply"; Role.SYSTEM -> "Set up" },
        r.node.content.trim().replace('\n', ' ').take(140).ifEmpty { if (r.node.metadata.containsKey(Conversations.IMAGE_KEY)) "A picture" else "…" }, r.forks, r.onActivePath, r.childCount, r.isLeaf,
    )
    fun open(id: String) = vm.branchFrom(id)
    fun openChat(rootId: String) = vm.openConversation(rootId)
    fun compare(id: String) = vm.openCompare(id)
    fun endCompare() = vm.closeCompare()
    fun sumUp(leafId: String) { vm.compareSheet.value?.alternatives?.firstOrNull { it.leafId == leafId }?.let(vm::sumUpBranch) }

    fun backUp() {
        val host = c.gitHostStore.hosts.value.firstOrNull() ?: return
        f.go {
            note.value = if (!c.gitHostStore.canSignIn(host)) "Your sign-in for ${host.repo} is missing. Add it again in Settings, Git."
            else c.gitBackup.backUp(host, c.gitHostStore.token(host.id).orEmpty()) { note.value = "Backing up, $it messages so far" }
                .fold({ dev.fonebrew.domain.sync.GitSyncWords.sent(it, 0) }, { dev.fonebrew.domain.sync.GitSyncWords.stopped(it) })
        }
    }
    /** The chat as plain text, for another assistant or a person. */
    fun handOff(): String = buildString {
        val active = vm.treeOutline.value.filter { it.onActivePath }
        append("# ").append(f.chat.state.now.title).append("\n\n")
        active.forEach { r -> append("## ").append(if (r.node.role == Role.USER) "You" else row(r).who).append("\n\n").append(r.node.content.trim()).append("\n\n") }
    }
}
