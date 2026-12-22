// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Page {
    id: page
    property var shell
    property bool toChat: false
    property bool toLoop: false
    title: qsTr("Documents"); back: true; map: false
    onWentBack: shell.closeOver()
    Topic { id: topic; name: "documents" }
    readonly property var d: topic.value || ({"rows": []})
    Scroll {
        edge: page.edge
        Row { visible: !!page.d.reading; spacing: Hyle.dp(10); Living { width: Hyle.dp(22) } Say { text: page.d.reading ? page.d.reading.line : ""; kind: "note"; color: Hyle.mid } }
        Repeater {
            model: page.d.rows
            LinkRow {
                title: modelData.title; note: modelData.line; value: modelData.inChat ? qsTr("In this chat") : ""
                onClicked: if (page.toLoop) { page.shell.closeOver(); page.shell.go("loops", {"fromDocument": modelData}) } else if (page.toChat) { Core.call("chat.addDocument", {"id": modelData.id}); page.shell.closeOver() } else { one.of = modelData; one.show() }
                onHeld: { one.of = modelData; one.show() }
            }
        }
        Empty { visible: topic.known && page.d.rows.length === 0 && !page.d.reading; text: qsTr("Add a PDF, a Word file, an EPUB or a page of text. It is read on this phone, and a chat or a loop can work from it.") }
        Item { width: 1; height: Hyle.dp(8) }
        Pill { text: qsTr("Add a document"); glyph: "add"; onClicked: page.shell.pickFile("document", function (p) { Core.call("documents.add", {"path": p, "toChat": page.toChat}, function () { if (page.toChat) page.shell.closeOver() }) }) }
    }
    Sheet {
        id: one; property var of: ({}); parent: page; title: of.title || ""
        MenuRow { glyph: "document"; text: one.of.inChat ? qsTr("Take it off this chat") : qsTr("Ask it in this chat"); onClicked: { one.hide(); Core.call(one.of.inChat ? "chat.removeDocument" : "chat.addDocument", {"id": one.of.id}); page.shell.closeOver(); page.shell.home() } }
        MenuRow { glyph: "loop"; text: qsTr("Make loops from it"); onClicked: { one.hide(); page.shell.closeOver(); page.shell.go("loops", {"fromDocument": one.of}) } }
        MenuRow { glyph: "delete"; text: qsTr("Delete"); grave: true; onClicked: { one.hide(); page.shell.ask(qsTr("Delete this document?"), qsTr("Fonebrew forgets what it read. Your own copy of the file stays."), qsTr("Delete"), function () { Core.call("documents.delete", {"id": one.of.id}) }, true) } }
    }
}
