// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.video

import dev.fonebrew.domain.video.VideoProviderKind

/** A video provider the person added. A watched object, as every cloud provider is. */
data class VideoProviderConfig(val id: String, val kind: VideoProviderKind) { val name: String get() = kind.label }
