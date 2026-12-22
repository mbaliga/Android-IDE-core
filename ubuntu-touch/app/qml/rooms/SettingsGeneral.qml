// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Scroll {
    id: page
    property var shell
    Topic { id: look; name: "look"; active: page.visible }
    Topic { id: me; name: "me"; active: page.visible }
    readonly property var l: look.value || ({"accents": [], "grounds": []})
    readonly property var m: me.value || ({"rows": [], "copies": {}})
    function set(o) { Core.call("look.set", o) }
    Heading { text: qsTr("Look") }
    Flow { width: parent.width; spacing: Hyle.dp(8)
        Repeater { model: [["dark", qsTr("Dark")], ["light", qsTr("Light")]]; ChoicePill { text: modelData[1]; chosen: page.l.mode === modelData[0]; onClicked: page.set({"mode": modelData[0]}) } } }
    Row {
        height: Hyle.dp(60); spacing: Hyle.dp(8)
        Repeater { model: page.l.accents || []; Item { width: Hyle.dp(48); height: Hyle.dp(60); readonly property bool on: String(page.l.accent).toLowerCase() === String(modelData).toLowerCase()
            Rectangle { anchors.centerIn: parent; width: Hyle.dp(on ? 40 : 30); height: width; radius: width / 2; color: modelData; property bool on: parent.on; Icon { anchors.centerIn: parent; visible: parent.on; glyph: "check"; size: Hyle.dp(18); color: Hyle.on(parent.color); weight: 2.4 } }
            Tap { anchors.centerIn: parent; width: Hyle.dp(48); height: width; says: qsTr("Accent colour %1").arg(index + 1); onClicked: page.set({"accent": modelData}) } } }
    }
    Flow { visible: (page.l.grounds || []).length > 1; width: parent.width; spacing: Hyle.dp(4)
        Repeater { model: page.l.grounds || []; ChoicePill { text: modelData.name; chosen: page.l.groundId === modelData.id; onClicked: page.set({"ground": modelData.id}) } } }
    Heading { text: qsTr("Me"); tip: qsTr("Words sent to and from each model this month, counted on this phone.") }
    Repeater { model: page.m.rows || []; Item { width: parent.width; height: Hyle.dp(44); Say { text: modelData.name; anchors.verticalCenter: parent.verticalCenter } Say { text: modelData.value; kind: "note"; color: Hyle.mid; anchors { right: parent.right; verticalCenter: parent.verticalCenter } } } }
    LinkRow { title: qsTr("Documents"); note: qsTr("What chats and loops can read"); onClicked: page.shell.open("rooms/Documents.qml") }
    LinkRow { title: qsTr("The council's voices"); onClicked: page.shell.open("rooms/Voices.qml") }
    Heading { text: qsTr("A copy of everything"); tip: qsTr("Chats, loops, to-dos, documents and records in one file. Keys are left out. The same file opens in Fonebrew on Android.") }
    Say { width: parent.width; text: page.m.copies ? page.m.copies.line || "" : ""; kind: "note"; color: Hyle.mid }
    Flow { width: parent.width; spacing: Hyle.dp(8)
        Pill { text: qsTr("Save a copy"); enabled: !(page.m.copies && page.m.copies.busy); onClicked: Core.call("copy.save", {}, function (r) { page.shell.sendFile(r.path, "document") }) }
        Pill { text: qsTr("Bring one back"); tone: "text"; flush: true; enabled: !(page.m.copies && page.m.copies.busy); onClicked: page.shell.pickFile("document", function (p) { Core.call("copy.bringBack", {"path": p}, function (r) { page.shell.tell(r.line) }) }) } }
}
