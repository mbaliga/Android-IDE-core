package dev.fonebrew.flavor

import android.content.Context
import dev.fonebrew.service.OverlayService

/**
 * What this distribution flavor ships of the §7 invocation layer and the Play
 * compliance surface. FULL: every tier, no output-flagging requirement.
 */
object InvocationFeatures {
    const val BUBBLE_AVAILABLE: Boolean = true
    /** Whether a build fetched from a Git host can be installed from inside the app. */
    const val INSTALLS_BUILDS: Boolean = true
    const val SCREEN_CAPTURE_AVAILABLE: Boolean = true

    /** FULL: the phone-USB flasher is available (src/full/AndroidManifest.xml declares usb.host). */
    const val USB_FLASH_AVAILABLE: Boolean = true

    /** Play GenAI policy affordance — not required in the sideload build. */
    const val FLAG_OUTPUT_ENABLED: Boolean = false

    /** FULL ships every model in Nooz's shared catalog, including community "abliterated" remixes. */
    const val CATALOG_POLICY_SAFE_ONLY: Boolean = false

    /** Where a user-sent output report goes; empty = generic share sheet. */
    const val FLAG_REPORT_EMAIL: String = ""

    fun startBubble(context: Context) = OverlayService.start(context)
    fun stopBubble(context: Context) = OverlayService.stop(context)
    fun bubbleOn(): Boolean = OverlayService.on
}
