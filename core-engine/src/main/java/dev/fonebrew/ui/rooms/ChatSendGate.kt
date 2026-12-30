// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.rooms

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.kept
import dev.fonebrew.di.AppContainer
import dev.fonebrew.domain.backup.ChatReaders
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.ui.develop.AskSheet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Stands before every way of sending all chats to a Git host: it looks at who can read the repository and, the
 * first time or when more people can read it than before, asks. [GitBackup][dev.fonebrew.data.GitBackup] looks
 * once more and sends nothing without that yes, so a button that forgets this one still can't send.
 */
internal class ChatSendGate(private val container: AppContainer, private val scope: CoroutineScope) {
    private class Open(val ask: ChatReaders.Answer.Ask, val yes: () -> Unit)
    private var open by mutableStateOf<Open?>(null)

    /** Goes on with [then] once chats may go to [host]. [say] tells how it stands, and null clears that. */
    fun before(host: GitHost, say: (String?) -> Unit, then: () -> Unit) {
        say("Looking at who can read it")
        scope.launch {
            kept {
                val now = container.chatReaders.who(host, container.gitHostStore.token(host.id).orEmpty())
                now to container.chatReaders.byHand(host, now)
            }.fold(
                { (now, answer) ->
                    say(null)
                    if (answer is ChatReaders.Answer.Ask) open = Open(answer) { container.gitHostStore.agreeReaders(host, now); then() } else then()
                },
                { say("Nothing was sent. Fonebrew couldn't look at who can read it: ${it.message?.trimEnd('.') ?: "it couldn't be reached"}.") },
            )
        }
    }

    @Composable
    fun Sheet() {
        val o = open ?: return
        AskSheet(o.ask.question, o.ask.detail, o.ask.yes, { open = null; o.yes() }, { open = null }, safeFirst = o.ask.safeFirst)
    }
}

@Composable
internal fun rememberChatSendGate(): ChatSendGate {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val scope = rememberCoroutineScope()
    return remember { ChatSendGate(container, scope) }
}
