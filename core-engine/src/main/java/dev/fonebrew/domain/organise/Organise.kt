package dev.fonebrew.domain.organise

/** One chat as the organiser sees it. [mine] is what the person wrote, oldest first; [start] the first words of both sides. */
data class ChatFacts(
    val rootId: String,
    val mine: List<String>,
    val start: String = "",
    val lastActiveAt: Long = 0,
    /** Named by a person already, so no name is ever suggested. */
    val named: Boolean = false,
    val group: String? = null,
    val tags: List<String> = emptyList(),
    val starred: Boolean = false,
    val archived: Boolean = false,
)

/** What might tidy one chat. Nothing here has happened: a person keeps it or doesn't. */
data class Tidying(
    val rootId: String,
    val title: String? = null,
    val tags: List<String> = emptyList(),
    val group: String? = null,
    val archive: Boolean = false,
    /** The model that read it, or null when simple rules did. */
    val by: String? = null,
) {
    val isEmpty: Boolean get() = title == null && tags.isEmpty() && group == null && !archive
}

/**
 * Names, tags and groups for chats. A model on this phone does the reading when there is one; these rules
 * do it when there isn't, and check what a model says either way. Pure: no clock, no store.
 */
object Organise {
    const val MOST_TAGS = 3
    const val TITLE_CHARS = 48
    const val OLD_AFTER_MS = 60L * 24 * 60 * 60 * 1000

    fun byRules(chat: ChatFacts, others: List<ChatFacts>, now: Long): Tidying {
        val tags = if (chat.tags.isEmpty()) tagsOf(chat.mine) else emptyList()
        return Tidying(
            chat.rootId,
            title = if (chat.named) null else titleOf(chat.mine.firstOrNull().orEmpty())?.takeIf { isNews(it, chat) },
            tags = tags,
            group = groupFor(chat, tags.ifEmpty { chat.tags }, others),
            archive = !chat.archived && !chat.starred && chat.lastActiveAt > 0 && now - chat.lastActiveAt > OLD_AFTER_MS,
        )
    }

    /** An unnamed chat already shows its first words, so a name that only repeats them is no suggestion. */
    private fun isNews(title: String, chat: ChatFacts): Boolean {
        fun bare(s: String) = s.trim().trimEnd('.', ',', ';', ':', '!', '?').lowercase()
        return bare(title) != bare(chat.mine.firstOrNull().orEmpty())
    }

    /** What to ask a model. Its answer goes through [read]. */
    fun question(chat: ChatFacts, groups: List<String>): String = buildString {
        append("Read the start of this chat and file it.\n\n").append(chat.start.take(1_800)).append("\n\n")
        append("Answer in exactly three lines and nothing else:\n")
        append("Title: what it is about, in at most six plain words\n")
        append("Tags: one to three single words, separated by commas\n")
        append("Group: ")
        if (groups.isEmpty()) append("one or two words for the kind of thing it is, or none")
        else append("one of these if it fits: ").append(groups.take(12).joinToString(", ")).append(". Otherwise none")
    }

    /** A model's answer, keeping only what is usable, with [rules] standing in for the rest. */
    fun read(answer: String, chat: ChatFacts, groups: List<String>, rules: Tidying, by: String): Tidying {
        fun line(name: String) = Regex("(?im)^\\W*$name\\s*:\\s*(.+)$").find(answer)?.groupValues?.get(1)?.trim()?.trim('*', '"', '\'', '.', ' ')?.takeIf { it.isNotEmpty() && !it.equals("none", true) }
        val title = line("title")?.takeIf { it.length <= TITLE_CHARS + 20 && '\n' !in it }?.let { short(it) }
        val tags = line("tags")?.split(',', ';')?.mapNotNull { cleanTag(it) }?.distinct()?.take(MOST_TAGS).orEmpty()
        val group = line("group")?.takeIf { it.length <= 24 }?.let { g -> groups.firstOrNull { it.equals(g, true) } ?: g.takeIf { groups.isEmpty() } }
        if (title == null && tags.isEmpty()) return rules
        return rules.copy(
            title = if (chat.named) null else title?.takeIf { isNews(it, chat) } ?: rules.title,
            tags = if (chat.tags.isNotEmpty()) emptyList() else tags.ifEmpty { rules.tags },
            group = if (chat.group != null) null else group ?: rules.group,
            by = by,
        )
    }

    /** The first real sentence without the pleasantries, cut at a word. Null when there is nothing to name it by. */
    fun titleOf(first: String): String? {
        val line = first.replace(Regex("```.*", RegexOption.DOT_MATCHES_ALL), " ").lineSequence().map { it.trim() }.firstOrNull { l -> l.any { it.isLetter() } } ?: return null
        var t = line.split(Regex("(?<=[.!?])\\s")).firstOrNull { s -> s.replace(OPENERS, "").count { it.isLetter() } > 3 } ?: line
        while (true) { val cut = t.replace(OPENERS, "").trimStart(' ', ','); if (cut == t || cut.isBlank()) break; t = cut }
        return short(t)
    }

    private fun short(text: String): String? {
        val words = text.trim().trimEnd('.', ',', ';', ':', '!', '?').split(Regex("\\s+")).filter { it.isNotEmpty() }
        val kept = StringBuilder()
        for (w in words) { if (kept.isNotEmpty() && kept.length + 1 + w.length > TITLE_CHARS) break; if (kept.isNotEmpty()) kept.append(' '); kept.append(w.take(TITLE_CHARS)) }
        return kept.toString().trimEnd(',', ';', ':').takeIf { t -> t.any { it.isLetter() } }?.replaceFirstChar { it.uppercase() }
    }

    /** Words the person keeps coming back to. One said once in a long chat is noise, so it must recur or be all there is. */
    fun tagsOf(mine: List<String>): List<String> {
        val text = mine.joinToString("\n")
        val counts = LinkedHashMap<String, Int>()
        for (m in Regex("[\\p{L}][\\p{L}\\p{N}+#-]{2,}").findAll(text)) cleanTag(m.value)?.let { counts.merge(it, 1, Int::plus) }
        val often = counts.entries.filter { it.value >= 2 }.sortedByDescending { it.value }.map { it.key }
        return (if ("```" in text) listOf("code") else emptyList()).plus(often).distinct().take(MOST_TAGS)
    }

    private fun cleanTag(raw: String): String? = raw.trim().trim('#', '.', '*', '"', '-').lowercase().takeIf { it.length in 3..20 && ' ' !in it && it !in COMMON }

    /** The group other chats like this one are already in: the one whose chats share the most tags. Never invents one. */
    fun groupFor(chat: ChatFacts, tags: List<String>, others: List<ChatFacts>): String? {
        if (chat.group != null || tags.isEmpty()) return null
        val said = chat.mine.joinToString(" ").lowercase()
        others.mapNotNull { it.group }.distinct().firstOrNull { it.length > 3 && Regex("\\b${Regex.escape(it.lowercase())}\\b").containsMatchIn(said) }?.let { return it }
        return others.filter { it.group != null && it.rootId != chat.rootId }
            .groupBy { it.group!! }.mapValues { (_, l) -> l.maxOf { o -> (o.tags.ifEmpty { tagsOf(o.mine) }).count { it in tags } } }
            .filterValues { it >= 2 }.maxByOrNull { it.value }?.key
    }

    private val OPENERS = Regex("^(hi|hello|hey|please|pls|ok|okay|so|thanks|can you|could you|would you|will you|i want you to|i need you to|i want to|i need to|i'd like to|help me( to)?|tell me|give me|show me)\\b[,! ]*", RegexOption.IGNORE_CASE)
    private val COMMON = ("the and for are was were with that this from have has had not but you your they them their there what when where which who why how can could would " +
        "should will just like about into onto over under then than some any all one two more most very also only out get got make made use used using need want please thanks " +
        "yes okay it's i'm don't does did done been being its our ours his her him she he me my mine we us if or as at by in is it no of on so to up do be an a tell give show " +
        "let know think good here now back time way well same other another each every first last new old next still again much many few lot thing things something anything code").split(' ').toHashSet()
}
