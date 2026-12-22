// SPDX-License-Identifier: GPL-3.0-or-later
// Projects, the agent that works in them, a terminal and what past work left behind.
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Page {
    id: room
    property var shell
    property string tab: "projects"
    property string open: ""
    readonly property var tabs: ["projects", "agent", "terminal", "records"]
    title: open !== "" && tab !== "terminal" && tab !== "records" ? (p.name || "") : qsTr("Develop")
    line: open !== "" && tab !== "terminal" && tab !== "records" ? (p.branch || "") : ""
    back: open !== "" && (tab === "projects" || tab === "agent")
    onWentBack: open = ""
    onOpenMap: shell.mapOpen = true
    function show(more) { if (more.tab) tab = more.tab; if (more.project) open = more.project }

    Topic { id: list; name: "projects"; active: room.visible }
    Topic { id: one; name: "project"; args: ({"id": room.open}); active: room.visible && room.open !== "" }
    readonly property var p: one.value || ({"changes": [], "branches": [], "log": []})

    WordTabs { id: words; width: parent.width; edge: room.edge; words: [qsTr("Projects"), qsTr("Agent"), qsTr("Terminal"), qsTr("Past work")]; at: room.tabs.indexOf(room.tab); onPicked: room.tab = room.tabs[index] }
    Item {
        anchors { top: words.bottom; topMargin: Hyle.dp(8); left: parent.left; right: parent.right; bottom: parent.bottom }
        Scroll {
            visible: room.tab === "projects" && room.open === "" || room.tab === "agent" && room.open === ""
            edge: room.edge
            Say { visible: room.tab === "agent"; width: parent.width; text: qsTr("Which project should it work in?"); kind: "headline"; bottomPadding: Hyle.dp(8) }
            Row { visible: !!list.value && !!list.value.busy; spacing: Hyle.dp(10); Living { width: Hyle.dp(22); light: Hyle.alien } Say { text: list.value && list.value.busy ? list.value.busy.line : ""; kind: "note"; color: Hyle.mid } }
            Repeater { model: list.value ? list.value.rows : []; LinkRow { title: modelData.name; note: modelData.line; onClicked: room.open = modelData.id; onHeld: { gone.of = modelData; gone.show() } } }
            Empty { visible: list.known && list.value.rows.length === 0; text: qsTr("A project is a folder of code that lives in this app, with its history.") }
            Item { width: 1; height: Hyle.dp(8) }
            Pill { text: qsTr("Add a project"); glyph: "add"; tone: list.known && list.value.rows.length === 0 ? "primary" : "secondary"; onClicked: add.show() }
        }
        ProjectView { visible: room.tab === "projects" && room.open !== ""; anchors.fill: parent; shell: room.shell; edge: room.edge; p: room.p }
        AgentView { visible: room.tab === "agent" && room.open !== ""; anchors.fill: parent; shell: room.shell; edge: room.edge; project: room.open; p: room.p }
        Loader { anchors.fill: parent; active: room.tab === "terminal" || item !== null; visible: room.tab === "terminal"; source: "TerminalView.qml"; onLoaded: item.shell = Qt.binding(function () { return room.shell }) }
        RecordsView { visible: room.tab === "records"; anchors.fill: parent; shell: room.shell; edge: room.edge }
    }
    Sheet {
        id: add; parent: room; title: qsTr("Add a project")
        MenuRow { glyph: "globe"; text: qsTr("Bring one from a Git address"); onClicked: { add.hide(); from.show(); url.input.forceActiveFocus() } }
        MenuRow { glyph: "add"; text: qsTr("Start an empty one"); onClicked: { add.hide(); fresh.show(); name.input.forceActiveFocus() } }
        MenuRow { glyph: "play"; text: qsTr("Try a practice project"); note: qsTr("A few small files with one mistake in them"); onClicked: { add.hide(); Core.call("projects.new", {"practice": true}, function (r) { room.open = r.id }) } }
    }
    Sheet {
        id: from; parent: room; title: qsTr("From a Git address")
        Field { id: url; must: true; mono: true; hint: "https://example.org/you/project.git"; hints: Qt.ImhUrlCharactersOnly | Qt.ImhNoAutoUppercase; onAccepted: get.clicked() }
        Say { width: parent.width; text: qsTr("A private one needs its name and token first, under Settings, Dev."); kind: "small"; color: Hyle.mid }
        Item { width: 1; height: Hyle.dp(8) }
        Pill { id: get; text: qsTr("Bring it here"); enabled: url.text.trim() !== ""; onClicked: { from.hide(); Core.call("projects.clone", {"url": url.text.trim()}, function (r) { room.open = r.id; url.text = "" }) } }
    }
    Sheet {
        id: fresh; parent: room; title: qsTr("An empty project")
        Field { id: name; must: true; hint: qsTr("A name"); onAccepted: make.clicked() }
        Item { width: 1; height: Hyle.dp(8) }
        Pill { id: make; text: qsTr("Start it"); enabled: name.text.trim() !== ""; onClicked: { fresh.hide(); Core.call("projects.new", {"name": name.text.trim()}, function (r) { room.open = r.id; name.text = "" }) } }
    }
    Sheet {
        id: gone; property var of: ({}); parent: room; title: of.name || ""
        MenuRow { glyph: "delete"; grave: true; text: qsTr("Delete from this phone"); onClicked: { gone.hide(); room.shell.ask(qsTr("Delete %1?").arg(gone.of.name), qsTr("Its files and any commits you haven't pushed go from this phone. Copies elsewhere stay."), qsTr("Delete"), function () { Core.call("projects.remove", {"id": gone.of.id}) }, true) } }
    }
}
