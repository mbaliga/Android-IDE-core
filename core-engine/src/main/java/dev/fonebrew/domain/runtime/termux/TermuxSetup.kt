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

    /** Which Termux packages bring a program. Null when Termux has it from the start, or it can't be told. */
    fun packageFor(program: String): String? = when (program.trim().substringBefore(' ').substringAfterLast('/')) {
        "python", "python3", "pytest", "pip", "pip3" -> "python python-pip"
        "node" -> "nodejs-lts"
        "npm", "npx" -> "nodejs-lts npm"
        "make" -> "make clang"
        "clang", "cc", "gcc", "c++", "g++" -> "clang"
        "cmake" -> "cmake clang"
        "cargo", "rustc" -> "rust"
        "go" -> "golang"
        "java", "javac", "gradlew" -> "openjdk-17"
        "gradle" -> "openjdk-17 gradle"
        "mvn" -> "openjdk-17 maven"
        "mvnw" -> "openjdk-17"
        "ruby", "rake", "bundle" -> "ruby"
        "git" -> "git"
        else -> null
    }

    /**
     * The one line to paste into Termux that makes [command] able to run there: its packages, and pytest
     * when that is asked for, which no package brings. Null when nothing is needed.
     */
    fun lineFor(command: String): String? {
        val programs = programs(command)
        val packages = programs.mapNotNull(::packageFor).flatMap { it.split(' ') }.distinct()
        if (packages.isEmpty()) return null
        return "pkg install -y ${packages.joinToString(" ")}" + if ("pytest" in programs) " && pip install pytest" else ""
    }

    /** The programs a command line starts, and for `python -m x` the x as well. */
    fun programs(command: String): List<String> = command.split("&&", "||", ";", "|", "\n").flatMap { part ->
        val words = part.trim().split(Regex("\\s+")).dropWhile { Regex("[A-Za-z_][A-Za-z0-9_]*=.*").matches(it) }.map { it.trim('"', '\'') }
        val first = words.firstOrNull().orEmpty().substringAfterLast('/')
        listOfNotNull(first.ifEmpty { null }, words.getOrNull(2)?.takeIf { first.startsWith("python") && words[1] == "-m" })
    }.distinct()
}
