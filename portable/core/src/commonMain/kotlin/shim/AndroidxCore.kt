// SPDX-License-Identifier: GPL-3.0-or-later
package androidx.core.content

object FileProvider { fun getUriForFile(c: android.content.Context, authority: String, f: java.io.File): android.net.Uri = android.net.Uri.fromFile(f) }
