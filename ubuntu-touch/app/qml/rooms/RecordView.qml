// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Page {
    id: page
    property var shell
    property string record
    property var r: ({"parts": []})
    title: r.title || ""; line: r.line || ""; back: true; map: false
    onWentBack: shell.closeOver()
    Component.onCompleted: Core.call("records.open", {"id": record}, function (x) { page.r = x })
    actions: [ GlyphButton { glyph: "document"; says: qsTr("Save the file"); onClicked: Core.call("records.file", {"id": page.record}, function (x) { page.shell.sendFile(x.path, "document") }) } , GlyphButton { glyph: "delete"; says: qsTr("Delete this record"); onClicked: page.shell.ask(qsTr("Delete this record?"), "", qsTr("Delete"), function () { Core.call("records.delete", {"id": page.record}); page.shell.closeOver() }, true) } ]
    Scroll { edge: page.edge; Repeater { model: page.r.parts; Column { width: parent.width; bottomPadding: Hyle.dp(8); Say { text: modelData.head; kind: "subtitle"; color: Hyle.mid } Say { width: parent.width; visible: text !== ""; text: modelData.text; kind: "note" } Lines { lines: modelData.lines || [] } } } }
}
