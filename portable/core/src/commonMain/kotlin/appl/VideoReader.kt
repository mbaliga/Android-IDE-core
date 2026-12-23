// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.video

import android.content.Context
import android.net.Uri
import dev.fonebrew.phone.Phone

class VideoReader(c: Context) { suspend fun read(u: Uri) = (Phone.video ?: throw java.io.IOException("This phone can't take a video apart.")).read(java.io.File(u.path!!)) }
