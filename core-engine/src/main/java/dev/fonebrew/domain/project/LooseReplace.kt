package dev.fonebrew.domain.project

/**
 * Finds a piece of a file that a model copied with the wrong spaces at the ends of its lines, and swaps it.
 * The words have to be the same, line for line, and the piece has to be in the file exactly once. The new
 * lines get the indentation the old ones really had.
 */
object LooseReplace {
    fun apply(text: String, old: String, new: String): String? {
        val lines = text.split('\n')
        val want = old.split('\n').dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
        if (want.isEmpty() || want.size > lines.size) return null
        val keys = want.map { it.trim() }
        val at = (0..lines.size - keys.size).filter { i -> keys.indices.all { lines[i + it].trim() == keys[it] } }
        if (at.size != 1) return null
        val first = keys.indices.first { keys[it].isNotEmpty() }
        val real = indent(lines[at[0] + first]); val said = indent(want[first])
        val put = new.split('\n').dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }.map { line ->
            when {
                line.isBlank() -> line
                line.startsWith(said) -> real + line.removePrefix(said)
                else -> line
            }
        }
        return (lines.subList(0, at[0]) + put + lines.subList(at[0] + keys.size, lines.size)).joinToString("\n")
    }

    private fun indent(line: String) = line.takeWhile { it == ' ' || it == '\t' }
}
