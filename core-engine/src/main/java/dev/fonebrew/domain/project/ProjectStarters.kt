// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.project

import dev.fonebrew.domain.ide.ProjectScaffold
import dev.fonebrew.domain.runtime.recipes.FixtureSource
import dev.fonebrew.domain.runtime.recipes.RecipeCatalog

/** Something to begin a project from. [line] says what is in it and what it takes to run. */
data class ProjectStarter(val id: String, val title: String, val line: String)

/**
 * The files a new project can begin with. All of them are in the app already or are written here, so a project
 * is started without a network. [examples] are the small projects the app carries for its recipes.
 */
class ProjectStarters(private val examples: FixtureSource) {

    /** What the project called [name] begins with. Every starter has a README that says how to run it. */
    fun files(starterId: String, name: String): Map<String, ByteArray> {
        val clean = name.trim()
        if (starterId == ANDROID.id) return ProjectScaffold.generate(androidSpec(clean)).associate { it.path to it.content.toByteArray() }
        val fixture = RecipeCatalog.byId(starterId)?.fixture ?: return mapOf("README.md" to "# $clean\n".toByteArray())
        val files = examples.files(fixture)
        require(files.isNotEmpty()) { "The files for this starter are missing from the app." }
        return mapOf("README.md" to readme(clean, starterId).toByteArray(), ".gitignore" to IGNORED.getValue(starterId).toByteArray()) + files
    }

    private fun readme(name: String, id: String) = "# $name\n\n${RUN.getValue(id)}\n"

    companion object {
        val EMPTY = ProjectStarter("empty", "Nothing yet", "One README with its name.")
        val ANDROID = ProjectStarter(
            "android", "Android app", "A one-screen app in Kotlin, with the steps for GitHub to build it. This phone can't build Android apps, so push it there to get one you can install.",
        )
        val ALL: List<ProjectStarter> = listOf(
            EMPTY,
            ProjectStarter("python", "Python", "A small program with its tests. Running it needs Termux."),
            ProjectStarter("typescript", "TypeScript", "A web page with a test. Building it needs Termux."),
            ProjectStarter("c", "C", "A small program with its test. Building it needs Termux."),
            ProjectStarter("rust", "Rust", "A small program with its tests. Building it needs Termux."),
            ANDROID,
        )

        private val RUN = mapOf(
            "python" to "    pip install -r requirements.txt\n    python -m unittest discover -s tests\n    python app.py",
            "typescript" to "    tsc -p .\n    node dist/greet.test.js\n    python -m http.server 8080\n\nThen open http://127.0.0.1:8080/public/index.html",
            "c" to "    mkdir -p build\n    clang -std=c11 -Isrc -o build/test_greet tests/test_greet.c src/greet.c && build/test_greet\n    clang -std=c11 -o build/hello src/main.c src/greet.c && build/hello",
            "rust" to "    cargo test\n    cargo run",
        )
        private val IGNORED = mapOf("python" to "__pycache__/\n.venv/\n", "typescript" to "dist/\nnode_modules/\n", "c" to "build/\n", "rust" to "target/\n")

        /** An app name and id that are safe wherever the scaffold writes them, whatever the project is called. */
        fun androidSpec(name: String): ProjectScaffold.AppSpec {
            val label = name.filter { it.isLetterOrDigit() || it in " -_.,!?()" }.trim().ifEmpty { "My app" }
            val word = name.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.take(30)
            return ProjectScaffold.AppSpec(label, "com.example." + if (word.isEmpty() || word[0].isDigit() || word in RESERVED) "app$word" else word)
        }

        private val RESERVED = setOf(
            "abstract", "as", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const", "continue", "default", "do", "double", "else", "enum", "extends",
            "false", "final", "finally", "float", "for", "fun", "goto", "if", "implements", "import", "in", "instanceof", "int", "interface", "is", "long", "native", "new", "null",
            "object", "package", "private", "protected", "public", "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this", "throw", "throws",
            "transient", "true", "try", "typealias", "typeof", "val", "var", "void", "volatile", "when", "while",
        )
    }
}
