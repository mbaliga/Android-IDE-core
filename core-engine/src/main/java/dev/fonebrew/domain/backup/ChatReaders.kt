// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.backup

/** Who can read a repository, from the fewest people to the most. Not knowing counts as nearly everyone. */
enum class Readers { CHOSEN, SIGNED_IN, UNKNOWN, EVERYONE }

/**
 * Whether every chat may be sent to a repository. A repository that anyone can read shows the chats to the whole
 * world, and Git keeps them there even after they are taken out again, so a person says yes for a named repository
 * and for who could read it at that moment. When more people can read it later, that yes no longer covers it.
 */
object ChatReaders {
    sealed interface Answer {
        data object Go : Answer
        /** [yes] is the button that sends; [safeFirst] puts the way back before it. */
        data class Ask(val question: String, val detail: String, val yes: String, val safeFirst: Boolean) : Answer
        /** Nobody is there to ask. [why] is a sentence for the notice and for Settings. */
        data class Hold(val why: String) : Answer
    }

    /** A person is there. [agreed] is what they said yes to before for this repository, or null. */
    fun byHand(repository: String, now: Readers, agreed: Readers?): Answer = when {
        agreed != null && now <= agreed -> Answer.Go
        now == Readers.EVERYONE -> Answer.Ask(
            "Anyone can read $repository",
            "It is a public repository, so everyone could read your chats, on the web and without signing in. " +
                (if (agreed != null) "It wasn't public when you said yes before. " else "") +
                "Taking them out later doesn't undo that. You can make the repository private at your Git host first.",
            "Send my chats to a public place", safeFirst = true,
        )
        now == Readers.UNKNOWN -> Answer.Ask(
            "Is $repository private?",
            "Fonebrew couldn't find out who can read it. If it is public, everyone could read your chats. Look at your Git host first if you aren't sure.",
            "Send my chats there", safeFirst = true,
        )
        now == Readers.SIGNED_IN -> Answer.Ask(
            "Send your chats to $repository?",
            "It isn't open to everyone, but other people with an account on that server may be able to read it.",
            "Send my chats there", safeFirst = true,
        )
        else -> Answer.Ask(
            "Send your chats to $repository?",
            "It is private. Everyone you give access to it can read your chats, and your Git host stores them.",
            "Send them", safeFirst = false,
        )
    }

    /**
     * It runs by itself. One that was turned on before Fonebrew asked about this has no [agreed]; a private repository
     * is what that person meant, and for anything else they are asked now.
     */
    fun byItself(repository: String, now: Readers, agreed: Readers?): Answer = when {
        now <= (agreed ?: Readers.CHOSEN) -> Answer.Go
        now == Readers.EVERYONE -> Answer.Hold("$HELD Anyone can read $repository now, so everyone could have read them. Open the repository in Settings, Dev to decide.")
        now == Readers.UNKNOWN -> Answer.Hold("$HELD Fonebrew couldn't find out whether $repository is private. Open it in Settings, Dev to decide.")
        else -> Answer.Hold("$HELD People with an account on that server may be able to read $repository now. Open it in Settings, Dev to decide.")
    }

    private const val HELD = "Your chats weren't sent."

    /** Whether a failure is one that waits for the person, and not just for the next try. */
    fun waitsForPerson(failure: String?): Boolean = failure != null && failure.startsWith(HELD)
}
