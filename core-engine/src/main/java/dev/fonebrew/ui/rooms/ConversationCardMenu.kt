package dev.fonebrew.ui.rooms

import com.asystemofcells.hyle.component.HyleContextMenuItem

/**
 * What a long press on a chat offers. Archiving only hides a chat: the message tree is append-only,
 * so nothing here deletes, and nothing needs a second question.
 */
internal fun conversationCardMenuItems(
    bookmarked: Boolean,
    hasLineageSource: Boolean,
    archived: Boolean = false,
    canMakeLoop: Boolean = false,
): List<HyleContextMenuItem> = buildList {
    add(HyleContextMenuItem(id = "toggle_star", label = if (bookmarked) "Remove star" else "Star"))
    add(HyleContextMenuItem(id = "rename", label = "Rename"))
    add(HyleContextMenuItem(id = "assign_project", label = "Put in a project"))
    if (hasLineageSource) add(HyleContextMenuItem(id = "open_source", label = "Open the chat it came from"))
    if (canMakeLoop) add(HyleContextMenuItem(id = "loop", label = "Make a loop from it"))
    add(HyleContextMenuItem(id = "several", label = "Choose several"))
    add(HyleContextMenuItem(id = "record", label = "See its record"))
    add(HyleContextMenuItem(id = "archive", label = if (archived) "Bring back" else "Archive"))
}
