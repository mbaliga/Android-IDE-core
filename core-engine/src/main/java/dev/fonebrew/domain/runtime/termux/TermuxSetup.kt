package dev.fonebrew.domain.runtime.termux

/** What stands between a project and Termux, one step at a time. The first that isn't done is the one to show. */
enum class TermuxStep { INSTALL, OTHER_BUILD, PERMISSION, ALLOW, READY }

/** What the phone can say about Termux without asking it, and whether it has ever answered. */
data class TermuxSeen(
    val installed: Boolean,
    /** The build on Google Play leaves out the way other apps ask it to run something, so it never can. */
    val takesCommands: Boolean,
    val permitted: Boolean,
    val answered: Boolean,
) {
    val step: TermuxStep
        get() = when {
            !installed -> TermuxStep.INSTALL
            !takesCommands -> TermuxStep.OTHER_BUILD
            !permitted -> TermuxStep.PERMISSION
            !answered -> TermuxStep.ALLOW
            else -> TermuxStep.READY
        }
}

object TermuxSetup {
    const val WHERE = "https://f-droid.org/packages/com.termux/"

    /** Pasted into Termux once. It starts with a new line, since the file it adds to may not end in one. */
    const val ALLOW = "mkdir -p ~/.termux && printf '\\nallow-external-apps=true\\n' >> ~/.termux/termux.properties"

    /** Which package a test command needs, for the last hint. Null when Termux has it from the start, or it can't be told. */
    fun packageFor(command: String): String? = when (command.trim().substringBefore(' ').substringAfterLast('/')) {
        "python", "python3", "pytest", "pip" -> "python"
        "node", "npm", "npx" -> "nodejs-lts"
        "make" -> "make clang"
        "cargo", "rustc" -> "rust"
        "go" -> "golang"
        "java", "javac", "gradle", "./gradlew", "gradlew" -> "openjdk-17"
        "ruby", "rake", "bundle" -> "ruby"
        else -> null
    }
}
