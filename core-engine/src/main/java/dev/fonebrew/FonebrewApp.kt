package dev.fonebrew

import android.app.Application
import com.asystemofcells.crashrecovery.CrashRecovery
import dev.fonebrew.di.AppContainer

/** Holds the single [AppContainer] for the process. Open so a consumer's own thin :app can
 *  subclass it (e.g. Studio's `StudioApp : FonebrewApp()`, which installs its paid-tier seams from
 *  its own onCreate() override) — the de-fork's whole point is that :core-engine is a real
 *  dependency other apps build on, not just this repo's own :app. */
open class FonebrewApp : Application() {
    lateinit var container: AppContainer
        private set

    /** The container, or null if it failed to build — for callers outside the UI (home-screen
     *  widgets) that must draw an honest error state instead of throwing. */
    val containerOrNull: AppContainer?
        get() = if (::container.isInitialized) container else null

    /** Before anything has opened a file: what a reset set aside may be coming back now. */
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        runCatching { dev.fonebrew.domain.backup.SetAside(base.dataDir).atStart() }
    }

    override fun onCreate() {
        // Install crash capture FIRST, so even a failure in container construction below (or a
        // later first-frame/Compose crash) lands a readable trace for the recovery screen.
        CrashRecovery.install(this, appLabel = "Fonebrew")
        FullPhone.install(this)
        // Fonebrew holds user work (the message tree, repos): Reset sets data aside and offers restore
        // rather than wiping it. crash-recovery's default stays the plain wipe for other hosts.
        CrashRecovery.setResetMode(CrashRecovery.ResetMode.SET_ASIDE)
        super.onCreate()
        // Don't let an init failure brick the process silently — record it and let MainActivity recover.
        try {
            container = AppContainer(this)
            container.let { dev.fonebrew.service.WorkNoticePoster(this, it.sessionStore.finishedNotices, it.backgroundJobs, it.agentReview, it.generationStatus, it.copiesByItself.kept, it.gitCopiesByItself.kept,
                it.backgroundTime.usedUp, { it.downloadCenter.holding },
            ) { if (it.backgroundTime.startsAfresh()) { dev.fonebrew.service.GenerationService.again(this); it.downloadCenter.release() } }.start(it.workScope) }
            container.copiesByItself.schedule()
            container.gitCopiesByItself.schedule()
            // A video a provider was making when the app closed. With none waiting, this reaches nobody.
            container.videoJobs.carryOn()
            container.bringDownloadsBack()
            container.bringRunsBack()
            container.startOrganiser(this)
            container.moneySettings.putLimitsRight()
            container.loopsByThemselves.resume()
        } catch (e: Throwable) {
            CrashRecovery.captureInitError(this, appLabel = "Fonebrew", e)
        }
        // Home-screen widgets (docs/widgets.md): if any are placed, redraw them from this fresh
        // process's real state and start pushing updates. Background thread; never throws here.
        dev.fonebrew.widget.FonebrewWidgets.onProcessStart(this)
    }
}
