// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import "../hyle"

Item {
    id: word
    property var map
    property string room
    property string name
    property string note
    readonly property bool here: map.current === room
    width: Math.max(Hyle.dp(160), under.implicitWidth + Hyle.dp(40)); height: Hyle.dp(60)
    anchors.horizontalCenter: parent.horizontalCenter
    Rectangle { anchors.fill: parent; radius: Hyle.dp(26); color: word.here ? Hyle.high : "transparent" }
    Say { anchors { horizontalCenter: parent.horizontalCenter; top: parent.top; topMargin: Hyle.dp(10) } text: word.name; kind: "title"; color: word.here ? Hyle.ink : Hyle.high }
    Say { id: under; anchors { horizontalCenter: parent.horizontalCenter; bottom: parent.bottom; bottomMargin: Hyle.dp(10) } text: word.note; kind: "small"; color: word.here ? Hyle.ink : Hyle.mid; wrapMode: Text.NoWrap }
    Tap { anchors.fill: parent; corner: Hyle.dp(26); says: word.name; onClicked: word.map.picked(word.room) }
}
