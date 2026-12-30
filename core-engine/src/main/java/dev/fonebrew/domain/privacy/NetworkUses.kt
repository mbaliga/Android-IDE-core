package dev.fonebrew.domain.privacy

/**
 * One reason Fonebrew ever uses the network. [NetworkUses.ALL] is the whole list: the "What leaves this
 * phone" page and docs/network.md are written from it, and NetworkUsesTest fails the build when a file
 * that can open a connection isn't covered by an entry here.
 *
 * Plain words only: this is read by the person whose phone it is.
 */
data class NetworkUse(
    val id: String,
    val title: String,
    /** What the person does that starts it. */
    val starts: String,
    /** Who is on the other end. */
    val to: String,
    /** What they get. */
    val carries: String,
    val reach: Reach,
)

enum class Reach(val heading: String) {
    INTERNET("To the internet"),
    NEARBY("To your own devices"),
    HERE("Stays on this phone"),
    OTHERS("Handed to another app"),
}

object NetworkUses {
    const val PROMISE = "Fonebrew has no server and no analytics. Each of these starts only when you do what it says."

    val ALL: List<NetworkUse> = listOf(
        NetworkUse(
            "cloud-model", "A cloud model answers",
            "You send a message, or start a loop or the agent, with a cloud model picked. Rewording what you wrote, shortening or summing up a chat, and an answer from Search go to it too, when it is the one picked for that. So does the start of up to 40 chats when you tidy up with it. A loop you gave a time and a spending limit starts by itself.",
            "The provider you added, at its address in Settings, Models.",
            "Your message, the earlier messages and files the answer needs, and your key for that provider.",
            Reach.INTERNET,
        ),
        NetworkUse(
            "own-server", "A model server of your own",
            "You add one under Settings, Models, then see its models, send it a message, or start a loop or the agent with it picked.",
            "The address you typed, on this phone or on your own network. Fonebrew uses an address that starts with http:// for nothing else.",
            "Your message, the earlier messages and files the answer needs, and a key if you gave one. At an address that starts with http://, anyone on that network could read them.",
            Reach.NEARBY,
        ),
        NetworkUse(
            "cloud-picture", "A cloud model makes a picture",
            "You ask for a picture with a cloud picture model picked.",
            "The picture provider you added.",
            "What you asked for, and your key for that provider.",
            Reach.INTERNET,
        ),
        NetworkUse(
            "cloud-3d", "A cloud model makes a 3D object",
            "You ask for an object with a cloud 3D provider picked. Fonebrew then asks how it is going until it is done, also after you reopen the app.",
            "The 3D provider you added. The finished file is only taken from that provider's own address.",
            "What you asked for, and your key for that provider.",
            Reach.INTERNET,
        ),
        NetworkUse(
            "cloud-video", "A cloud provider makes a video",
            "You ask for a video and tap the button with its price. Fonebrew then asks how it is going until it is done, also after you reopen the app.",
            "The video provider you added, and the address it gives for the finished file, which doesn't get your key.",
            "What you asked for, the picture it starts from if you chose one, and your key for that provider.",
            Reach.INTERNET,
        ),
        NetworkUse(
            "provider-models", "Which models a provider has",
            "You tap to see a provider's models while adding it.",
            "That provider.",
            "Your key for it.",
            Reach.INTERNET,
        ),
        NetworkUse(
            "model-download", "A model downloads",
            "You tap Download or Resume. On a connection that counts how much you use, Fonebrew says how big it is and asks first.",
            "The address shown for that model, mostly huggingface.co and the file servers it points to, or an address you typed.",
            "The name of the file, and when a download goes on, where it stopped and which version of the file that was. Nothing about you.",
            Reach.INTERNET,
        ),
        NetworkUse(
            "model-list", "A newer list of models",
            "You ask for it under Models and tap Go online.",
            "raw.githubusercontent.com, or the address you set.",
            "Nothing about you.",
            Reach.INTERNET,
        ),
        NetworkUse(
            "free-tiers", "A newer list of free tiers",
            "You ask for it, or open that page after turning on automatic updates there.",
            "raw.githubusercontent.com, or the address you set.",
            "Nothing about you.",
            Reach.INTERNET,
        ),
        NetworkUse(
            "git", "Your Git host",
            "You connect one, then browse, clone, pull, push, publish, back up, bring your chats and loops back, run its builds or get a build from it. Backing up can also run by itself once a day or week, if you turn that on for the host. Before your chats go there, Fonebrew asks the host who can read the repository. The agent asks you before it pulls or pushes.",
            "The host you added.",
            "Your sign-in for that host, and the files and messages you push.",
            Reach.INTERNET,
        ),
        NetworkUse(
            "ssh", "A computer you connect to",
            "You open a remote session or run something on a computer you added.",
            "That computer.",
            "What you type and run there. Its identity is checked before any sign-in.",
            Reach.INTERNET,
        ),
        NetworkUse(
            "web-page", "A page you point to",
            "You give a web address to make a loop from.",
            "That address.",
            "Only the request for the page.",
            Reach.INTERNET,
        ),
        NetworkUse(
            "loop-web", "A loop with a web step",
            "You start a loop that has one. Its sites are listed before it starts, and it can reach no others. One that runs by itself stops and asks you first.",
            "The sites on that list.",
            "What that step says it sends. Never a key or a cookie.",
            Reach.INTERNET,
        ),
        NetworkUse(
            "kindle", "A paired Kindle",
            "You set one up, or turn on Workdeck for it.",
            "The Kindle, over your own Wi-Fi. Its setup files come from the address shown.",
            "What Workdeck shows there.",
            Reach.NEARBY,
        ),
        NetworkUse(
            "watch", "Your watch",
            "You ask something from the watch app.",
            "The watch paired with this phone, through Google Play services.",
            "Your question, the answer, and the task and loop lists the watch shows.",
            Reach.NEARBY,
        ),
        NetworkUse(
            "drawn-pages", "Pages drawn inside Fonebrew",
            "You open the chat map or a 3D object, or preview a page your project serves.",
            "This phone only. A preview is your own page, so if it opens a live connection itself, it does here too.",
            "Nothing from Fonebrew.",
            Reach.HERE,
        ),
        NetworkUse(
            "commands", "Commands that run on this phone",
            "You, the agent or a loop runs one. The agent asks you first, except for one thing: if you let it work without asking, it runs the test command you gave it by itself.",
            "Whatever that command itself connects to.",
            "Whatever that command itself sends. One that runs inside Fonebrew can read what Fonebrew keeps, so there the agent always asks before it tests code that has changed.",
            Reach.OTHERS,
        ),
        NetworkUse(
            "folders", "Copies kept in a folder",
            "You make a copy, or turn on copies by themselves, and pick the folder.",
            "The app that owns the folder. If that is a cloud drive, it uploads the copy.",
            "The copy you chose to keep there.",
            Reach.OTHERS,
        ),
        NetworkUse(
            "links", "Links and sharing",
            "You tap a link or share something.",
            "The browser or app you pick.",
            "The link, or what you shared.",
            Reach.OTHERS,
        ),
        NetworkUse(
            "phone-speech", "The phone's own speech",
            "You dictate, talk, have an answer read aloud, or attach a video with sound.",
            "Android's speech on this phone. Fonebrew asks for the offline kind only. Android may fetch a language pack itself.",
            "Nothing from Fonebrew.",
            Reach.OTHERS,
        ),
        NetworkUse(
            "gemini-nano", "Gemini Nano, built into some phones",
            "You ask whether this phone has it, or pick it to answer.",
            "Android's own service on this phone. Android may fetch the model itself.",
            "Your message, to that service on this phone.",
            Reach.OTHERS,
        ),
    )

    /** What this build can do: the ones that need a closed Google library aren't in every build. */
    fun inThisBuild(watch: Boolean, geminiNano: Boolean): List<NetworkUse> =
        ALL.filter { (watch || it.id != "watch") && (geminiNano || it.id != "gemini-nano") }

    /** docs/network.md, whole. A test keeps the file equal to this. */
    fun document(): String = buildString {
        append("# What leaves this phone\n\n")
        append(PROMISE).append("\n\n")
        append("This file is written from `domain/privacy/NetworkUses.kt`, the same list the app shows under Settings, About. ")
        append("`NetworkUsesTest` fails the build when code that can open a connection isn't on it, and `NothingLeavesTest` ")
        append("starts the app on an Android emulator, uses it, and reads Android's own count of what it sent.\n")
        for (reach in Reach.entries) {
            append("\n## ").append(reach.heading).append('\n')
            for (u in ALL.filter { it.reach == reach }) {
                append("\n### ").append(u.title).append("\n\n")
                append("- When: ").append(u.starts).append('\n')
                append("- To: ").append(u.to).append('\n')
                append("- What: ").append(u.carries).append('\n')
            }
        }
        append("\n## What isn't here\n\n")
        append("No analytics, crash reports, advertising, account or update check. If Fonebrew crashes, the report stays on the phone unless you share it. ")
        append("The foss build has no Google library, so it has no watch link and no Gemini Nano.\n")
    }
}
