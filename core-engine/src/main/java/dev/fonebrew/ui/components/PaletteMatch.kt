package dev.fonebrew.ui.components

/**
 * Which characters of a palette row's displayed text match what the person typed, for
 * `HyleMatchText`. Both popups match by case-insensitive PREFIX (see [matchSlashCommands] and
 * [matchMentions]), so the match is always one leading run; these functions compute that run.
 * Compose-free so the positions are JVM-tested.
 */

/** Positions of the typed command prefix inside [name]; empty when [input] is not a prefix of it. */
fun slashMatchPositions(input: String, name: String): List<Int> {
    val typed = input.trim()
    if (typed.isEmpty() || !name.startsWith(typed, ignoreCase = true)) return emptyList()
    return (0 until typed.length).toList()
}

/**
 * Positions inside the DISPLAYED `@label` text for the in-progress `@token` of [input]. The
 * leading `@` is part of the display and is emphasised along with the typed letters.
 */
fun mentionMatchPositions(input: String, label: String): List<Int> {
    val at = input.lastIndexOf('@')
    if (at < 0) return emptyList()
    val tail = input.substring(at + 1)
    if (tail.contains(' ') || tail.contains('\n') || !label.startsWith(tail, ignoreCase = true)) return emptyList()
    return (0..tail.length).toList()
}
