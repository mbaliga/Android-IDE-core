// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12

Item {
    id: row
    property string title
    property string note
    property bool on: false
    signal turned(bool on)
    width: parent ? parent.width : 0
    height: Math.max(Hyle.dp(56), words.height + Hyle.dp(16))
    Column {
        id: words
        anchors { left: parent.left; right: disc.left; rightMargin: Hyle.dp(12); verticalCenter: parent.verticalCenter }
        Say { width: parent.width; text: row.title; color: row.enabled ? Hyle.high : Hyle.off }
        Say { width: parent.width; visible: text !== ""; text: row.note; kind: "small"; color: Hyle.mid }
    }
    Toggle { id: disc; anchors { right: parent.right; verticalCenter: parent.verticalCenter } on: row.on; says: row.title; onTurned: row.turned(on) }
}
