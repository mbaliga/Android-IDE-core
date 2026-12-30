package dev.fonebrew.domain.execution

import dev.fonebrew.domain.runtime.termux.TermuxSetup

/**
 * A run that never got to the project's code, because the program it needs isn't there. That is a gap in the
 * setup and not a fault in the code, so whoever reads the result, a person or a model, is told which it is.
 */
data class MissingTool(
    val name: String,
    /** What puts it right: a line for Termux, or a command to run in the project once when [inProject]. Null when it isn't known. */
    val line: String?,
    /** It belongs to the project's own packages, so it is brought in by a run in the project, and kept for the next one. */
    val inProject: Boolean = false,
    /** Commands inside Fonebrew have only what Android has. */
    val onPhone: Boolean = false,
) {
    /** Whole sentences, for a person and a model alike. */
    val words: String get() = when {
        onPhone -> "$name isn't there for a command that runs inside Fonebrew. Run it in Termux instead." + (line?.let { " If it isn't installed there yet, paste this in Termux: $it" } ?: "")
        inProject -> "$name is one of the packages this project uses, and they aren't installed yet. Run this once in the project: $line. What it installs is kept for the next run."
        line != null -> "$name isn't installed. Paste this in Termux: $line"
        else -> "$name isn't installed in Termux."
    }

    companion object {
        private val SHELL = Regex("""(?m)^(?:\S*/)?(?:sh|bash|dash|ash|mksh|zsh)(?:: line \d+|: \d+|\[\d+])*: ([\w.+-]+): (?:command |inaccessible or )?not found\s*$""")
        private val ENV = Regex("""(?m)^(?:\S*/)?env: [‘'"]?([\w.+-]+)[’'"]?: No such file or directory\s*$""")
        private val MAKE = Regex("""(?m)^make(?:\[\d+])?: ([\w.+-]+): No such file or directory\s*$""")
        private val MODULE = Regex("""(?m)^(\S*python[\d.]*): No module named ([\w-]+)\s*$""")
        private val JAVA = Regex("""no 'java' command could be found in your PATH""")
        private val NODE_MODULE = Regex("""Cannot find module '(?![./])((?:@[\w.-]+/)?[\w.-]+)[^']*'""")
        private val INSTALLS = Regex("""\b(npm|pnpm|yarn) +(ci|i|install|add)\b""")
        private val NODE_RUNNERS = setOf("npm", "npx", "yarn", "pnpm", "node")

        /**
         * What [output] of a run that failed says is missing, or null when it got as far as the code. Only a line that
         * the shell or the runner itself writes counts, and only for a program the command or its build is known to
         * start: a test may print "not found" for reasons of its own. [packageJson] is that file as it stands, and
         * [hasNodeModules] whether the packages it lists were there: a name it doesn't list is the code's own mistake.
         */
        fun find(command: String, output: String, onPhone: Boolean, packageJson: String? = null, hasNodeModules: Boolean = false): MissingTool? {
            val asked = TermuxSetup.programs(command)
            val lacksPackages = !onPhone && !hasNodeModules && packageJson != null && "ependencies\"" in packageJson && asked.any { it in NODE_RUNNERS } && !INSTALLS.containsMatchIn(command)
            MODULE.find(output)?.let { m ->
                val name = m.groupValues[2]
                if (name in asked) {
                    val own = "venv/" in m.groupValues[1]
                    return MissingTool(name, if (own) "python -m pip install $name" else "pip install $name", inProject = own)
                }
            }
            if (JAVA.containsMatchIn(output)) return tool("java", onPhone)
            val names = sequenceOf(SHELL, ENV, MAKE).flatMap { it.findAll(output) }.map { it.groupValues[1] }
            for (name in names) when {
                TermuxSetup.packageFor(name) != null || name in asked -> return tool(name, onPhone)
                // Its scripts call programs that come with the project's packages, not with Termux.
                lacksPackages -> return MissingTool(name, "npm install", inProject = true)
            }
            return if (!lacksPackages) null else NODE_MODULE.findAll(output).map { it.groupValues[1] }.firstOrNull { "\"$it\"" in packageJson.orEmpty() }
                ?.let { MissingTool(it, "npm install", inProject = true) }
        }

        private fun tool(name: String, onPhone: Boolean) = MissingTool(name, TermuxSetup.lineFor(name), onPhone = onPhone)
    }
}
