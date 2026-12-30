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
import dev.fonebrew.FonebrewApp
import dev.fonebrew.core_engine.R
import dev.fonebrew.domain.service.ForegroundHold
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service that holds process priority while [dev.fonebrew.data.DownloadCenter]
 * has model downloads in flight, and mirrors their progress into its notification
 * so multi-GB fetches stay glanceable with the app minimized. The work itself
 * lives in the center (the [GenerationService] division of labour).
 */
class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        val shown = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notification("Getting a model", 0, 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, notification("Getting a model", 0, 0))
            }
            true
        } catch (t: Throwable) {
            // DownloadCenter keeps downloading in its own scope; never crash for
            // a notification/priority formality.
            android.util.Log.w("Fonebrew", "foreground promotion refused: $t")
            false
        }
        // Also when the download was over before Android got here, such as one the server refused at once.
        if (hold.shown() || !shown) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val center = (application as FonebrewApp).container.downloadCenter
        watcher?.cancel()
        watcher = scope.launch {
            center.active.collect { active ->
                val running = active.values.filter { it.running }
                if (running.isNotEmpty()) {
                    val first = running.first()
                    val pct = (first.progress.fraction * 100).toInt()
                    val title = when {
                        running.size > 1 -> "Getting ${running.size} models"
                        first.request.picked != null -> "Copying ${first.request.fileName}"
                        else -> "Downloading ${first.request.fileName}"
                    }
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIF_ID, notification(title, pct, 100))
                }
            }
        }
        return START_NOT_STICKY
    }

    /** As in [GenerationService.onTimeout]. What has come in so far is kept, and the rest follows when the app is opened. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        (application as? FonebrewApp)?.containerOrNull?.let { it.downloadCenter.holdAll(); it.backgroundTime.ranOut() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(title: String, progress: Int, max: Int): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            // Status-bar icons are rendered as a white alpha mask by the platform —
            // ic_stat_fonebrew is a real alpha-mask asset (see its derivation note),
            // not a placeholder or a colour bitmap. Actual status-bar rendering is
            // owner-verified on device only.
            .setSmallIcon(R.drawable.ic_stat_fonebrew)
            .setOngoing(true)
            .apply { if (max > 0) setProgress(max, progress, false) }
            .build()

    private fun ensureChannel() {
        val mgr = getSystemService(NotificationManager::class.java)
        if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Model downloads", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    companion object {
        private const val CHANNEL_ID = "fonebrew.downloads"
        private const val NOTIF_ID = 1002

        private val hold = ForegroundHold()

        fun start(context: Context) = hold.start("downloads") {
            // A background start can be refused: the download itself goes on in DownloadCenter's scope and
            // only the notification is lost.
            runCatching { context.startForegroundService(Intent(context, DownloadService::class.java)) != null }
                .onFailure { android.util.Log.w("Fonebrew", "could not start download FGS: $it") }.getOrDefault(false)
        }

        fun stop(context: Context) = hold.stop("downloads") { context.stopService(Intent(context, DownloadService::class.java)) }
    }
}
