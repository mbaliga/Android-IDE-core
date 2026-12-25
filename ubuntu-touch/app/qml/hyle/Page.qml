// SPDX-License-Identifier: GPL-3.0-or-later
// A room's frame: its name, what it can do, and the map in the same corner of every room.
import QtQuick 2.12

Item {
    id: page
    default property alias content: body.data
    property string title
    property string line
    property bool back: false
    property bool map: true
    property alias actions: extra.data
    property alias body: body
    signal wentBack()
    signal openMap()
    readonly property real edge: Hyle.dp(24)
    Item {
        id: head
        width: parent.width; height: Hyle.dp(64)
        GlyphButton { id: backB; visible: page.back; glyph: "back"; says: qsTr("Back"); x: Hyle.dp(8); anchors.verticalCenter: parent.verticalCenter; onClicked: page.wentBack() }
        Column {
            anchors { left: parent.left; leftMargin: page.back ? Hyle.dp(60) : page.edge; right: tools.left; verticalCenter: parent.verticalCenter }
            Say { text: page.title; kind: "room"; width: parent.width; wrapMode: Text.NoWrap; elide: Text.ElideRight; Accessible.role: Accessible.Heading }
            Say { visible: text !== ""; text: page.line; kind: "small"; color: Hyle.mid; width: parent.width; wrapMode: Text.NoWrap; elide: Text.ElideRight }
        }
        Row {
            id: tools
            anchors { right: parent.right; rightMargin: Hyle.dp(10); verticalCenter: parent.verticalCenter }
            Row { id: extra }
            GlyphButton { visible: page.map; glyph: "cell"; says: qsTr("Map of rooms"); glyphSize: Hyle.dp(24); onClicked: page.openMap() }
        }
    }
    Item { id: body; anchors { top: head.bottom; left: parent.left; right: parent.right; bottom: parent.bottom } }
}
