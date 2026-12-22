package dev.fonebrew.domain.layout

/** How far a claim has been checked. Nothing in this build is [DEVICE_VERIFIED] until the owner says so. */
enum class Evidence(val label: String) {
    UNSUPPORTED("Not supported"),
    CODE_PRESENT("Code exists, not reachable from the UI"),
    WIRED("Reachable in the app, no automated test"),
    AUTOMATED_TESTED("Automated tests pass (no phone involved)"),
    DEVICE_VERIFIED("Checked on a real phone by the owner"),
}

enum class RunsWhere(val label: String) {
    PHONE("On this phone"),
    SERVER_YOU_START("Wherever the command you type runs"),
    REMOTE_HOST("On a host you connect to"),
    USB_DEVICE("On a USB-attached device"),
    NOWHERE("Nowhere (not built)"),
}

data class CapabilityRow(val name: String, val where: RunsWhere, val evidence: Evidence, val note: String)

/**
 * S01/R03 (the useful core): one plain list of what the desktop-replacement work can do, where it
 * runs and how far it has been checked. Written by hand next to the code; a test pins that no row
 * claims device verification and every row says something.
 */
object Capabilities {
    val ALL: List<CapabilityRow> = listOf(
        CapabilityRow("Edit files in a project", RunsWhere.PHONE, Evidence.AUTOMATED_TESTED, "Workspace read/write is tested; typing feel is not."),
        CapabilityRow("Git clone, commit, push", RunsWhere.PHONE, Evidence.AUTOMATED_TESTED, "Request builders and flows are tested; real hosts are not."),
        CapabilityRow("Run a project command", RunsWhere.PHONE, Evidence.AUTOMATED_TESTED, "Runner and terminal session are tested on the JVM."),
        CapabilityRow("Docked panes (editor, terminal, problems)", RunsWhere.PHONE, Evidence.AUTOMATED_TESTED, "Layout model is tested; dragging, resizing and focus feel are not."),
        CapabilityRow("External display, keyboard shortcuts, TalkBack labels", RunsWhere.PHONE, Evidence.WIRED, "Reachable; never run with a display, keyboard or TalkBack."),
        CapabilityRow("Language server: diagnostics and restart", RunsWhere.SERVER_YOU_START, Evidence.AUTOMATED_TESTED, "Client tested against a fake and a stub server. No server ships with the app; you supply the command."),
        CapabilityRow("Language server: completion", RunsWhere.SERVER_YOU_START, Evidence.CODE_PRESENT, "Client call exists and is tested; the editor has no completion UI yet."),
        CapabilityRow("Debugger", RunsWhere.NOWHERE, Evidence.UNSUPPORTED, "Backlog."),
        CapabilityRow("Flipper Zero console, deploy, update", RunsWhere.USB_DEVICE, Evidence.AUTOMATED_TESTED, "Tested against recorded protocol vectors, not a device."),
        CapabilityRow("Remote shell", RunsWhere.REMOTE_HOST, Evidence.AUTOMATED_TESTED, "Protocol parts tested; no real host here."),
    )
}
