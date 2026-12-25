// SPDX-License-Identifier: GPL-3.0-or-later
// Work that repeats: the loops you have, the ones to start from, and one opened to change or run.
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Page {
    id: room
    property var shell
    property string open: ""
    property bool running: false
    title: open !== "" && !running && view.l.name ? view.l.name : qsTr("Loops"); back: true
    onWentBack: running ? running = false : open !== "" ? open = "" : shell.go("chat")
    onOpenMap: shell.mapOpen = true
    function show(more) {
        if (more.open) { open = more.open; running = false }
        if (more.fromDocument) { wish.of = more.fromDocument; wish.chat = ""; wish.show() }
        if (more.fromChat) { wish.of = ({"id": ""}); wish.chat = more.fromChat; wish.show() }
    }
    Topic { id: topic; name: "loops"; active: room.visible }
    Topic { id: run; name: "run" }
    readonly property var l: topic.value || ({"rows": [], "templates": [], "proposed": []})
    Scroll {
        visible: room.open === "" && !room.running
        edge: room.edge
        Row { visible: !!room.l.reading; spacing: Hyle.dp(10); Living { visible: !!room.l.reading && !room.l.reading.failed; width: Hyle.dp(24) } Say { width: Math.min(implicitWidth, room.width - room.edge * 2 - Hyle.dp(110)); text: room.l.reading ? room.l.reading.line : ""; kind: "note"; color: Hyle.mid } Pill { text: room.l.reading && room.l.reading.failed ? qsTr("Fine") : qsTr("Stop"); tone: "text"; onClicked: Core.call("loops.stopReading", {}) } }
        Panel {
            visible: !!run.value && (run.value.phase === "running" || run.value.phase === "ended")
            Row { spacing: Hyle.dp(12); Living { width: Hyle.dp(32); busy: !!run.value && run.value.phase === "running"; light: busy ? run.value.cloud ? Hyle.alien : Hyle.radium : Hyle.off } Column { Say { text: run.value ? run.value.name : ""; kind: "title" } Say { text: run.value ? run.value.ended || run.value.line : ""; kind: "small"; color: Hyle.mid } } }
            Pill { text: run.value && run.value.phase === "ended" ? qsTr("See what came out") : qsTr("Watch it"); tone: "secondary"; onClicked: room.running = true }
        }
        Heading { visible: room.l.proposed.length > 0; text: qsTr("Found in %1").arg(room.l.proposed.length ? room.l.proposed[0].from : "") }
        Repeater { model: room.l.proposed; Panel {
            Say { width: parent.width; text: modelData.name; kind: "title" } Say { width: parent.width; text: modelData.goal; kind: "note"; color: Hyle.mid }
            Repeater { model: modelData.steps; Say { width: parent.width; text: modelData; kind: "note" } }
            Row { spacing: Hyle.dp(8); Pill { text: qsTr("Keep it"); onClicked: Core.call("loops.keep", {"at": index}, function (r) { room.open = r.id }) } Pill { text: qsTr("Leave it"); tone: "text"; onClicked: Core.call("loops.leave", {"at": index}) } } } }
        Repeater { model: room.l.rows; LinkRow { title: modelData.name; note: modelData.line; onClicked: { room.open = modelData.id } onHeld: { one.of = modelData; one.show() } } }
        Heading { text: room.l.rows.length ? qsTr("Start from") : qsTr("Pick one to start from") }
        LinkRow { title: qsTr("A goal, in your words"); onClicked: { goal.show(); g.input.forceActiveFocus() } }
        LinkRow { title: qsTr("A document"); note: qsTr("Its method becomes the steps"); onClicked: room.shell.open("rooms/Documents.qml", {"toLoop": true}) }
        Repeater { model: room.l.templates; LinkRow { title: modelData.name; note: modelData.line; onClicked: Core.call("loops.new", {"template": modelData.id}, function (r) { room.open = r.id }) } }
    }
    LoopView { id: view; visible: room.open !== "" && !room.running; anchors.fill: parent; shell: room.shell; edge: room.edge; loop: room.open; onStarted: room.running = true; onGone: room.open = "" }
    RunView { visible: room.running; anchors.fill: parent; edge: room.edge; r: run.value || ({"steps": []}); shell: room.shell }
    Sheet { id: goal; parent: room; title: qsTr("What should it get done?")
        Field { id: g; many: true; must: true; hint: qsTr("Tell me what matters today in five lines") }
        Item { width: 1; height: Hyle.dp(8) }
        Pill { text: qsTr("Make the steps"); enabled: g.text.trim() !== ""; onClicked: { goal.hide(); Core.call("loops.new", {"goal": g.text.trim()}, function (r) { g.text = ""; room.open = r.id }) } } }
    Sheet { id: wish; property var of: ({}); property string chat; parent: room; title: chat !== "" ? qsTr("A loop from this chat") : of.title || ""
        Field { id: ws; many: true; label: qsTr("Anything it should be about?"); hint: qsTr("Leave empty to see what is in it") }
        Item { width: 1; height: Hyle.dp(8) }
        Pill { text: qsTr("Look for loops"); onClicked: { wish.hide(); Core.call("loops.read", {"document": wish.of.id || "", "chat": wish.chat, "wish": ws.text}); ws.text = "" } } }
    Sheet { id: one; property var of: ({}); parent: room; title: of.name || ""
        MenuRow { glyph: "copy"; text: qsTr("Make a copy"); onClicked: { one.hide(); Core.call("loops.copy", {"id": one.of.id}) } }
        MenuRow { glyph: "document"; text: qsTr("Save as a BPMN file"); onClicked: { one.hide(); Core.call("loops.file", {"id": one.of.id}, function (r) { room.shell.sendFile(r.path, "document") }) } }
        MenuRow { glyph: "delete"; grave: true; text: qsTr("Delete"); onClicked: { one.hide(); room.shell.ask(qsTr("Delete this loop?"), qsTr("Records of its runs stay."), qsTr("Delete"), function () { Core.call("loops.delete", {"id": one.of.id}) }, true) } } }
}
