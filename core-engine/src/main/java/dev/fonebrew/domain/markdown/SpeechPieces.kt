package dev.fonebrew.domain.markdown

/** A long text cut where a voice would breathe, in pieces of at most [most] characters. */
object SpeechPieces {
    fun of(text: String, most: Int): List<String> {
        val out = ArrayList<String>()
        var rest = text.trim()
        while (rest.length > most) {
            val head = rest.substring(0, most)
            val cut = listOf("\n", ". ", "? ", "! ", "। ", "。", ", ", " ").firstNotNullOfOrNull { s -> head.lastIndexOf(s).takeIf { it > most / 2 }?.plus(s.length) } ?: most
            out += rest.substring(0, cut).trim(); rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty() || out.isEmpty()) out += rest
        return out
    }
}
