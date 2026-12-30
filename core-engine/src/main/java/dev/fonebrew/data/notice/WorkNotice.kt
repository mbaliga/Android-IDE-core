package dev.fonebrew.data.notice

import dev.fonebrew.data.BackgroundJobs
import dev.fonebrew.domain.backup.ChatReaders

/**
 * What to say when something finishes while Fonebrew isn't on screen. [quiet] is what a locked phone
 * shows: the name of a loop or a document is the owner's business, so it stays off the lock screen.
 */
data class WorkNotice(val title: String, val text: String, val quiet: String, val opens: Opens) {
    enum class Opens { CHAT, AGENT, LOOPS, SETTINGS, PROJECTS }
}

object WorkNotices {
    /** The jobs that were still running in [before] and are done in [after]. */
    fun ended(before: List<BackgroundJobs.Job>, after: List<BackgroundJobs.Job>): List<BackgroundJobs.Job> {
        val running = before.filter { it.finishedAt == null }.mapTo(HashSet()) { it.id }
        return after.filter { it.finishedAt != null && it.id in running }
    }

    /** [changes] is how many changes an agent's proposal holds, or null when it made none to look at. */
    fun of(job: BackgroundJobs.Job, changes: Int? = null): WorkNotice = when (job.kind) {
        "agent" -> when {
            job.failed -> WorkNotice("The agent stopped", "It ended before it had something to propose.", "Work has stopped", WorkNotice.Opens.AGENT)
            changes == null || changes == 0 -> WorkNotice("The agent has finished", "It found nothing to change.", "Work has finished", WorkNotice.Opens.AGENT)
            else -> WorkNotice("Your review is needed", if (changes == 1) "One change is ready. Nothing is written until you say so." else "$changes changes are ready. Nothing is written until you say so.", "Something needs you", WorkNotice.Opens.AGENT)
        }
        "agent-project" ->
            if (job.failed) WorkNotice("The agent stopped", "It ended before the work was done. What it changed is there to look at.", "Work has stopped", WorkNotice.Opens.PROJECTS)
            else WorkNotice("The agent has finished", "Its changes are ready to look at.", "Work has finished", WorkNotice.Opens.PROJECTS)
        "agent-suggest" ->
            if (job.failed) WorkNotice("The agent stopped", "It ended before it had something to suggest. Nothing was changed.", "Work has stopped", WorkNotice.Opens.PROJECTS)
            else WorkNotice("The agent has finished", "What it suggests is there to look at. Nothing is written until you say so.", "Work has finished", WorkNotice.Opens.PROJECTS)
        "video" ->
            if (job.failed) WorkNotice("Your video wasn't made", "The chat says why.", "Work has stopped", WorkNotice.Opens.CHAT)
            else WorkNotice("Your video is ready", "It is in the chat you asked in.", "Work has finished", WorkNotice.Opens.CHAT)
        else ->
            if (job.failed) WorkNotice(job.label, "It stopped before the end.", "Work has stopped", WorkNotice.Opens.LOOPS)
            else WorkNotice(job.label, "Finished.", "Work has finished", WorkNotice.Opens.LOOPS)
    }

    /** The jobs that have come to a stop on a question since [before]. */
    fun asking(before: List<BackgroundJobs.Job>, after: List<BackgroundJobs.Job>): List<BackgroundJobs.Job> {
        val was = before.filter { it.waiting }.mapTo(HashSet()) { it.id }
        return after.filter { it.waiting && it.id !in was }
    }

    /** A job that can't go on without the person. */
    fun question(job: BackgroundJobs.Job): WorkNotice =
        if (job.kind == "loop") WorkNotice(job.label, "It waits for your yes or no.", "Something needs you", WorkNotice.Opens.LOOPS)
        else WorkNotice("The agent is asking you", "It waits for your yes or no.", "Something needs you", WorkNotice.Opens.PROJECTS)

    /** Android's time for work out of sight is up. Null when nothing was going on that needs the person back. */
    fun paused(jobs: List<BackgroundJobs.Job>, answering: Boolean, downloading: Boolean): WorkNotice? {
        val going = jobs.filter { it.finishedAt == null && !it.waiting }
        val opens = when {
            going.any { it.kind == "agent-project" || it.kind == "agent-suggest" } -> WorkNotice.Opens.PROJECTS
            going.any { it.kind == "loop" } -> WorkNotice.Opens.LOOPS
            going.any { it.kind == "agent" } -> WorkNotice.Opens.AGENT
            going.isNotEmpty() || answering || downloading -> WorkNotice.Opens.CHAT
            else -> return null
        }
        return WorkNotice(
            "Open Fonebrew to go on",
            "Android lets an app work out of sight for about six hours a day, and those are used up. " +
                (if (going.isEmpty() && !answering) "The download" else "The work") + " goes on from where it is when you open the app.",
            "Work has paused", opens,
        )
    }

    /** Only when it starts going wrong: a copy that keeps failing says so once, not every few hours. */
    fun copyFailed(before: String?, after: String?): WorkNotice? =
        if (before != null || after == null) null
        else WorkNotice("Your copy wasn't saved", after.replaceFirstChar { it.uppercase() }, "Something needs you", WorkNotice.Opens.SETTINGS)

    /** Chats that go to a Git host by themselves were held back until the person decides. Once, and not at every try. */
    fun chatsHeld(before: String?, after: String?): WorkNotice? =
        if (!ChatReaders.waitsForPerson(after) || ChatReaders.waitsForPerson(before)) null
        else WorkNotice("Your chats weren't sent", after!!.substringAfter(". "), "Something needs you", WorkNotice.Opens.SETTINGS)

    val ANSWER = WorkNotice("Back to your chat", "The model has finished.", "Work has finished", WorkNotice.Opens.CHAT)
}
