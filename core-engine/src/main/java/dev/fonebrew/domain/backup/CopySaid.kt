package dev.fonebrew.domain.backup

/** What a copy holds, and what of this phone it doesn't. A project nobody pushed is lost with the app, so it is named. */
fun saidOfCopy(projects: List<String>): String {
    val left = when (projects.size) {
        0 -> null
        1 -> "Your project ${projects[0]} isn't in it."
        in 2..4 -> "Your projects ${projects.dropLast(1).joinToString(", ")} and ${projects.last()} aren't in it."
        else -> "Your ${projects.size} projects aren't in it."
    }
    return "Saved your chats, loops, to-dos, notes, documents and pictures." +
        " Your keys and downloaded models aren't in it." + (left?.let { " $it Save a project to a file from its own page, under Develop." } ?: "")
}
