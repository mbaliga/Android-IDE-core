// SPDX-License-Identifier: GPL-3.0-or-later
// A room's sections as words set apart by space. The chosen one is violet, heavier and underlined.
import QtQuick 2.12

Flickable {
    id: tabs
    property var words: []
    property int at: 0
    property real edge: Hyle.dp(24)
    signal picked(int index)
    height: Hyle.dp(52)
    contentWidth: row.width + (edge - Hyle.dp(12)) * 2
    flickableDirection: Flickable.HorizontalFlick
    boundsBehavior: Flickable.StopAtBounds
    interactive: contentWidth > width
    clip: true
    function show(i) {
        var it = rep.itemAt(i); if (!it) return
        var x = it.x + row.x
        if (x < contentX) contentX = Math.max(0, x - edge)
        else if (x + it.width > contentX + width) contentX = Math.min(contentWidth - width, x + it.width + edge - width)
    }
    onAtChanged: show(at)
    Row {
        id: row
        x: tabs.edge - Hyle.dp(12)
        Repeater {
            id: rep
            model: tabs.words
            Item {
                readonly property bool on: index === tabs.at
                width: word.implicitWidth + Hyle.dp(24); height: Hyle.dp(52)
                Say { id: word; anchors.centerIn: parent; text: modelData; kind: "subtitle"; wrapMode: Text.NoWrap
                    font.weight: parent.on ? Font.DemiBold : Font.Normal; color: parent.on ? Hyle.violet : Hyle.mid }
                Rectangle { visible: parent.on; x: Hyle.dp(12); width: word.implicitWidth; y: word.y + word.height + Hyle.dp(4); height: Hyle.dp(2); radius: height / 2; color: Hyle.violet }
                Tap { anchors.fill: parent; says: modelData; corner: Hyle.dp(12); Accessible.role: Accessible.PageTab; onClicked: tabs.picked(index) }
            }
        }
    }
}
