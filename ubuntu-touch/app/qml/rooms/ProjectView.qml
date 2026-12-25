// SPDX-License-Identifier: GPL-3.0-or-later
// One project: what changed, its files, and the way to send it on.
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Item {
    id: view
    property var shell
    property var p: ({})
    property real edge
    property string dir: ""
    property var rows: []
    property var found: null
    function read() { if (p.id) Core.call("project.files", {"id": p.id, "dir": dir}, function (r) { view.rows = r.rows }) }
    onDirChanged: read()
    onPChanged: read()
    onVisibleChanged: if (visible) read()
    // To the trash, with a way back. Only what doesn't fit in it is asked about.
    function remove(path, name) {
        var id = p.id
        Core.call("project.delete", {"id": id, "path": path}, function (r) {
            view.read()
            if (r.back) view.shell.tell(qsTr("%1 is deleted").arg(name), qsTr("Put it back"), function () { Core.call("project.putBack", {"id": id, "back": r.back}, view.read) })
            else if (r.tooBig) view.shell.ask(qsTr("Delete %1 for good?").arg(name), r.say, qsTr("Delete"), function () { Core.call("project.delete", {"id": id, "path": path, "forGood": true}, view.read) }, true)
        })
    }
    function file(path) { shell.open("rooms/FileView.qml", {"project": p.id, "path": path}) }
    Scroll {
        edge: view.edge
        Say { width: parent.width; text: view.p.line || ""; kind: "note"; color: Hyle.mid }
        Flow {
            width: parent.width; spacing: Hyle.dp(4)
            Pill { visible: (view.p.changes || []).length > 0; text: qsTr("Commit"); onClicked: { commit.show(); words.input.forceActiveFocus() } }
            Pill { visible: (view.p.ahead || 0) > 0 && !!view.p.remote; text: qsTr("Push"); accent: Hyle.alien; onClicked: view.shell.ask(qsTr("Push %1?").arg(view.p.branch), view.p.remote, qsTr("Push"), function () { Core.call("project.push", {"id": view.p.id}, function (r) { view.shell.tell(r.line) }) }) }
            Pill { visible: !view.p.remote && (view.p.log || []).length > 0; text: qsTr("Send it to a Git site"); tone: "secondary"; onClicked: { site.show(); url.input.forceActiveFocus() } }
            Pill { visible: !!view.p.remote; text: qsTr("Pull"); tone: "secondary"; onClicked: Core.call("project.pull", {"id": view.p.id}, function (r) { view.shell.tell(r.line) }) }
            Pill { text: view.p.branch || ""; glyph: "tree"; tone: "secondary"; onClicked: branches.show() }
        }
        Panel { visible: !!view.p.merge
            Say { width: parent.width; text: view.p.merge && view.p.merge.ready ? qsTr("The merge is settled. Commit it.") : qsTr("Both sides changed the same lines"); kind: "title" }
            Repeater { model: view.p.merge ? view.p.merge.files : []; LinkRow { title: modelData; onClicked: view.file(modelData) } }
            Pill { text: qsTr("Take the merge back"); tone: "text"; onClicked: view.shell.ask(qsTr("Take the merge back?"), qsTr("Your files go back to how they were before the pull."), qsTr("Take it back"), function () { Core.call("project.unmerge", {"id": view.p.id}, view.read) }, true) } }
        Heading { visible: (view.p.changes || []).length > 0; text: qsTr("Changed") }
        Repeater { model: view.p.changes || []; LinkRow { title: modelData.path; value: modelData.what; onClicked: view.shell.open("rooms/DiffView.qml", {"project": view.p.id, "path": modelData.path}) } }
        Heading { text: view.dir === "" ? qsTr("Files") : view.dir }
        Field { id: find; hint: qsTr("Find a file or words in one"); onAccepted: Core.call("project.find", {"id": view.p.id, "words": text}, function (r) { view.found = r }); onEdited: if (text === "") view.found = null }
        Repeater { model: view.found ? view.found.rows : []; LinkRow { title: modelData.path; note: modelData.line; onClicked: view.file(modelData.path) } }
        Say { visible: !!view.found && view.found.rows.length === 0; text: qsTr("Nothing has that."); kind: "note"; color: Hyle.mid }
        LinkRow { visible: view.dir !== "" && !view.found; height: visible ? Hyle.dp(56) : 0; title: qsTr("Up"); onClicked: view.dir = view.dir.indexOf("/") < 0 ? "" : view.dir.slice(0, view.dir.lastIndexOf("/")) }
        Repeater { model: view.found ? [] : view.rows; LinkRow { title: modelData.dir ? modelData.name + "/" : modelData.name; value: modelData.line; onClicked: modelData.dir ? view.dir = modelData.path : view.file(modelData.path); onHeld: { it.of = modelData; it.show() } } }
        Pill { text: qsTr("New file"); glyph: "add"; tone: "text"; flush: true; onClicked: { named.show(); path.text = view.dir === "" ? "" : view.dir + "/"; path.input.forceActiveFocus() } }
        Heading { visible: (view.p.log || []).length > 0; text: qsTr("History") }
        Repeater { model: view.p.log || []; LinkRow { title: modelData.line; note: modelData.id; value: modelData.when; onClicked: view.shell.open("rooms/DiffView.qml", {"project": view.p.id, "commit": modelData.id}) } }
    }
    Sheet {
        id: commit; parent: view.shell; title: qsTr("Commit")
        Field { id: words; many: true; must: true; hint: qsTr("What changed, and why") }
        Say { width: parent.width; text: qsTr("Every changed file goes in."); kind: "small"; color: Hyle.mid }
        Item { width: 1; height: Hyle.dp(8) }
        Pill { text: qsTr("Commit"); enabled: words.text.trim() !== ""; onClicked: { commit.hide(); Core.call("project.commit", {"id": view.p.id, "message": words.text.trim()}, function () { words.text = ""; view.shell.tell(qsTr("Committed")) }, function (s, code) { if (code === "who") { view.shell.go("settings", {"tab": "dev"}); view.shell.tell(qsTr("Git needs your name and e-mail first")) } else view.shell.tell(s) }) } }
    }
    Sheet {
        id: branches; parent: view.shell; title: qsTr("Branch")
        Repeater { model: view.p.branches || []; MenuRow { text: modelData; chosen: modelData === view.p.branch; onClicked: { branches.hide(); Core.call("project.branch", {"id": view.p.id, "name": modelData}) } } }
        Field { id: nb; hint: qsTr("A new branch"); hints: Qt.ImhNoAutoUppercase; onAccepted: if (text.trim()) { branches.hide(); Core.call("project.branch", {"id": view.p.id, "name": text.trim(), "make": true}); text = "" } }
    }
    Sheet {
        id: site; parent: view.shell; title: qsTr("Send it to a Git site")
        Say { width: parent.width; text: qsTr("Make an empty repository there first, then put its address here. Everything committed goes there."); kind: "note"; color: Hyle.mid }
        Field { id: url; must: true; hint: "https://"; hints: Qt.ImhUrlCharactersOnly | Qt.ImhNoAutoUppercase; onAccepted: go.clicked(); onEdited: wrong = "" }
        Item { width: 1; height: Hyle.dp(8) }
        Pill { id: go; text: qsTr("Push"); accent: Hyle.alien; enabled: url.text.trim() !== ""; onClicked: Core.call("project.sendTo", {"id": view.p.id, "url": url.text.trim()}, function (r) { site.hide(); url.text = ""; view.shell.tell(r.line) }, function (s) { url.wrong = s }) }
    }
    Sheet {
        id: named; parent: view.shell; title: qsTr("New file")
        Field { id: path; mono: true; must: true; hints: Qt.ImhNoAutoUppercase; onAccepted: mk.clicked() }
        Item { width: 1; height: Hyle.dp(8) }
        Pill { id: mk; text: qsTr("Make it"); onClicked: { named.hide(); Core.call("project.make", {"id": view.p.id, "path": path.text.trim()}, function () { view.read(); view.file(path.text.trim()) }) } }
    }
    Sheet {
        id: it; property var of: ({}); parent: view.shell; title: of.name || ""
        Field { id: to; mono: true; text: it.of.path || ""; hints: Qt.ImhNoAutoUppercase }
        Item { width: 1; height: Hyle.dp(8) }
        Row { spacing: Hyle.dp(8)
            Pill { text: qsTr("Move it there"); tone: "secondary"; onClicked: { it.hide(); Core.call("project.move", {"id": view.p.id, "from": it.of.path, "to": to.text.trim()}, view.read) } }
            Pill { text: qsTr("Delete"); tone: "danger"; onClicked: { it.hide(); view.remove(it.of.path, it.of.name) } } }
    }
}
