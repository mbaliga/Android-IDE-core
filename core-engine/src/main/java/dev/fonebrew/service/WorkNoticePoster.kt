package dev.fonebrew.service

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import dev.fonebrew.core_engine.R
import dev.fonebrew.data.AgentReviewHolder
import dev.fonebrew.data.BackgroundJobs
import dev.fonebrew.data.GenerationStatus
import dev.fonebrew.data.notice.WorkNotice
import dev.fonebrew.data.notice.WorkNotices
import dev.fonebrew.domain.backup.CopiesKept
import dev.fonebrew.widget.WidgetDestination
import dev.fonebrew.widget.WidgetRender
import dev.fonebrew.widget.WidgetRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Tells the owner when a loop, the agent or a reply finishes while Fonebrew is off screen. On screen it
 * says nothing: the room already shows it. Everything here is local; Android draws the notification.
 */
class WorkNoticePoster(
    private val app: Application,
    private val wanted: StateFlow<Boolean>,
    private val jobs: BackgroundJobs,
    private val review: AgentReviewHolder,
    private val chat: GenerationStatus,
    private val copies: StateFlow<CopiesKept>,
    /** Chats sent to a Git host by themselves. */
    private val chatCopies: StateFlow<CopiesKept>,
    private val usedUp: StateFlow<Boolean>,
    /** Whether a download was stopped with it. */
    private val downloadHeld: () -> Boolean,
    private val onShown: () -> Unit,
) {
    private var onScreen = 0

    fun start(scope: CoroutineScope) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) { onScreen++ }
            override fun onActivityStopped(activity: Activity) { onScreen = (onScreen - 1).coerceAtLeast(0) }
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = onShown()
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        scope.launch {
            var before = jobs.jobs.value
            jobs.jobs.collect { now ->
                WorkNotices.ended(before, now).forEach { post(it.id.hashCode(), WorkNotices.of(it, review.pending.value?.changeCount)) }
                WorkNotices.asking(before, now).forEach { post(it.id.hashCode(), WorkNotices.question(it)) }
                before = now
            }
        }
        scope.launch {
            var before = chat.state.value.phase
            chat.state.collect { now ->
                if (before == GenerationStatus.Phase.GENERATING && now.phase == GenerationStatus.Phase.IDLE) post(ANSWER_ID, WorkNotices.ANSWER)
                before = now.phase
            }
        }
        scope.launch {
            usedUp.collect { up ->
                if (up) WorkNotices.paused(jobs.jobs.value, chat.state.value.phase == GenerationStatus.Phase.GENERATING, downloadHeld())?.let { post(PAUSED_ID, it) }
                else app.getSystemService(NotificationManager::class.java)?.cancel(PAUSED_ID)
            }
        }
        scope.launch {
            var before = copies.value.failure
            copies.collect { now ->
                WorkNotices.copyFailed(before, now.failure)?.let { post(COPY_ID, it) }
                before = now.failure
            }
        }
        scope.launch {
            var before = chatCopies.value.failure
            chatCopies.collect { now ->
                WorkNotices.chatsHeld(before, now.failure)?.let { post(CHATS_ID, it) }
                before = now.failure
            }
        }
    }

    private fun post(id: Int, notice: WorkNotice) {
        if (onScreen > 0 || !wanted.value || !allowed(app)) return
        val manager = app.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Finished work", NotificationManager.IMPORTANCE_DEFAULT))
        val route = WidgetRoute(
            when (notice.opens) {
                WorkNotice.Opens.CHAT -> WidgetDestination.CHAT
                WorkNotice.Opens.AGENT -> WidgetDestination.AGENT_REVIEW
                WorkNotice.Opens.LOOPS -> WidgetDestination.LOOPS
                WorkNotice.Opens.SETTINGS -> WidgetDestination.SETTINGS
                WorkNotice.Opens.PROJECTS -> WidgetDestination.PROJECTS
            },
        )
        fun base() = Notification.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_stat_fonebrew)
        val shown = base()
            .setContentTitle(notice.title).setContentText(notice.text)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(base().setContentTitle("Fonebrew").setContentText(notice.quiet).build())
            // Widget ids are small and positive, so 0 is free, and each destination has its own slot.
            .setContentIntent(WidgetRender.openIntent(app, 0, notice.opens.ordinal, route))
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(id, shown) }
    }

    companion object {
        private const val CHANNEL = "fonebrew.finished"
        private const val ANSWER_ID = 1005
        private const val COPY_ID = 1006
        private const val PAUSED_ID = 1007
        private const val CHATS_ID = 1008

        /** Android 13 and up asks the owner first; before that there is nothing to ask. */
        fun allowed(context: android.content.Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
}
