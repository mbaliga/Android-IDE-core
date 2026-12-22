// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12

Item {
    id: row
    property string text
    property string note
    property string glyph
    property bool grave: false
    property bool chosen: false
    signal clicked()
    width: parent ? parent.width : 0
    height: visible ? Math.max(Hyle.dp(52), words.height + Hyle.dp(16)) : 0
    Tap { anchors { fill: parent; leftMargin: -Hyle.dp(12); rightMargin: -Hyle.dp(12) } corner: Hyle.dp(16); says: row.text; onClicked: row.clicked() }
    Icon { id: icon; visible: row.glyph !== ""; glyph: row.glyph; color: row.grave ? Hyle.danger : row.enabled ? Hyle.high : Hyle.off; anchors.verticalCenter: parent.verticalCenter }
    Column {
        id: words
        anchors { left: parent.left; leftMargin: row.glyph !== "" ? Hyle.dp(38) : 0; right: tick.left; rightMargin: Hyle.dp(8); verticalCenter: parent.verticalCenter }
        Say { width: parent.width; text: row.text; color: row.grave ? Hyle.danger : row.enabled ? Hyle.high : Hyle.off; maximumLineCount: 2; elide: Text.ElideRight }
        Say { width: parent.width; visible: text !== ""; text: row.note; kind: "small"; color: Hyle.mid }
    }
    Icon { id: tick; anchors { right: parent.right; verticalCenter: parent.verticalCenter } glyph: "check"; color: Hyle.violet; opacity: row.chosen ? 1 : 0 }
}
