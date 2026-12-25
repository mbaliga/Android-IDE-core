// SPDX-License-Identifier: GPL-3.0-or-later
package androidx.core.content

import android.content.Context
import android.net.Uri
import java.io.File

object FileProvider { fun getUriForFile(context: Context, authority: String, file: File): Uri = Uri.fromFile(file) }
