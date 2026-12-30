package dev.fonebrew.domain.backup

/** What a copy doesn't hold, in the words people read. CopyHoldsEverythingTest says which store falls under which, and why. */
enum class LeftOut(val words: String) {
    CONNECTIONS("your keys and the services and devices you connected"),
    MODELS("downloaded models"),
    TERMINAL("files in the terminal"),
    UNFINISHED("messages and changes you haven't sent or saved"),
    THIS_PHONE("what you allowed on this phone and its own records, such as speed tests"),
    PROJECTS("code projects"),
}

private const val HOLDS = "your chats with their names, tags, ratings, marks and chapters, your loops, to-dos, notes, documents and pictures, your prices, spending and settings"

private fun listed(parts: List<LeftOut>) = parts.dropLast(1).joinToString(", ") { it.words } + " and " + parts.last().words

/** What a copy is, before one is made. */
val COPY_IS: String = "A copy is one zip file with $HOLDS. Not in it: ${listed(LeftOut.entries)}. " +
    "Save a project to a file from its own page, under Develop. The file isn't locked, so keep it somewhere only you can open. " +
    "Bringing one back only adds what is missing here. A loop that starts by itself comes back switched off."

/** What a copy holds, and what of this phone it doesn't. A project nobody pushed is lost with the app, so it is named. */
fun saidOfCopy(projects: List<String>): String {
    val left = when (projects.size) {
        0 -> null
        1 -> "Your project ${projects[0]} isn't in it."
        in 2..4 -> "Your projects ${projects.dropLast(1).joinToString(", ")} and ${projects.last()} aren't in it."
        else -> "Your ${projects.size} projects aren't in it."
    }
    return "Saved your chats, loops, to-dos, notes, documents, pictures and settings. Not in it: ${listed(LeftOut.entries - LeftOut.PROJECTS)}." +
        (left?.let { " $it Save a project to a file from its own page, under Develop." } ?: "")
}
