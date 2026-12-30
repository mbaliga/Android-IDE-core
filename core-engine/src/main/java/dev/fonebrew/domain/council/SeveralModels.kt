// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.council

import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.model.Runtime

/** Who is asked when several answer, and what is said about the cloud before anything goes there. */
object SeveralModels {
    /**
     * The models that answer the same message: those on this phone, the chat's own, and the cloud models in
     * [added], which only the person ever puts there. Any other cloud model in [all] stays out of it.
     */
    fun asked(all: List<ModelSpec>, active: ModelSpec?, added: Set<String>): List<ModelSpec> =
        all.filter { it.runtime != Runtime.ECHO_DEV && (it.isOnDevice || it.id == active?.id || it.id in added) }

    /** The ones that answer from the cloud, by name, each once. */
    fun cloudNames(asked: List<ModelSpec>): List<String> = asked.filter { !it.isOnDevice }.map(::name).distinct()

    fun name(spec: ModelSpec): String = spec.displayName.removePrefix("☁").trim()

    /** In one line at the top of the chat. */
    fun header(everyModel: Boolean, cloud: List<String>): String =
        who(everyModel) + if (cloud.isEmpty()) ", on this phone" else ", ${names(cloud)} in the cloud"

    /** Above the box, before the message is sent. */
    fun before(everyModel: Boolean, cloud: List<String>): String =
        if (cloud.isEmpty()) "${who(everyModel)} will answer, on this phone" else "${who(everyModel)} will answer. What you write goes to ${names(cloud)}, in the cloud"

    /** Under a document the chat answers from. Null when nothing of it leaves the phone. */
    fun ofDocument(cloud: List<String>): String? = if (cloud.isEmpty()) null else "The parts it needs go to ${names(cloud)}, in the cloud"

    /** On the page where people choose who answers. Null when nothing leaves the phone. */
    fun whereItGoes(cloud: List<String>): String? = if (cloud.isEmpty()) null else "What you write goes to ${names(cloud)}, in the cloud."

    /** Under the setting for new chats, where [mode] is what is chosen there and [cloud] who that brings in now. */
    fun forNewChats(mode: String, cloud: List<String>): String? = when (mode) {
        "MODELS" -> "Every model on this phone answers. A cloud model joins only when it is the chat's own, or when you turn it on under Who answers." + whereItGoes(cloud)?.let { " $it" }.orEmpty()
        "PERSONAS" -> whereItGoes(cloud)?.let { "Each voice answers with the model it has. $it" }
        else -> null
    }

    private fun who(everyModel: Boolean) = if (everyModel) "Several models" else "Several voices"
    private fun names(all: List<String>) = if (all.size < 2) all.joinToString() else all.dropLast(1).joinToString(", ") + " and " + all.last()
}
