package dev.fonebrew.domain.docs

/** What a document is, and what its readers call its pieces. */
enum class DocKind(val one: String, val many: String) {
    PDF("page", "pages"),
    SLIDES("slide", "slides"),
    SHEET("sheet", "sheets"),
    BOOK("chapter", "chapters"),
    CHAT("message", "messages"),
    WORD("word", "words"),
    WEB("word", "words"),
    TEXT("word", "words"),
    IMAGE("picture", "pictures"),
    ;

    /** Prose with no pages of its own is sized in words. */
    val sizedInWords: Boolean get() = this == WORD || this == WEB || this == TEXT
}

/** One place in a document you could point at: "Page 3", "Slide 2", a heading. */
data class DocSection(val label: String, val text: String)

/** A document reduced to text with its places kept, which is all the rest of the app needs. */
data class ReadDocument(
    val title: String,
    val kind: DocKind,
    val sections: List<DocSection>,
    /** How many pages, slides, sheets or chapters it has, including any with no text on them. */
    val units: Int = sections.size,
) {
    val words: Int by lazy { sections.sumOf { countWords(it.text) } }

    companion object {
        fun countWords(text: String): Int {
            var n = 0
            var inWord = false
            for (ch in text) {
                val w = !ch.isWhitespace()
                if (w && !inWord) n++
                inWord = w
            }
            return n
        }
    }
}

/** "18 pages", "1 slide", "4,200 words". */
fun sizeText(kind: DocKind, units: Int, words: Int): String {
    val n = if (kind.sizedInWords) words else units
    return "%,d %s".format(java.util.Locale.US, n, if (n == 1) kind.one else kind.many)
}

sealed interface ReadResult {
    data class Ok(val document: ReadDocument) : ReadResult

    /** [reason] is a finished sentence for the person who picked the file. */
    data class Failed(val reason: String) : ReadResult
}

/** Reads the pages of a PDF. The Android side supplies it; everything else here is plain Kotlin. */
fun interface PdfPages {
    /** Text page by page, blank where a page has none. Throws [UnreadableDocument] with a reason. */
    fun read(file: java.io.File): List<String>
}

/** Reads the words in a picture on the device, where this build can. */
fun interface PicturePages {
    fun read(file: java.io.File): String
}

/** A document that cannot be read, with the sentence that says why. */
class UnreadableDocument(message: String) : Exception(message)

/**
 * A rough token count that needs no tokenizer: about 3.6 letters a token for Latin text, about one
 * a character for scripts most tokenizers split finely. It errs high, so a prompt budgeted with it
 * fits.
 */
fun roughTokens(text: String): Int {
    var ascii = 0
    for (ch in text) if (ch.code < 0x250) ascii++
    return (ascii / 3.6).toInt() + (text.length - ascii) + 1
}
