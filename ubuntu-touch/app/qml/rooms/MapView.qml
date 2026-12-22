// SPDX-License-Identifier: GPL-3.0-or-later
// Every room one tap away, laid out where the swipes find it.
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

FocusScope {
    id: map
    property bool open: false
    property string current: "chat"
    signal picked(string room)
    signal search()
    signal wentAway()
    opacity: open ? 1 : 0
    visible: opacity > 0
    Behavior on opacity { NumberAnimation { duration: 140 } }
    readonly property real side: Math.min((width - Hyle.dp(44)) / 3, Hyle.dp(128))
    readonly property real gap: Hyle.dp(6)
    Rectangle { anchors.fill: parent; color: Hyle.ink }
    MouseArea { anchors.fill: parent; onClicked: map.wentAway() }

    Column {
        anchors.centerIn: parent
        anchors.verticalCenterOffset: -Hyle.dp(30)
        spacing: map.gap
        MapWord { map: map; room: "tree"; name: qsTr("Tree"); note: qsTr("This chat, from above") }
        Item { width: 1; height: Hyle.dp(12) }
        MapCell { map: map; room: "todo"; anchors.horizontalCenter: parent.horizontalCenter; name: qsTr("To-do"); corners: Hyle.cells.top; width: map.side; height: map.side * 0.86 }
        Row {
            anchors.horizontalCenter: parent.horizontalCenter
            spacing: map.gap
            MapCell { map: map; room: "chats"; name: qsTr("Chats"); corners: Hyle.cells.left; width: map.side * 0.94; height: map.side; anchors.verticalCenter: parent.verticalCenter }
            MapCell { map: map; room: "chat"; name: qsTr("Chat"); corners: Hyle.cells.centre; width: map.side * 1.08; height: width }
            MapCell { map: map; room: "settings"; name: qsTr("Settings"); corners: Hyle.cells.right; width: map.side * 0.94; height: map.side; anchors.verticalCenter: parent.verticalCenter }
        }
        MapCell { map: map; room: "develop"; anchors.horizontalCenter: parent.horizontalCenter; name: qsTr("Develop"); corners: Hyle.cells.bottom; width: map.side; height: map.side * 0.86 }
        Item { width: 1; height: Hyle.dp(12) }
        MapWord { map: map; room: "loops"; name: qsTr("Loops"); note: qsTr("Work that repeats") }
    }
    GlyphButton { glyph: "search"; says: qsTr("Search everything"); anchors { left: parent.left; bottom: parent.bottom; margins: Hyle.dp(12) } onClicked: map.search() }
    GlyphButton { glyph: "close"; says: qsTr("Close the map"); anchors { right: parent.right; bottom: parent.bottom; margins: Hyle.dp(12) } onClicked: map.wentAway() }
}
