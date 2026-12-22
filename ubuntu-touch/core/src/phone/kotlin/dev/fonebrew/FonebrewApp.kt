// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew

import android.content.Context
import dev.fonebrew.di.AppContainer

/** What the shared view models find their stores through. */
class FonebrewApp(context: Context) {
    val applicationContext: Context = context
    val container = AppContainer(context)
}
