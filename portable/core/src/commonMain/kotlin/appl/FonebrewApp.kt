// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew

import android.content.Context
import dev.fonebrew.di.AppContainer

/** What the shared view models are made from. */
class FonebrewApp(val applicationContext: Context) { val container: AppContainer = AppContainer(applicationContext) }
