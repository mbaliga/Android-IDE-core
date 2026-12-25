// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12

Item {
    id: row
    property string title
    property string note
    property string value
    property color mark: "transparent"
    signal clicked()
    signal held()
    width: parent ? parent.width : 0
    height: Math.max(Hyle.dp(56), words.height + Hyle.dp(16))
    Tap { anchors { fill: parent; leftMargin: -Hyle.dp(12); rightMargin: -Hyle.dp(12) } corner: Hyle.dp(16); says: row.title + (row.value ? ", " + row.value : ""); onClicked: row.clicked(); onPressAndHold: row.held() }
    Column {
        id: words
        anchors { left: parent.left; right: val.left; rightMargin: Hyle.dp(12); verticalCenter: parent.verticalCenter }
        Say { width: parent.width; text: row.title; maximumLineCount: 2; elide: Text.ElideRight }
        Say { width: parent.width; visible: text !== ""; text: row.note; kind: "small"; color: Hyle.mid; maximumLineCount: 3; elide: Text.ElideRight }
    }
    Say { id: val; anchors { right: chev.left; rightMargin: Hyle.dp(6); verticalCenter: parent.verticalCenter } text: row.value; kind: "note"; color: Hyle.mid
        width: Math.min(implicitWidth, row.width * 0.5); wrapMode: Text.NoWrap; elide: Text.ElideRight }
    Rectangle { visible: row.mark.a > 0; width: Hyle.dp(8); height: width; radius: width / 2; color: row.mark; anchors { right: val.left; rightMargin: Hyle.dp(8); verticalCenter: parent.verticalCenter } }
    Icon { id: chev; anchors { right: parent.right; rightMargin: -Hyle.dp(4); verticalCenter: parent.verticalCenter } glyph: "forward"; size: Hyle.dp(20); color: Hyle.mid }
}
