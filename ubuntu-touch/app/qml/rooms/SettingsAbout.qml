// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Scroll {
    id: page
    property var shell
    Topic { id: about; name: "about"; active: page.visible }
    readonly property var a: about.value || ({"lines": [], "libraries": []})
    Say { width: parent.width; topPadding: Hyle.dp(16); text: "Fonebrew " + (page.a.version || ""); kind: "headline" }
    Say { width: parent.width; text: qsTr("Chats, code and loops with models on this phone, or with your own keys. Nothing is counted or sent to us."); bottomPadding: Hyle.dp(12) }
    Repeater { model: page.a.lines; Column { width: parent.width; bottomPadding: Hyle.dp(10); Say { text: modelData.name; kind: "subtitle" } Say { width: parent.width; text: modelData.value; kind: "note"; color: Hyle.mid } } }
    LinkRow { title: qsTr("Source code"); onClicked: Qt.openUrlExternally("https://github.com/mbaliga/Android-IDE-core") }
    Heading { text: qsTr("Made with") }
    Repeater { model: page.a.libraries; Item { width: parent.width; height: Hyle.dp(36); Say { text: modelData.name; kind: "note"; anchors.verticalCenter: parent.verticalCenter } Say { text: modelData.licence; kind: "small"; color: Hyle.mid; anchors { right: parent.right; verticalCenter: parent.verticalCenter } } } }
}
