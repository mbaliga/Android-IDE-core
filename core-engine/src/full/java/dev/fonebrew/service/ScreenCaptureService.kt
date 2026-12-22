package dev.fonebrew.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import dev.fonebrew.FonebrewApp
import dev.fonebrew.core_engine.R
import dev.fonebrew.data.Intake
import dev.fonebrew.flavor.PictureText
import dev.fonebrew.ui.MainActivity
import kotlin.concurrent.thread

/**
 * Captures one screen frame via MediaProjection and reads its words on the phone
 * ([PictureText], no network), then routes the recognized text into Fonebrew (handoff §7, tier 2 — for
 * when the Assist API's text is thin). Costs the system consent prompt and yields
 * a screenshot's text, not the source file.
 */
class ScreenCaptureService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var captured = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        startForeground(
            NOTIF_ID,
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Fonebrew")
                .setContentText("Reading the screen…")
                // Status-bar icons are rendered as a white alpha mask by the platform —
                // ic_stat_fonebrew is a real alpha-mask asset (see its derivation note),
                // not a placeholder or a colour bitmap. Actual status-bar rendering is
                // owner-verified on device only.
                .setSmallIcon(R.drawable.ic_stat_fonebrew)
                .setOngoing(true)
                .build(),
        )
        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        val data = intent?.let { IntentCompat.getProjectionData(it) }
        if (code == 0 || data == null) {
            stopSelf(); return START_NOT_STICKY
        }
        // Let the app behind the (now-finished) consent activity return to front.
        handler.postDelayed({ capture(code, data) }, 700)
        return START_NOT_STICKY
    }

    private fun capture(code: Int, data: Intent) {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = runCatching { mpm.getMediaProjection(code, data) }.getOrNull() ?: run { stopSelf(); return }
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {}, handler)

        val metrics = resources.displayMetrics
        val w = metrics.widthPixels
        val h = metrics.heightPixels
        val ir = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = ir
        mp.createVirtualDisplay(
            "fonebrew-capture", w, h, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.surface, null, handler,
        )
        ir.setOnImageAvailableListener({ r ->
            if (captured) return@setOnImageAvailableListener
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            captured = true
            val bmp = runCatching { toBitmap(image, w, h) }.getOrNull()
            image.close()
            if (bmp == null) { finishUp(""); return@setOnImageAvailableListener }
            ocr(bmp)
        }, handler)
    }

    private fun toBitmap(image: android.media.Image, w: Int, h: Int): Bitmap {
        val plane = image.planes[0]
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * w
        val full = Bitmap.createBitmap(w + rowPadding / pixelStride, h, Bitmap.Config.ARGB_8888)
        full.copyPixelsFromBuffer(plane.buffer)
        return if (full.width != w) Bitmap.createBitmap(full, 0, 0, w, h) else full
    }

    private fun ocr(bmp: Bitmap) {
        // One frame is all this needs, so the screen stops being shared before the reading starts.
        cleanup()
        thread(name = "read-screen") {
            val words = runCatching { PictureText.reader?.invoke(bmp) }.getOrNull()
            handler.post { finishUp(words.orEmpty(), readable = PictureText.reader != null) }
        }
    }

    private fun finishUp(text: String, readable: Boolean = true) {
        if (text.isNotBlank()) {
            (applicationContext as FonebrewApp).container.sharedIntake.offer(Intake(text = text, source = "screen"))
        } else {
            val why = if (readable) "No words found on that screen." else "This phone can't read the words in a picture."
            Toast.makeText(applicationContext, why, Toast.LENGTH_LONG).show()
        }
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
        cleanup()
        stopSelf()
    }

    private fun cleanup() {
        runCatching { reader?.close() }
        runCatching { projection?.stop() }
        reader = null
        projection = null
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun ensureChannel() {
        val mgr = getSystemService(NotificationManager::class.java)
        if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Screen reading", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    private object IntentCompat {
        fun getProjectionData(intent: Intent): Intent? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_DATA)
            }
    }

    companion object {
        private const val CHANNEL_ID = "fonebrew.capture"
        private const val NOTIF_ID = 1003
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"

        fun start(context: Context, resultCode: Int, data: Intent) {
            val i = Intent(context, ScreenCaptureService::class.java)
                .putExtra(EXTRA_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(i)
            else context.startService(i)
        }
    }
}
