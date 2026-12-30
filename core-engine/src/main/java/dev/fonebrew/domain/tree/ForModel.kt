// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.tree

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.text.Thinking

/**
 * What a model is given for this message. A picture, a video or a 3D object made in the chat has no words of
 * its own, and some providers refuse a whole chat for one message with nothing in it. What a model thought before an
 * earlier answer stays in the chat and isn't given again: it takes room, and models aren't meant to read it.
 */
fun MessageNode.forModel(): String = (if (role == Role.ASSISTANT) Thinking.answer(content) else content).ifBlank {
    when {
        Conversations.IMAGE_KEY in metadata -> "(A picture was made here.)"
        "object3d.file" in metadata -> "(A 3D object was made here.)"
        "video.job" in metadata -> "(A video was made here.)"
        Conversations.ATTACHMENTS_KEY in metadata -> "(No words, only what is attached.)"
        else -> "(No words.)"
    }
}
