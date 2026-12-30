package dev.fonebrew.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import dev.fonebrew.core_engine.R

/**
 * A minimal foreground service whose only job is to keep the process alive while
 * an on-device model is loading or generating, so work continues when the app is
 * minimized and the OS is less likely to reclaim the (large, model-holding)
 * process. It does not run the work itself — that stays in the ViewModel — it just
 * elevates process priority for the duration.
 */
class GenerationService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        val notification: Notification =
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Fonebrew")
                .setContentText("Working. You can leave the app")
                // Status-bar icons are rendered as a white alpha mask by the platform —
                // ic_stat_fonebrew is a real alpha-mask asset (see its derivation note),
                // not a placeholder or a colour bitmap. Actual status-bar rendering is
                // owner-verified on device only.
                .setSmallIcon(R.drawable.ic_stat_fonebrew)
                .setOngoing(true)
                .build()
        // API 34+ requires the type to be passed; minSdk 31 always has the 3-arg form.
        // If promotion is refused (OEM policy, background-start races), stop the
        // service instead of crashing — generation runs in the ViewModel either way,
        // this service only elevates process priority.
        // Try the typed promotion; if an OEM/policy rejects the type, fall back to the untyped
        // call (still satisfies the start-foreground contract so the system's "did not start in
        // time" watchdog can't crash us). Only give up if BOTH fail.
        val promoted = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        }.recoverCatching {
            startForeground(NOTIF_ID, notification)
        }.isSuccess
        if (!promoted) {
            android.util.Log.w("Fonebrew", "foreground promotion refused; running without priority boost")
            stopSelf()
        }
        // The work was over before Android got here: a quick loop, an answer that failed at once.
        val over = synchronized(holders) { waiting = (waiting - 1).coerceAtLeast(0); holders.isEmpty() && waiting == 0 }
        if (over) stopSelf()
        return START_NOT_STICKY
    }

    /**
     * Android's daily hours for this kind of work are used up. It closes the whole app when this isn't
     * answered by stopping, within seconds. The work itself pauses at its next step ([dev.fonebrew.data.BackgroundTime]).
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        (application as? dev.fonebrew.FonebrewApp)?.containerOrNull?.backgroundTime?.ranOut()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Swiped away in Recents while an answer was being written: an incognito chat ends with the task. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        (application as? dev.fonebrew.FonebrewApp)?.containerOrNull?.incognito?.close()
        super.onTaskRemoved(rootIntent)
    }

    private fun ensureChannel() {
        val mgr = getSystemService(NotificationManager::class.java)
        if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Working in the background", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    companion object {
        private const val CHANNEL_ID = "fonebrew.generation"
        private const val NOTIF_ID = 1001

        // Chat, a loop and the agent can overlap; the service stays until the last of them lets go.
        private val holders = mutableSetOf<String>()

        // Starts Android has been asked for and hasn't delivered. Stopping the service before it has said
        // it is working makes Android close the whole app, so until then the service stops itself.
        private var waiting = 0

        fun start(context: Context, who: String = "chat") {
            synchronized(holders) { holders += who; waiting++ }
            ask(context)
        }

        /** The app is open again after Android stopped this: whoever still works gets it back. */
        fun again(context: Context) {
            synchronized(holders) { if (holders.isEmpty()) return; waiting++ }
            ask(context)
        }

        private fun ask(context: Context) {
            val intent = Intent(context, GenerationService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (t: Throwable) {
                // Background-start restriction: proceed without the priority boost.
                synchronized(holders) { waiting = (waiting - 1).coerceAtLeast(0) }
                android.util.Log.w("Fonebrew", "could not start generation FGS: $t")
            }
        }

        fun stop(context: Context, who: String = "chat") {
            synchronized(holders) { holders -= who; if (holders.isNotEmpty() || waiting > 0) return }
            context.stopService(Intent(context, GenerationService::class.java))
        }
    }
}
