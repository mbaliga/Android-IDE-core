package dev.fonebrew.ui.search

/** Which of the three in-chat find options a toggle controls. */
enum class FindOptionKind { CASE, WORD, REGEX }

/**
 * What one option toggle shows: a glyph AND a word (so state never rides on hue alone) and the
 * spoken name TalkBack reads ("Match case: on"). Compose-free so the mapping is JVM-tested.
 */
data class FindToggleSpec(
    val kind: FindOptionKind,
    val glyph: String,
    val word: String,
    val description: String,
    val checked: Boolean,
)

fun findToggleSpecs(options: InChatFindPresenter.FindOptions): List<FindToggleSpec> = listOf(
    FindToggleSpec(FindOptionKind.CASE, "Aa", "CASE", "Match case", options.caseSensitive),
    FindToggleSpec(FindOptionKind.WORD, "ab", "WORD", "Whole word", options.wholeWord),
    FindToggleSpec(FindOptionKind.REGEX, ".*", "REGEX", "Regular expression", options.useRegex),
)

fun InChatFindPresenter.FindOptions.withToggled(kind: FindOptionKind): InChatFindPresenter.FindOptions = when (kind) {
    FindOptionKind.CASE -> copy(caseSensitive = !caseSensitive)
    FindOptionKind.WORD -> copy(wholeWord = !wholeWord)
    FindOptionKind.REGEX -> copy(useRegex = !useRegex)
}

/**
 * Highlight ranges (inclusive, as the search presenter reports them) flattened to the character
 * positions `HyleMatchText` takes. Out-of-range indices are dropped, never an error, so a stale
 * range after the text changed cannot crash a result row.
 */
fun rangesToPositions(ranges: List<IntRange>, textLength: Int): List<Int> =
    ranges.flatMap { r ->
        val from = r.first.coerceAtLeast(0)
        val to = r.last.coerceAtMost(textLength - 1)
        if (from <= to) (from..to).toList() else emptyList()
    }.distinct().sorted()
