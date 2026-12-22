// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Page {
    id: page
    property var shell
    title: qsTr("Search"); back: true; map: false
    onWentBack: shell.closeOver()
    Topic { id: search; name: "search" }
    readonly property var s: search.value || ({"rows": [], "recent": [], "saved": []})
    Component.onCompleted: words.input.forceActiveFocus()
    Component.onDestruction: Core.call("search.left", {})
    function put(t) { words.text = t }
    Item {
        id: top_
        x: page.edge; width: parent.width - page.edge * 2; height: Hyle.dp(60)
        Field { id: words; hint: qsTr("Chats, loops and to-dos"); onEdited: Core.call("search.type", {"text": text}); onAccepted: if (page.s.askable) Core.call("search.ask", {}) }
    }
    Scroll {
        anchors { fill: undefined; top: top_.bottom; left: parent.left; right: parent.right; bottom: parent.bottom }
        edge: page.edge
        Pill { visible: page.s.askable === true && !page.s.answer; text: qsTr("Ask all my chats and documents"); glyph: "cell"; tone: "secondary"; onClicked: Core.call("search.ask", {}) }
        Panel {
            visible: !!page.s.answer
            Row { spacing: Hyle.dp(10); visible: !!page.s.answer && page.s.answer.busy === true; Living { width: Hyle.dp(20) } Say { text: page.s.answer ? page.s.answer.line : ""; kind: "note"; color: Hyle.mid } }
            Blocks { width: parent.width; blocks: page.s.answer ? page.s.answer.blocks || [] : [] }
            Repeater { model: page.s.answer ? page.s.answer.sources || [] : []; LinkRow { title: modelData.title; note: modelData.line; onClicked: page.go(modelData) } }
            Pill { text: qsTr("Put it away"); tone: "text"; flush: true; onClicked: Core.call("search.leaveAnswer", {}) }
        }
        Repeater { model: page.s.rows; LinkRow { title: modelData.title; note: modelData.line; value: modelData.when; onClicked: page.go(modelData) } }
        Say { visible: words.text !== "" && page.s.rows.length === 0; width: parent.width; text: page.s.hint || qsTr("Nothing has those words."); kind: "note"; color: Hyle.mid }
        Pill { visible: words.text !== "" && page.s.rows.length > 0; text: qsTr("Keep this search"); tone: "text"; flush: true; onClicked: Core.call("search.save", {"name": words.text}) }
        Heading { visible: words.text === "" && page.s.saved.length > 0; text: qsTr("Kept searches") }
        Repeater { model: words.text === "" ? page.s.saved : []; LinkRow { title: modelData.name; onClicked: page.put(modelData.query); onHeld: page.shell.ask(qsTr("Forget this search?"), "", qsTr("Forget it"), function () { Core.call("search.unsave", {"id": modelData.id}) }) } }
        Heading { visible: words.text === "" && page.s.recent.length > 0; text: qsTr("Before") }
        Repeater { model: words.text === "" ? page.s.recent : []; LinkRow { title: modelData; onClicked: page.put(modelData) } }
        Pill { visible: words.text === "" && page.s.recent.length > 0; text: qsTr("Clear these"); tone: "text"; flush: true; onClicked: Core.call("search.forget", {}) }
        Heading { visible: words.text === ""; text: qsTr("Narrower"); tip: qsTr("Put words in quotes to find them together. Add from:me, tag:name, is:starred, before:2026-12-01 or a minus sign before a word to leave it out.") }
    }
    function go(r) {
        Core.call("search.opened", {"id": r.id})
        shell.closeOver()
        if (r.kind === "loop") shell.go("loops", {"open": r.id})
        else if (r.kind === "todo") shell.go("todo")
        else if (r.kind === "document") shell.open("rooms/Documents.qml")
        else { Core.call("chat.open", {"id": r.id}); shell.home() }
    }
}
