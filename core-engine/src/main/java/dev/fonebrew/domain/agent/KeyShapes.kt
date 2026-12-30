package dev.fonebrew.domain.agent

/** What a key looks like, whoever it is for. Only shapes that services really give out, so a word that merely begins like one doesn't count. */
object KeyShapes {
    private val SURE = listOf(
        Regex("-----BEGIN [A-Z ]*PRIVATE KEY"),
        Regex("\\b[spr]k_(live|test)_[A-Za-z0-9]{10,}"),
        Regex("\\bgh[pousr]_[A-Za-z0-9]{20,}|\\bgithub_pat_[A-Za-z0-9_]{20,}|\\bglpat-[A-Za-z0-9_-]{16,}"),
        Regex("\\bxox[abeprs]-[A-Za-z0-9-]{10,}"),
        Regex("\\b(AKIA|ASIA)[A-Z0-9]{16}\\b"),
        Regex("\\bAIza[A-Za-z0-9_-]{30,}"),
        Regex("\\bsk-(proj|ant|or|svcacct|admin)-[A-Za-z0-9_-]{16,}"),
        // One unbroken run after "sk-": a style class such as sk-loading-dots has hyphens in it.
        Regex("\\bsk-[A-Za-z0-9]{20,}"),
    )
    fun any(text: String): Boolean = SURE.any { it.containsMatchIn(text) }
}
