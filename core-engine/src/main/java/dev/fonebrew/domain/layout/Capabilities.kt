package dev.fonebrew.domain.layout

/** How far a claim has been checked. Nothing is [ON_A_PHONE] until the owner says so. */
enum class Evidence(val label: String) {
    NOT_HERE("Not in this build"),
    HERE("In the app, with no tests of its own"),
    TESTED("Passes its tests on a computer"),
    ON_A_PHONE("Checked on a real phone"),
}

/**
 * One thing the Develop room can do, or can't. [where] is where it runs, in words, and null when it isn't here.
 * [note] says what the person needs, or what is missing.
 */
data class CapabilityRow(val name: String, val where: String?, val evidence: Evidence, val note: String)

/**
 * A plain list of what the desktop-replacement work can do in this build, where it runs and how far it has been
 * checked. Written by hand next to the code; CapabilitiesTest pins that no row claims a phone it wasn't tried
 * on, and that what is listed as not here really has no way in.
 */
object Capabilities {
    private const val PHONE = "On this phone"
    private const val CABLE = "On a device plugged into this phone"

    /** [usbFlashing]: this edition can write to a board over USB. */
    fun rows(usbFlashing: Boolean): List<CapabilityRow> = listOfNotNull(
        CapabilityRow("Edit a project's files", PHONE, Evidence.TESTED, "Saving, undo, colored code, renaming, and a trash. How typing feels isn't something a test can say."),
        CapabilityRow("Start a project from an example", PHONE, Evidence.TESTED, "Python, TypeScript, C, Rust or an Android app. No network needed."),
        CapabilityRow("Clone, commit, pull and push", PHONE, Evidence.TESTED, "Tried against a real Git server on a computer, not against each Git host."),
        CapabilityRow("Run a command in a project", PHONE, Evidence.TESTED, "The phone has a basic shell. Compilers, Python and Node need Termux."),
        CapabilityRow("Editor, terminal and problems side by side", PHONE, Evidence.TESTED, "On a tablet, an open fold or a monitor. On a phone they are separate tabs."),
        CapabilityRow("A monitor, a hardware keyboard, a screen reader", PHONE, Evidence.HERE, "Built for, and not yet tried with any of the three."),
        CapabilityRow("Problems found by a language server", "Wherever the command you type runs", Evidence.TESTED, "In the Workbench tab, on wide screens. The app brings no server; you install one and type how it starts."),
        CapabilityRow("A terminal on another machine", "On a machine you connect to", Evidence.TESTED, "Over SSH. The app's own part is tested, no real machine is."),
        if (usbFlashing) CapabilityRow("Write a program to an Arduino", CABLE, Evidence.TESTED, "An Uno R3 or a close relative. Tested against recorded replies, not a board.") else null,
        CapabilityRow("Type commands to a Flipper Zero", CABLE, Evidence.TESTED, "Pick Flipper in the Terminal tab. Tested against recorded replies, not a Flipper."),

        CapabilityRow("Put apps or firmware on a Flipper Zero", null, Evidence.NOT_HERE, "Parts of it are written, but nothing in the app starts them."),
        CapabilityRow("Use a Kindle as a second screen", null, Evidence.NOT_HERE, "Parts of it are written for one Kindle model. It also needs a second app and a program for the Kindle, and this build comes with neither."),
        CapabilityRow("Suggestions while you type", null, Evidence.NOT_HERE, "The editor doesn't ask a language server for them yet."),
        CapabilityRow("A debugger", null, Evidence.NOT_HERE, "There is no stepping through a program while it runs."),
        CapabilityRow("Build Android apps on the phone", null, Evidence.NOT_HERE, "Your Git host builds them, and you install the result here."),
    )
}
