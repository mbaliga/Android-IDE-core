// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.image

/** Who can make a picture: a model on this phone, or a provider the person added with their own key. */
data class PictureMaker(val id: String, val name: String, val cloud: Boolean)

object PictureMakers {
    /** [here] are the picture models on this phone by file name, [providers] the ones there is a key for. */
    fun all(here: List<String>, providers: List<ImageProvider>): List<PictureMaker> =
        here.map(::here) + providers.map(::from)

    fun here(fileName: String) = PictureMaker(ON_PHONE + fileName, fileName.substringBeforeLast('.'), cloud = false)
    fun from(provider: ImageProvider) = PictureMaker(IN_CLOUD + provider.id, provider.displayName.removePrefix("☁").trim(), cloud = true)

    /** Who makes a picture while nobody has been picked. Only ever a model on this phone: a provider has to be picked. */
    fun unpicked(all: List<PictureMaker>): PictureMaker? = all.firstOrNull { !it.cloud }

    /** What the next message will do, said above the box before anything is sent. */
    fun before(maker: PictureMaker?): String = when {
        maker == null -> "This makes an image. Choose who makes it"
        maker.cloud -> "This makes an image in the cloud. What you write goes to ${maker.name}"
        else -> "This makes an image on this phone"
    }

    /** What is said while it is being made. */
    fun making(maker: PictureMaker?): String =
        if (maker?.cloud == true) "${maker.name} is making the image in the cloud" else "Making the image. On this phone it can take a minute"

    /** Whether the person has to say who makes it before they can write: true unless there is exactly one, and it is on this phone. */
    fun mustChoose(all: List<PictureMaker>): Boolean = all.singleOrNull()?.cloud != false

    private const val ON_PHONE = "phone:"
    private const val IN_CLOUD = "cloud:"
}
