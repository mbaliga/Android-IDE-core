// SPDX-License-Identifier: GPL-3.0-or-later
// One question in large words, the act in the accent, and plain words to go back.
import QtQuick 2.12

Item {
    id: ask
    property string question
    property string note
    property string act
    property bool grave: false
    property var then: null
    property bool open: false
    anchors.fill: parent
    visible: open
    z: 80
    function put(q, n, a, f, g) { question = q; note = n || ""; act = a; then = f; grave = !!g; open = true; forceActiveFocus() }
    Keys.onEscapePressed: open = false
    Rectangle { anchors.fill: parent; color: "#000000"; opacity: 0.7 }
    MouseArea { anchors.fill: parent; onClicked: ask.open = false }
    Rectangle {
        anchors.centerIn: parent
        width: Math.min(parent.width - Hyle.dp(48), Hyle.dp(360)); height: col.height + Hyle.dp(56)
        radius: Hyle.dp(28); color: Hyle.raised
        MouseArea { anchors.fill: parent }
        Column {
            id: col
            anchors { left: parent.left; right: parent.right; margins: Hyle.dp(28); verticalCenter: parent.verticalCenter }
            spacing: Hyle.dp(16)
            Say { width: parent.width; text: ask.question; kind: "headline"; horizontalAlignment: Text.AlignHCenter }
            Say { width: parent.width; visible: text !== ""; text: ask.note; kind: "note"; color: Hyle.mid; horizontalAlignment: Text.AlignHCenter }
            Item { width: 1; height: Hyle.dp(4) }
            Pill { width: parent.width; text: ask.act; accent: ask.grave ? Hyle.danger : Hyle.violet; tall: Hyle.dp(52); onClicked: { ask.open = false; if (ask.then) ask.then() } }
            Pill { width: parent.width; text: qsTr("Take me back"); tone: "text"; onClicked: ask.open = false }
        }
    }
}
