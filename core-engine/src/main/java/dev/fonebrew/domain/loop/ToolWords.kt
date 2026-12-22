// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

/** What a person reads about a tool, where its own messages are written for the run's record. */
object ToolWords {
    fun label(toolId: String): String = LoopTools.describeOnly.find(toolId)?.label ?: "“$toolId”"

    /** "a", "a and b", "a, b and c". */
    fun list(names: List<String>): String = if (names.size < 2) names.joinToString() else names.dropLast(1).joinToString(", ") + " and " + names.last()

    /** What a tool says is missing or wrong, for the person filling it in. */
    fun problem(message: String): String = when {
        "needs a query" in message -> "Say what to look for."
        "query is longer" in message -> "That is too much to look for."
        "limit must be" in message -> "It can give back 1 to 10."
        "needs a url" in message -> "Give it an address."
        "https only" in message -> "The address has to start with https."
        "whitespace" in message -> "An address has no spaces in it."
        "credentials" in message -> "Take the sign-in or key out of the address. It would travel with the loop."
        "url" in message -> "That isn't an address it can use."
        "body needs" in message -> "It can only send something with POST."
        "body is longer" in message -> "That is too much to send."
        "contentType" in message -> "Choose one of the two kinds."
        "command is required" in message -> "Write the command."
        "command is longer" in message -> "That command is too long."
        "target must be" in message -> "Choose this phone or Termux."
        else -> message.replaceFirstChar { it.uppercase() }
    }
}
