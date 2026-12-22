// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Page {
    id: page
    property var shell
    property string project
    property string path
    property string commit
    property var d: null
    property string wrong: ""
    title: path !== "" ? path.slice(path.lastIndexOf("/") + 1) : d ? d.title || commit : commit; line: path !== "" ? path : ""; back: true; map: false
    onWentBack: shell.closeOver()
    Component.onCompleted: Core.call("project.diff", {"id": project, "path": path, "commit": commit}, function (r) { page.d = r }, function (s) { page.wrong = s })
    actions: [ GlyphButton { visible: page.path !== ""; glyph: "edit"; says: qsTr("Open the file"); onClicked: page.shell.open("rooms/FileView.qml", {"project": page.project, "path": page.path}) } ]
    Scroll {
        edge: Hyle.dp(16)
        Say { visible: page.wrong !== ""; text: page.wrong; kind: "note"; color: Hyle.mid; width: parent.width }
        Lines { lines: page.d ? page.d.lines : [] }
        Pill { visible: page.path !== "" && page.d !== null; text: qsTr("Undo these changes"); tone: "danger"; onClicked: page.shell.ask(qsTr("Undo the changes to this file?"), qsTr("It goes back to the last commit."), qsTr("Undo them"), function () { Core.call("project.restore", {"id": page.project, "path": page.path}, function () { page.shell.closeOver() }) }, true) }
    }
}
