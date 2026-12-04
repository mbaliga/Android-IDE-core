package dev.fonebrew.domain.runtime.recipes

import dev.fonebrew.domain.project.ProjectWorkspace
import dev.fonebrew.domain.project.WsWrite
import dev.fonebrew.domain.runtime.RuntimeCapability

enum class StepKind { SETUP, BUILD, TEST, RUN, SERVE }

/**
 * One saved command of a recipe. [command] is a shell line for Termux that uses `$FONEBREW_ENV`: a
 * per-project directory that SURVIVES between runs (the project itself is mirrored fresh for every
 * run, so a virtualenv, a Cargo target dir or an npm prefix must live there, not in the project).
 */
data class RecipeStep(val id: String, val label: String, val kind: StepKind, val command: String, val wallClockSeconds: Long = 900, val port: Int? = null) {
    init { require(kind != StepKind.SERVE || port != null) { "a serve step needs a port" } }
}

data class Recipe(
    val id: String,
    val title: String,
    val summary: String,
    /** Termux capabilities that must be proven (probe) before the steps are offered as ready. */
    val requires: Set<RuntimeCapability>,
    val steps: List<RecipeStep>,
    /** Name of the fixture project under assets/recipes/. */
    val fixture: String,
) {
    fun step(id: String): RecipeStep = steps.first { it.id == id }
}

object RecipeCatalog {
    private const val ENV = "\$FONEBREW_ENV"

    val PYTHON = Recipe(
        id = "python", title = "Python (virtualenv + a native package)", fixture = "python-app",
        summary = "Creates a virtualenv outside the project, installs MarkupSafe (it ships or builds a C extension), runs unittest, then the app.",
        requires = setOf(RuntimeCapability.PYTHON, RuntimeCapability.NATIVE_TOOLCHAIN),
        steps = listOf(
            RecipeStep("setup", "Set up the environment", StepKind.SETUP,
                "set -e; mkdir -p \"$ENV\"; [ -x \"$ENV/venv/bin/python\" ] || python -m venv \"$ENV/venv\"; " +
                    "\"$ENV/venv/bin/pip\" install --disable-pip-version-check -q -r requirements.txt; " +
                    "\"$ENV/venv/bin/python\" -c \"import markupsafe; print('markupsafe', markupsafe.__version__, 'native speedups:', hasattr(markupsafe, '_speedups'))\""),
            RecipeStep("test", "Run the tests", StepKind.TEST, "\"$ENV/venv/bin/python\" -m unittest discover -s tests -v"),
            RecipeStep("run", "Run the app", StepKind.RUN, "\"$ENV/venv/bin/python\" app.py", wallClockSeconds = 120),
        ),
    )

    val TYPESCRIPT = Recipe(
        id = "typescript", title = "TypeScript (build, test, serve)", fixture = "ts-app",
        summary = "Installs TypeScript into a per-project npm prefix, compiles to dist/, runs the test with node, and serves the page on localhost for the in-app preview.",
        requires = setOf(RuntimeCapability.NODE),
        steps = listOf(
            RecipeStep("setup", "Install TypeScript", StepKind.SETUP,
                "set -e; mkdir -p \"$ENV/npm\"; if [ ! -x \"$ENV/npm/node_modules/.bin/tsc\" ] && ! command -v tsc >/dev/null 2>&1; then npm install --no-audit --no-fund --prefix \"$ENV/npm\" typescript@5; fi; " +
                    "TSC=\"$ENV/npm/node_modules/.bin/tsc\"; [ -x \"\$TSC\" ] || TSC=\$(command -v tsc); \"\$TSC\" --version"),
            RecipeStep("build", "Build (tsc)", StepKind.BUILD,
                "set -e; TSC=\"$ENV/npm/node_modules/.bin/tsc\"; [ -x \"\$TSC\" ] || TSC=\$(command -v tsc); \"\$TSC\" -p ."),
            RecipeStep("test", "Run the test", StepKind.TEST, "set -e; TSC=\"$ENV/npm/node_modules/.bin/tsc\"; [ -x \"\$TSC\" ] || TSC=\$(command -v tsc); \"\$TSC\" -p . && node dist/greet.test.js"),
            RecipeStep("serve", "Serve on localhost:8080", StepKind.SERVE, "python -m http.server 8080 --bind 127.0.0.1", wallClockSeconds = 3600, port = 8080),
        ),
    )

    val C = Recipe(
        id = "c", title = "C (build, test, run)", fixture = "c-hello",
        summary = "Compiles with clang (warnings on), runs the unit test, runs the program.",
        requires = setOf(RuntimeCapability.NATIVE_TOOLCHAIN),
        steps = listOf(
            RecipeStep("build", "Build", StepKind.BUILD, "set -e; mkdir -p build; clang -std=c11 -Wall -Wextra -O2 -o build/hello src/main.c src/greet.c"),
            RecipeStep("test", "Run the test", StepKind.TEST, "set -e; mkdir -p build; clang -std=c11 -Wall -Wextra -Isrc -o build/test_greet tests/test_greet.c src/greet.c && build/test_greet"),
            RecipeStep("run", "Run", StepKind.RUN, "set -e; mkdir -p build; clang -std=c11 -O2 -o build/hello src/main.c src/greet.c && build/hello Fonebrew", wallClockSeconds = 120),
        ),
    )

    val RUST = Recipe(
        id = "rust", title = "Rust (build, test, run)", fixture = "rust-hello",
        summary = "cargo build/test/run with the target directory kept outside the project so rebuilds are incremental.",
        requires = setOf(RuntimeCapability.NATIVE_TOOLCHAIN),
        steps = listOf(
            RecipeStep("build", "Build", StepKind.BUILD, "set -e; mkdir -p \"$ENV\"; export CARGO_TARGET_DIR=\"$ENV/cargo-target\"; cargo build --release --offline", wallClockSeconds = 1800),
            RecipeStep("test", "Run the tests", StepKind.TEST, "set -e; mkdir -p \"$ENV\"; export CARGO_TARGET_DIR=\"$ENV/cargo-target\"; cargo test --offline", wallClockSeconds = 1800),
            RecipeStep("run", "Run", StepKind.RUN, "set -e; mkdir -p \"$ENV\"; export CARGO_TARGET_DIR=\"$ENV/cargo-target\"; cargo run --release --offline -- Fonebrew", wallClockSeconds = 600),
        ),
    )

    val all: List<Recipe> = listOf(PYTHON, TYPESCRIPT, C, RUST)
    fun byId(id: String): Recipe? = all.firstOrNull { it.id == id }
}

/** Supplies the files of a recipe's fixture project (Android assets in the app, a directory in tests). */
fun interface FixtureSource { fun files(fixture: String): Map<String, ByteArray> }

object RecipeProjects {
    /** Writes the fixture into [ws]; never overwrites an existing file. Returns the paths created. */
    fun materialize(ws: ProjectWorkspace, recipe: Recipe, source: FixtureSource): List<String> {
        val files = source.files(recipe.fixture)
        require(files.isNotEmpty()) { "no fixture files for ${recipe.fixture}" }
        return files.toSortedMap().mapNotNull { (path, bytes) -> if (ws.write(path, bytes, createOnly = true) is WsWrite.Saved) path else null }
    }
}
