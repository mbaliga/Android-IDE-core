package dev.fonebrew.domain.council

/**
 * Who replies to the next message. There is no separate switch for it: it follows from who is turned
 * on, the way a chat becomes a group chat once there is a second person in it.
 */
enum class WhoAnswers {
    ONE, VOICES, MODELS;

    companion object {
        fun from(voicesOn: Int, everyModel: Boolean, models: Int): WhoAnswers = when {
            everyModel && models >= 2 -> MODELS
            voicesOn >= 2 -> VOICES
            else -> ONE
        }

        /** The same thing in one sentence, with [model] the chat's own model, if it has one yet. */
        fun line(voicesOn: List<String>, everyModel: Boolean, models: Int, model: String?): String {
            val alone = model ?: "The model you choose"
            return when (from(voicesOn.size, everyModel, models)) {
                MODELS -> if (models == 2) "Both of your models answer, one after the other." else "All $models of your models answer, one after another."
                VOICES -> "${names(voicesOn)} answer, one after ${if (voicesOn.size == 2) "the other" else "another"}."
                ONE -> if (voicesOn.size == 1) "$alone answers alone until a second voice is on." else "$alone answers."
            }
        }

        private fun names(all: List<String>): String = when {
            all.size <= 3 -> all.dropLast(1).joinToString(", ") + " and " + all.last()
            else -> all.take(2).joinToString(", ") + " and ${all.size - 2} more"
        }
    }
}
