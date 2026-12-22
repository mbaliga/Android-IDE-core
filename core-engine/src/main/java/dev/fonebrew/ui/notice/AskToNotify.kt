package dev.fonebrew.ui.notice

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.fonebrew.FonebrewApp
import dev.fonebrew.service.WorkNoticePoster

/**
 * Call the result when long work starts: that is the moment being told about its end makes sense. Android
 * shows its own question, once; after a no, Settings is the way to change it and nothing here asks again.
 */
@Composable
fun rememberAskToNotify(): () -> Unit {
    val context = LocalContext.current
    val session = (context.applicationContext as FonebrewApp).container.sessionStore
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return remember(launcher) {
        {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && session.finishedNotices.value &&
                !session.askedToNotify && !WorkNoticePoster.allowed(context)
            ) {
                session.askedToNotify = true
                runCatching { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }
        }
    }
}
